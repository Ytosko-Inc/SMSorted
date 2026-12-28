package dev.ytosko.smsorted.data

import androidx.room.Dao
import androidx.room.Query
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.io.UTFDataFormatException
import java.nio.ByteBuffer
import java.security.MessageDigest

private const val PAGE = 500
private const val BATCH = 200

/** Puts one old message back on the phone as it was. The id and thread are ignored. Returns the new id, or null if the phone refused it. */
fun interface SmsWriter {
    fun insert(sms: Sms): Long?
    /** Many at once, which is far faster. Returns how many the phone accepted. */
    fun insertAll(messages: List<Sms>): Int = messages.count { insert(it) != null }
    /** Called once after the last message. */
    fun finish() = Unit
}

enum class Step { PREPARING, SAVING, CHECKING, ADDING, SORTING }
typealias OnStep = (step: Step, done: Int, total: Int) -> Unit

data class Saved(val messages: Int, val labels: Int)
data class Restored(val added: Int, val skipped: Int, val labels: Int, val failed: Int)

@Dao
interface BackupDao {
    @Query("SELECT * FROM user_label ORDER BY id") suspend fun labels(): List<UserLabel>
    @Query("SELECT * FROM sender_choice") suspend fun choices(): List<SenderChoice>
    @Query("SELECT * FROM thread") suspend fun threads(): List<ThreadRow>
    @Query("SELECT * FROM thread_label") suspend fun threadLabels(): List<ThreadLabel>
    @Query("SELECT * FROM message_label WHERE messageId IN (:ids)") suspend fun messageLabels(ids: List<Long>): List<MessageLabel>
    @Query("SELECT threadId FROM message WHERE address = :address ORDER BY date DESC, id DESC LIMIT 1") suspend fun threadWith(address: String): Long?
}

/** One entry in a backup. Labels are referred to by the number they have in that file. */
private sealed interface Entry {
    class Start(val date: Long, val messages: Int) : Entry
    class MyLabel(val number: Long, val name: String, val color: Int, val keepOut: Boolean) : Entry
    class Choice(val choice: SenderChoice) : Entry
    class Message(val sms: Sms, val byHand: Boolean, val label: Label?, val labels: List<Long>) : Entry
    class Conversation(
        val address: String, val pinned: Boolean, val archived: Boolean, val blocked: Boolean, val trusted: Boolean,
        val section: Section?, val labels: List<Long>,
    ) : Entry
    class End(val messages: Int) : Entry
}

/**
 * Saves everything to one locked file and brings it back, one message at a time, so the number of messages does not matter.
 * [block] is told about numbers that were blocked, so the phone's own block list can follow.
 */
class Backup(
    private val store: MessageStore, private val writer: SmsWriter, private val db: AppDatabase,
    private val organizer: Organizer, private val block: (String) -> Unit,
) {
    private val dao = db.dao()
    private val own = db.backupDao()

    /** Wipes the password. */
    suspend fun save(to: OutputStream, password: CharArray, now: Long, onStep: OnStep = { _, _, _ -> }): Saved {
        onStep(Step.PREPARING, 0, 0)
        val sealing = SealingStream(to, FileLock.create(password))
        val out = DataOutputStream(sealing)
        val expected = store.count()
        out.put(Entry.Start(now, expected))
        val labels = own.labels()
        labels.forEach { out.put(Entry.MyLabel(it.id, it.name, it.color, it.keepOut)) }
        own.choices().forEach { out.put(Entry.Choice(it)) }

        var done = 0
        var seen = 0
        store.pages({ seen += it }) { page ->
            val ids = page.map { it.id }
            val rows = dao.messages(ids).associateBy { it.id }
            val attached = own.messageLabels(ids).groupBy({ it.messageId }, { it.labelId })
            page.forEach { sms ->
                val row = rows[sms.id]?.takeIf { it.labelByUser }
                out.put(Entry.Message(sms, row != null, row?.label, attached[sms.id].orEmpty()))
            }
            done += page.size
            onStep(Step.SAVING, done, maxOf(done, expected))
        }

        val attached = own.threadLabels().groupBy({ it.threadId }, { it.labelId })
        own.threads().forEach { t ->
            val on = attached[t.threadId].orEmpty()
            if (t.pinned || t.archived || t.blocked || t.trusted || t.userSection != null || on.isNotEmpty()) {
                out.put(Entry.Conversation(t.address, t.pinned, t.archived, t.blocked, t.trusted, t.userSection, on))
            }
        }
        // Better no backup than one that quietly misses messages. Some may have been deleted meanwhile, which is fine.
        if (seen < minOf(expected, store.count())) throw StorageUnavailable()
        out.put(Entry.End(done))
        sealing.finish()
        return Saved(done, labels.size)
    }

    private class Marked(val key: Key, val byHand: Boolean, val label: Label?, val labels: List<Long>)

    /**
     * Reads the file twice: once to prove that all of it is genuine, and only then to use it. Wipes the password.
     * Safe to repeat, also after it was interrupted.
     */
    suspend fun restore(open: () -> InputStream, password: CharArray, onStep: OnStep = { _, _, _ -> }): Restored {
        onStep(Step.PREPARING, 0, 0)
        val lock = open().use { FileLock.open(it, password) }
        val found = check(open, lock, onStep)

        val here = HashSet<Key>()
        store.pages { page -> page.forEach { here += it.key() } }
        val labels = HashMap<Long, Long>()
        val marked = mutableListOf<Marked>()
        val conversations = mutableListOf<Entry.Conversation>()
        var date = 0L
        var newLabels = 0; var added = 0; var skipped = 0; var failed = 0
        val waiting = ArrayList<Sms>(BATCH)
        fun write() {
            val accepted = if (waiting.isEmpty()) 0 else writer.insertAll(waiting)
            added += accepted
            failed += waiting.size - accepted
            waiting.clear()
            onStep(Step.ADDING, added + skipped + failed, found)
        }
        onStep(Step.ADDING, 0, found)
        open().use { file ->
            read(file, lock) { entry ->
                when (entry) {
                    is Entry.Start -> date = entry.date
                    is Entry.MyLabel -> {
                        val same = own.labels().firstOrNull { it.name.trim().equals(entry.name.trim(), ignoreCase = true) }
                        if (same == null) newLabels++
                        labels[entry.number] = same?.id ?: dao.add(UserLabel(name = entry.name.trim(), color = entry.color, keepOut = entry.keepOut))
                    }
                    is Entry.Choice -> merge(entry.choice)
                    is Entry.Message -> {
                        val key = entry.sms.key()
                        if (here.add(key)) waiting += entry.sms.settled() else skipped++
                        if (entry.byHand || entry.labels.isNotEmpty()) marked += Marked(key, entry.byHand, entry.label, entry.labels)
                        if (waiting.size == BATCH || (waiting.isEmpty() && skipped % BATCH == 0)) write()
                    }
                    is Entry.Conversation -> conversations += entry
                    is Entry.End -> Unit
                }
            }
        }
        write()
        if (added > 0) writer.finish()
        // Everything below belongs to messages and conversations our own copy has to know first.
        organizer.indexAll { done, total -> onStep(Step.SORTING, done, total) }
        val ids = HashMap<Key, Long>()
        if (marked.isNotEmpty()) store.pages { page -> page.forEach { ids[it.key()] = it.id } }
        marked.forEach { mark ->
            val id = ids[mark.key] ?: return@forEach
            mark.labels.forEach { number -> labels[number]?.let { organizer.labelMessage(id, it) } }
            if (mark.byHand && dao.message(id)?.labelByUser == false) organizer.setLabel(id, mark.label, always = false)
        }
        conversations.forEach { bringBack(it, labels, date) }
        return Restored(added, skipped, newLabels, failed)
    }

    /** Opens and reads everything without keeping it. Returns the number of messages. */
    private suspend fun check(open: () -> InputStream, lock: FileLock, onStep: OnStep): Int {
        var expected = 0
        var found = 0
        open().use { file ->
            read(file, lock) { entry ->
                when (entry) {
                    is Entry.Start -> expected = entry.messages
                    is Entry.Message -> if (++found % PAGE == 0) onStep(Step.CHECKING, found, maxOf(found, expected))
                    is Entry.End -> if (entry.messages != found) throw BackupProblem(Problem.DAMAGED)
                    else -> Unit
                }
            }
        }
        onStep(Step.CHECKING, found, found)
        return found
    }

    /** What was saved here wins. The backup only fills in what is missing. */
    private suspend fun merge(theirs: SenderChoice) {
        val ours = dao.choice(theirs.address) ?: SenderChoice(theirs.address)
        val both = ours.copy(
            section = ours.section ?: theirs.section, hasLabel = ours.hasLabel || theirs.hasLabel,
            label = if (ours.hasLabel) ours.label else theirs.label,
        )
        if (both != ours) dao.save(both)
    }

    /** Sets only what is on in the backup, and never hides a conversation the user clearly wants to see here. */
    private suspend fun bringBack(saved: Entry.Conversation, labels: Map<Long, Long>, date: Long) {
        val id = own.threadWith(saved.address) ?: return
        val here = dao.thread(id) ?: return
        val wanted = here.pinned || here.trusted
        val news = (dao.newest(id, 1).firstOrNull()?.date ?: 0) > date
        saved.labels.forEach { number -> labels[number]?.let { organizer.labelThreads(listOf(id), it) } }
        val chosen = dao.choice(here.address)?.section
        if (saved.section != null && here.userSection == null && (chosen == null || chosen == saved.section)) organizer.moveThread(id, saved.section)
        if (saved.trusted && !here.trusted) organizer.trust(id)
        if (saved.pinned && !here.pinned) organizer.pin(listOf(id), true)
        if (saved.archived && !here.archived && !wanted && !news) organizer.archive(listOf(id), true)
        if (saved.blocked && !here.blocked && !wanted) {
            organizer.setBlocked(id, true)
            block(here.address)
        }
    }

    /** Hands over every entry, and fails unless the file ends exactly where it should. */
    private suspend fun read(file: InputStream, lock: FileLock, use: suspend (Entry) -> Unit) {
        // The second reading must be of the very same file.
        if (!lock.isAtStartOf(file)) throw BackupProblem(Problem.DAMAGED)
        val entries = DataInputStream(OpeningStream(file, lock))
        while (true) {
            val entry = try {
                entries.entry()
            } catch (e: EOFException) {
                throw BackupProblem(Problem.DAMAGED, e)
            } catch (e: UTFDataFormatException) {
                throw BackupProblem(Problem.DAMAGED, e)
            } catch (e: IllegalArgumentException) {
                throw BackupProblem(Problem.DAMAGED, e)
            }
            use(entry)
            if (entry is Entry.End) break
        }
        if (entries.read() != -1) throw BackupProblem(Problem.DAMAGED)
    }
}

/** Every plain text, newest first, a page at a time. Photos and groups are not part of a backup. */
private inline fun MessageStore.pages(seen: (Int) -> Unit = {}, use: (List<Sms>) -> Unit) {
    var date = Long.MAX_VALUE
    var id = Long.MAX_VALUE
    while (true) {
        val page = page(date, id, PAGE)
        if (page.isEmpty()) return
        seen(page.size)
        use(page.filterNot { it.id.isMms })
        page.last().let { date = it.date; id = it.id }
    }
}

/** A text that was on its way when it was saved will never get an answer now, so it counts as not sent. */
private fun Sms.settled() = if (status == SendStatus.SENDING) copy(status = SendStatus.FAILED) else this

/** What makes a message the same one on any phone, as a short fingerprint so that all of them fit in memory. */
private data class Key(val a: Long, val b: Long)

private fun Sms.key(): Key {
    val bytes = ByteBuffer.allocate(13 + 2 * (address.length + body.length)).putLong(date).put(if (incoming) 1 else 0).putInt(address.length)
    bytes.asCharBuffer().put(address).put(body)
    return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(bytes.array())).let { Key(it.getLong(), it.getLong()) }
}

private fun DataOutputStream.put(entry: Entry) = when (entry) {
    is Entry.Start -> { writeByte(1); writeLong(entry.date); writeInt(entry.messages) }
    is Entry.MyLabel -> { writeByte(2); writeLong(entry.number); text(entry.name); writeInt(entry.color); writeBoolean(entry.keepOut) }
    is Entry.Choice -> entry.choice.let { writeByte(3); text(it.address); name(it.section); writeBoolean(it.hasLabel); name(it.label) }
    is Entry.Message -> {
        writeByte(4)
        entry.sms.let { text(it.address); text(it.body); writeLong(it.date); writeBoolean(it.incoming); writeBoolean(it.read); name(it.status) }
        writeBoolean(entry.byHand); name(entry.label); numbers(entry.labels)
    }
    is Entry.Conversation -> {
        writeByte(5); text(entry.address)
        writeBoolean(entry.pinned); writeBoolean(entry.archived); writeBoolean(entry.blocked); writeBoolean(entry.trusted)
        name(entry.section); numbers(entry.labels)
    }
    is Entry.End -> { writeByte(6); writeInt(entry.messages) }
}

private fun DataInputStream.entry(): Entry = when (readByte().toInt()) {
    1 -> Entry.Start(readLong(), readInt())
    2 -> Entry.MyLabel(readLong(), text(), readInt(), readBoolean())
    3 -> Entry.Choice(SenderChoice(text(), name<Section>(), readBoolean(), name<Label>()))
    4 -> Entry.Message(
        Sms(0, 0, text(), text(), readLong(), readBoolean(), readBoolean(), name<SendStatus>() ?: SendStatus.NONE),
        readBoolean(), name<Label>(), numbers(),
    )
    5 -> Entry.Conversation(text(), readBoolean(), readBoolean(), readBoolean(), readBoolean(), name<Section>(), numbers())
    6 -> Entry.End(readInt())
    else -> throw BackupProblem(Problem.DAMAGED)
}

/** writeUTF keeps every character exactly, even half an emoji, but takes at most 65,535 bytes at a time. */
private fun DataOutputStream.text(text: String) {
    val parts = text.chunked(20_000)
    writeInt(parts.size)
    parts.forEach(::writeUTF)
}
private fun DataInputStream.text(): String = when (val parts = readInt()) {
    0 -> ""
    1 -> readUTF()
    else -> buildString { repeat(parts) { append(readUTF()) } }
}
private fun DataOutputStream.name(value: Enum<*>?) = writeUTF(value?.name.orEmpty())
private inline fun <reified T : Enum<T>> DataInputStream.name(): T? = readUTF().takeIf { it.isNotEmpty() }?.let { enumValueOf<T>(it) }
private fun DataOutputStream.numbers(numbers: List<Long>) { writeInt(numbers.size); numbers.forEach(::writeLong) }
private fun DataInputStream.numbers(): List<Long> = List(readInt()) { readLong() }
