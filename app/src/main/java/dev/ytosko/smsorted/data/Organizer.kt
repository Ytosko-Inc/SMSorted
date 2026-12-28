package dev.ytosko.smsorted.data

import androidx.room.withTransaction
import dev.ytosko.smsorted.sorting.Incoming
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.sorting.SectionInput
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.Sorter
import dev.ytosko.smsorted.sorting.decideSection
import dev.ytosko.smsorted.sorting.findOtp
import dev.ytosko.smsorted.sorting.loadPacks
import dev.ytosko.smsorted.sorting.maySafelyDelete
import dev.ytosko.smsorted.sorting.senderType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val BATCH = 500
private const val PATIENCE = 10 * 60 * 1000L

/** Sorts messages, remembers what the user decided, and keeps our copy in step with the phone's. */
class Organizer(private val store: MessageStore, private val db: AppDatabase, private val contacts: Contacts) {
    private val dao = db.dao()
    private val packs = loadPacks()
    private val sorter = Sorter(packs)
    private val lock = Mutex()

    /** [wake] brings an archived conversation back. [replaces] is a message this one takes the place of. */
    suspend fun index(sms: Sms, wake: Boolean = sms.incoming, replaces: Long? = null): MessageRow = lock.withLock {
        db.withTransaction {
            val before = dao.message(sms.id)
            val known = sameAs(sms, before)
            if (known == null) dao.deleteLabelsOf(listOf(sms.id))
            val row = rowFor(sms, known, contacts.find(sms.address) != null, dao.choice(sms.address), dao.thread(sms.threadId))
            dao.save(listOf(row))
            refreshThread(sms.threadId, wake, sms.group)
            if (before != null && before.threadId != sms.threadId) refreshThread(before.threadId)
            if (replaces != null) forget(listOf(replaces))
            row
        }
    }

    /** Newest first, in batches, so the app is useful before this finishes. */
    suspend fun indexAll(progress: (done: Int, total: Int) -> Unit = { _, _ -> }) = index(progress) { _, _ -> true }

    /** What other apps added, read or removed since last time. Cheap enough for every start. */
    suspend fun indexChanges() {
        val missing = (store.ids() - dao.messageIds().toSet()).toMutableSet()
        index({ _, _ -> }, enough = { done -> done >= 2 * BATCH && missing.isEmpty() }) { sms, known ->
            missing -= sms.id
            sameAs(sms, known) == null || known!!.read != (sms.read || !sms.incoming) || known.status != sms.status
        }
    }

    /** Names and sorting follow the contacts. Only conversations that changed are touched. */
    suspend fun refreshContacts() = dao.threadIds().forEach { id ->
        val thread = dao.thread(id) ?: return@forEach
        val person = contacts.find(thread.address)
        if ((person == null) != (thread.name == null)) resort(id)
        else if (person?.name != thread.name || person?.photo != thread.photo) lock.withLock { refreshThread(id) }
    }

    private suspend fun index(progress: (Int, Int) -> Unit, enough: (Int) -> Boolean = { false }, wanted: (Sms, MessageRow?) -> Boolean) {
        val total = store.count()
        val saved = mutableMapOf<String, Boolean>()
        var date = Long.MAX_VALUE
        var id = Long.MAX_VALUE
        var done = 0
        while (true) {
            if (enough(done)) break
            val whole = store.page(date, id, BATCH)
            if (whole.isEmpty()) break
            lock.withLock {
                db.withTransaction {
                    val found = dao.messages(whole.map { it.id }).associateBy { it.id }
                    val page = whole.filter { wanted(it, found[it.id]) }
                    val known = page.mapNotNull { sms -> sameAs(sms, found[sms.id])?.let { sms.id to it } }.toMap()
                    if (page.isEmpty()) return@withTransaction
                    dao.deleteLabelsOf(page.map { it.id }.filter { it in found && it !in known })
                    val threads = page.map { it.threadId }.distinct().associateWith { dao.thread(it) }
                    val choices = page.map { it.address }.distinct().associateWith { dao.choice(it) }
                    dao.save(page.map { sms ->
                        val contact = saved.getOrPut(sms.address) { contacts.find(sms.address) != null }
                        rowFor(sms, known[sms.id], contact, choices[sms.address], threads[sms.threadId])
                    })
                    val groups = page.mapNotNull { sms -> sms.group?.let { sms.threadId to it } }.toMap()
                    threads.keys.forEach { refreshThread(it, group = groups[it]) }
                    page.mapNotNull { found[it.id]?.threadId }.distinct().filterNot { it in threads }.forEach { refreshThread(it) }
                }
            }
            done += whole.size
            whole.last().let { date = it.date; id = it.id }
            progress(done, maxOf(total, done))
        }
        lock.withLock {
            val here = store.ids()
            // An empty answer usually means Android stopped letting us read, not that everything is gone.
            if (here.isNotEmpty() && store.readable()) forget(dao.messageIds() - here)
        }
    }

    /** Android gives the number of a deleted newest message to the next one. Then it is not the message we knew. */
    private fun sameAs(sms: Sms, known: MessageRow?): MessageRow? =
        known?.takeIf { sms.id.isMms || it.date == sms.date || it.body == sms.body }

    /** Texts whose answer never came, because the app or the phone stopped. They can then be sent again. */
    suspend fun failStuck(now: Long) =
        dao.stuck(now - PATIENCE, MMS_IDS).forEach { setStatus(it.id, SendStatus.FAILED, it.partsLeft) }

    private fun rowFor(sms: Sms, known: MessageRow?, contact: Boolean, choice: SenderChoice?, thread: ThreadRow?): MessageRow {
        val message = Incoming(sms.address, sms.body, contact)
        val suspicious = sms.incoming && thread?.trusted != true && sorter.suspicious(message)
        val automatic = if (sms.incoming) sorter.label(message) else null
        val label = when {
            known?.labelByUser == true -> known.label
            // A sender-wide choice never hides that sender's codes.
            sms.incoming && choice?.hasLabel == true && automatic != Label.OTP -> choice.label
            else -> automatic
        }
        return MessageRow(
            id = sms.id, threadId = sms.threadId, address = sms.address, body = sms.body, date = sms.date,
            incoming = sms.incoming, read = sms.read || !sms.incoming, status = sms.status, label = label, suspicious = suspicious,
            code = if (label == Label.OTP && !suspicious) findOtp(sms.body, packs) else null,
            labelByUser = known?.labelByUser == true, partsLeft = known?.partsLeft ?: 0, reportsLeft = known?.reportsLeft ?: 0,
            attachments = sms.attachments,
        )
    }

    private suspend fun refreshThread(threadId: Long, wake: Boolean = false, group: String? = null) {
        val newest = dao.newest(threadId, 1).firstOrNull()
        if (newest == null) {
            dao.deleteThread(threadId)
            dao.deleteLabelsOfThread(threadId)
            return
        }
        val old = dao.thread(threadId)
        // Once a group, always a group: single messages only know who sent them.
        val address = group ?: old?.address?.takeIf(::isGroup) ?: newest.address
        val people = if (isGroup(address)) members(address).map { it to contacts.find(it) } else emptyList()
        val contact = if (people.isEmpty()) contacts.find(address) else people.mapNotNull { it.second }.firstOrNull()?.let {
            Person(people.joinToString(GROUP_SEPARATOR) { (number, person) -> person?.name ?: number }, null)
        }
        val received = dao.recentReceived(threadId)
        val result = decideSection(
            SectionInput(
                userChoice = old?.userSection ?: dao.choice(address)?.section,
                type = if (people.isEmpty()) senderType(address) else SenderType.PHONE,
                savedContact = contact != null,
                replies = dao.recentReplies(threadId),
                allReadAsBusiness = received.isNotEmpty() &&
                    received.all { sorter.readsAsBusiness(Incoming(newest.address, it, contact != null)) },
            ),
        )
        val base = old ?: ThreadRow(threadId, address, null, null, result.section, result.unknownSender)
        dao.save(
            base.copy(
                address = address, name = contact?.name, photo = contact?.photo, section = result.section,
                unknownSender = result.unknownSender, archived = base.archived && !wake,
            ),
        )
    }

    private suspend fun forget(ids: List<Long>) {
        val threads = ids.chunked(BATCH).flatMap { part ->
            val touched = dao.messages(part).map { it.threadId }
            dao.deleteMessages(part)
            dao.deleteLabelsOf(part)
            touched
        }
        threads.distinct().forEach { refreshThread(it) }
    }

    private operator fun List<Long>.minus(other: Set<Long>) = filterNot { it in other }

    suspend fun message(id: Long): MessageRow? = dao.message(id)
    suspend fun thread(threadId: Long): ThreadRow? = dao.thread(threadId)

    suspend fun moveThread(threadId: Long, section: Section) = lock.withLock {
        val thread = dao.thread(threadId) ?: return@withLock
        dao.save(thread.copy(userSection = section))
        dao.save((dao.choice(thread.address) ?: SenderChoice(thread.address)).copy(section = section))
        refreshThread(threadId)
    }

    suspend fun setLabel(messageId: Long, label: Label?, always: Boolean) = lock.withLock {
        val row = dao.message(messageId) ?: return@withLock
        val changed = mutableListOf(row.withLabel(label).copy(labelByUser = true))
        if (always) {
            val group = dao.thread(row.threadId)?.let { isGroup(it.address) } == true
            dao.save((dao.choice(row.address) ?: SenderChoice(row.address)).copy(hasLabel = true, label = label))
            changed += dao.newest(row.threadId, Int.MAX_VALUE)
                .filter { it.incoming && !it.labelByUser && it.label != Label.OTP && it.id != messageId && (it.address == row.address || !group) }
                .map { it.withLabel(label) }
        }
        changed.chunked(BATCH).forEach { dao.save(it) }
    }

    private fun MessageRow.withLabel(label: Label?) =
        copy(label = label, code = if (label == Label.OTP) findOtp(body, packs) else null)

    /** Undo "always do this for this sender". */
    suspend fun forgetChoice(address: String) {
        lock.withLock {
            dao.deleteChoice(address)
            dao.threadFor(address)?.let { dao.save(it.copy(userSection = null)) }
        }
        dao.threadFor(address)?.let { resort(it.threadId) }
    }

    suspend fun labelThreads(threadIds: List<Long>, labelId: Long) = threadIds.forEach { dao.add(ThreadLabel(it, labelId)) }
    suspend fun unlabelThread(threadId: Long, labelId: Long) = dao.removeFromThread(threadId, labelId)
    suspend fun labelMessage(messageId: Long, labelId: Long) = dao.add(MessageLabel(messageId, labelId))

    suspend fun deleteUserLabel(id: Long) = db.withTransaction {
        dao.deleteUserLabel(id)
        dao.clearThreadsOf(id)
        dao.clearMessagesOf(id)
    }

    suspend fun trust(threadId: Long) {
        lock.withLock { dao.thread(threadId)?.let { dao.save(it.copy(trusted = true)) } }
        resort(threadId)
    }

    private suspend fun resort(threadId: Long) = lock.withLock {
        val thread = dao.thread(threadId)
        val rows = dao.newest(threadId, Int.MAX_VALUE)
        if (rows.isEmpty()) return@withLock
        val senders = rows.map { it.address }.distinct().associateWith { (contacts.find(it) != null) to dao.choice(it) }
        rows.chunked(BATCH).forEach { part ->
            dao.save(part.map {
                val (contact, choice) = senders.getValue(it.address)
                rowFor(Sms(it.id, it.threadId, it.address, it.body, it.date, it.incoming, it.read, it.status, it.attachments), it, contact, choice, thread)
            })
        }
        refreshThread(threadId)
    }

    /** Asks the phone too, since the first sorting may not have reached a conversation's oldest messages. */
    suspend fun deleteThreads(threadIds: List<Long>) {
        if (!store.readable()) throw StorageUnavailable()
        threadIds.forEach { deleteMessages((dao.idsIn(it) + store.idsIn(it)).distinct()) }
    }

    /** Deletes codes for good, but only where the phone still holds exactly what we judged. */
    suspend fun deleteCodes(ids: List<Long>): Int {
        if (ids.isEmpty() || !store.readable()) return 0
        val now = ids.chunked(BATCH).flatMap { store.bodies(it).entries }.associate { it.toPair() }
        val same = ids.filter { id -> now[id] != null && dao.message(id)?.body == now[id] }
        deleteMessages(same)
        return same.size
    }

    suspend fun deleteMessages(ids: List<Long>) = lock.withLock {
        store.delete(ids)
        forget(ids)
    }

    /** Remembers the SIM. What the user picked is only changed by the user. */
    suspend fun useSim(threadId: Long, sim: Int, byUser: Boolean) = change(listOf(threadId)) {
        if (it.simByUser && !byUser) it else it.copy(sim = sim, simByUser = byUser)
    }

    suspend fun pin(threadIds: List<Long>, pinned: Boolean) = change(threadIds) { it.copy(pinned = pinned) }
    suspend fun archive(threadIds: List<Long>, archived: Boolean) = change(threadIds) { it.copy(archived = archived) }
    suspend fun setBlocked(threadId: Long, blocked: Boolean) = change(listOf(threadId)) { it.copy(blocked = blocked) }

    private suspend fun change(threadIds: List<Long>, edit: (ThreadRow) -> ThreadRow) =
        lock.withLock { threadIds.forEach { id -> dao.thread(id)?.let { dao.save(edit(it)) } } }

    suspend fun markRead(threadId: Long) {
        dao.markRead(threadId)
        store.markRead(threadId)
    }

    suspend fun markMessageRead(id: Long) {
        dao.markMessageRead(id)
        store.markMessageRead(id)
    }

    /** True for the first of several taps on "retry". */
    suspend fun claimRetry(id: Long): Boolean = dao.claimRetry(id) == 1
    suspend fun setReports(id: Long, left: Int) = dao.setReports(id, left)

    suspend fun setStatus(id: Long, status: SendStatus, partsLeft: Int = 0) {
        dao.setStatus(id, status, partsLeft)
        store.setStatus(id, status)
    }

    suspend fun search(text: String): List<ListRow> {
        val wanted = text.trim()
        if (wanted.isEmpty()) return emptyList()
        return dao.search(wanted.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"))
    }

    /** Codes received in this period that are certain enough to delete for good. */
    suspend fun deletableCodes(from: Long, to: Long): List<Long> = deletable(dao.codes(from, to))

    /** Which of these cleanup would delete, once they are old enough. */
    suspend fun deletable(rows: List<MessageRow>): List<Long> = rows.filter { row ->
        if (!row.incoming || row.label != Label.OTP) return@filter false
        // Businesses send codes as plain texts. A photo or group message is never thrown away automatically.
        if (row.id.isMms) return@filter false
        val thread = dao.thread(row.threadId) ?: return@filter false
        val keptByUser = row.labelByUser || dao.labelsOnMessage(row.id) > 0 || dao.labelsOfThread(row.threadId).isNotEmpty()
        maySafelyDelete(
            Incoming(row.address, row.body, contacts.find(row.address) != null), row.label, thread.section, keptByUser, row.suspicious, packs,
        )
    }.map { it.id }
}
