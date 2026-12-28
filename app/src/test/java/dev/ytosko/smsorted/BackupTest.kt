package dev.ytosko.smsorted

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTest {
    /** One phone with its own storage, ids and database. */
    private class Phone : AutoCloseable {
        val db = testDatabase()
        val dao = db.dao()
        val store = FakeStore()
        val organizer = Organizer(store, db) { null }
        val blocked = mutableListOf<String>()
        val refuse = mutableSetOf<String>()
        private val writer = SmsWriter { sms ->
            if (sms.body in refuse) return@SmsWriter null
            val new = store.add(sms.address, sms.body, sms.date, sms.incoming, sms.read)
            store.messages[store.messages.lastIndex] = new.copy(status = sms.status)
            new.id
        }
        val backup = Backup(store, writer, db, organizer) { blocked += it }

        suspend fun save(password: String = PASSWORD, now: Long = 1_000_000): ByteArray =
            ByteArrayOutputStream().also { backup.save(it, password.toCharArray(), now) }.toByteArray()
        suspend fun restore(file: ByteArray, password: String = PASSWORD) = backup.restore({ ByteArrayInputStream(file) }, password.toCharArray())
        suspend fun threadOf(address: String) = dao.threadFor(address)!!
        fun content() = store.messages.map { listOf(it.address, it.body, it.date, it.incoming, it.read, it.status) }.toSet()
        override fun close() = db.close()
    }

    private val old = Phone()
    private val new = Phone()
    private val mom = "+15550100001"
    @After fun close() { old.close(); new.close() }

    private suspend fun problem(block: suspend () -> Unit): Problem =
        try { block(); throw AssertionError("should have been refused") } catch (e: BackupProblem) { e.kind }

    /** Nothing at all may change when a file is refused. */
    private suspend fun refused(file: ByteArray, password: String = PASSWORD): Problem = problem { new.restore(file, password) }.also {
        assertTrue(new.store.messages.isEmpty())
        assertTrue(new.dao.userLabels().first().isEmpty())
        assertTrue(new.dao.choices().first().isEmpty())
    }

    @Test fun `messages come back exactly, on a phone with other ids`() = runTest {
        old.store.add(mom, "Dinner at 7?", 10)
        old.store.add("MYBANK", "482913 is your login code", 20, read = true)
        old.store.add(mom, "Yes", 30, incoming = false, read = true)
        SendStatus.entries.drop(2).forEachIndexed { i, status ->
            old.store.add(mom, "sent $i", 40L + i, incoming = false, read = true)
            old.store.setStatus(old.store.messages.last().id, status)
        }
        old.organizer.indexAll()
        repeat(7) { new.store.add("OTHER$it", "already here", it.toLong()) }
        val before = new.content()
        assertEquals(Restored(added = 6, skipped = 0, labels = 0, failed = 0), new.restore(old.save()))
        assertEquals(before + old.content(), new.content())
        assertEquals("sorted right away", "482913", new.dao.codeList().first().single().message.code)
    }

    @Test fun `photo and group messages are left out, and the count says so`() = runTest {
        val text = old.store.add(mom, "hi", 10)
        old.store.messages += text.copy(id = MMS_IDS + 7, body = "look at this", date = 20)
        val saved = old.backup.save(ByteArrayOutputStream(), PASSWORD.toCharArray(), 1_000_000)
        assertEquals(1, saved.messages)
        new.restore(old.save())
        assertEquals(listOf("hi"), new.store.messages.map { it.body })
    }

    @Test fun `a text that was still being sent comes back as not sent`() = runTest {
        old.store.insertOutgoing(mom, "on my way", 5); old.organizer.indexAll()
        new.restore(old.save())
        assertEquals(SendStatus.FAILED, new.store.messages.single().status)
    }

    @Test fun `unusual text survives, and is recognised again`() = runTest {
        val texts = listOf("আপনার কোড ৪৮২৯১৩। ধন্যবাদ", "👩‍👩‍👧 party 🎉", "line one\nline two\r\n\ttab", "", " ", "null\u0000inside", "half an emoji \uD83C", "long ".repeat(30_000))
        texts.forEachIndexed { i, text -> old.store.add("প্রেরক", text, i.toLong()) }
        old.organizer.indexAll()
        val file = old.save()
        new.restore(file)
        assertEquals(old.content(), new.content())
        assertEquals(0, old.restore(file).added)
    }

    @Test fun `labels, choices and conversation state come back`() = runTest {
        val a = old.store.add(mom, "hi", 1); val b = old.store.add("CLUB", "Dinner moved to 8", 2); val c = old.store.add("SHOP", "hello", 3)
        val d = old.store.add("+15550100002", "yo", 4)
        old.organizer.indexAll()
        val travel = old.dao.add(UserLabel(name = "Travel", color = 7, keepOut = true))
        old.organizer.labelThreads(listOf(a.threadId), travel)
        old.organizer.labelMessage(b.id, travel)
        old.organizer.setLabel(b.id, Label.BILL, always = false)
        old.organizer.setLabel(c.id, Label.PROMO, always = true)
        old.organizer.pin(listOf(a.threadId), true)
        old.organizer.moveThread(b.threadId, Section.PERSONAL)
        old.organizer.archive(listOf(b.threadId), true)
        old.organizer.setBlocked(c.threadId, true)
        old.organizer.trust(d.threadId)

        val result = new.restore(old.save())
        assertEquals(1, result.labels)
        val label = new.dao.userLabels().first().single()
        assertEquals(UserLabel(label.id, "Travel", 7, true), label)
        assertEquals(listOf(mom), new.dao.threadsWith(label.id).first().map { it.thread.address })
        val club = new.dao.messagesWith(label.id).first().single().message
        assertEquals("Dinner moved to 8", club.body); assertEquals(Label.BILL, club.label); assertTrue(club.labelByUser)
        assertTrue(new.threadOf(mom).pinned)
        assertTrue(new.threadOf("CLUB").archived); assertEquals(Section.PERSONAL, new.threadOf("CLUB").userSection)
        assertTrue(new.threadOf("SHOP").blocked); assertEquals(listOf("SHOP"), new.blocked)
        assertTrue(new.threadOf("+15550100002").trusted)
        assertEquals(old.dao.choices().first(), new.dao.choices().first())
    }

    @Test fun `a backup that would miss messages is refused`() = runTest {
        old.store.add(mom, "hi", 1); old.store.pagesLeft = 0
        try { old.save(); throw AssertionError("should have been refused") } catch (_: StorageUnavailable) { }
    }

    @Test fun `restoring twice adds nothing`() = runTest {
        old.store.add(mom, "hi", 1); old.store.add(mom, "hi", 2); old.organizer.indexAll()
        old.organizer.labelThreads(listOf(1), old.dao.add(UserLabel(name = "Family", color = 1)))
        val file = old.save()
        new.restore(file)
        val messages = new.store.messages.toList(); val rows = new.dao.everything().first()
        assertEquals(Restored(added = 0, skipped = 2, labels = 0, failed = 0), new.restore(file))
        assertEquals(messages, new.store.messages); assertEquals(rows, new.dao.everything().first())
        assertEquals(1, new.dao.userLabels().first().size)
    }

    @Test fun `labels are merged by name and the one here is kept`() = runTest {
        old.store.add(mom, "hi", 1); old.organizer.indexAll()
        old.organizer.labelThreads(listOf(1), old.dao.add(UserLabel(name = "family ", color = 1, keepOut = true)))
        old.dao.add(UserLabel(name = "পরিবার", color = 3))
        val mine = new.dao.add(UserLabel(name = "Family", color = 2))
        assertEquals(1, new.restore(old.save()).labels)
        assertEquals(listOf("Family", "পরিবার"), new.dao.userLabels().first().map { it.name })
        assertEquals(UserLabel(mine, "Family", 2, false), new.dao.userLabels().first().first())
        assertEquals(1, new.dao.threadsWith(mine).first().size)
    }

    @Test fun `what the user chose here wins`() = runTest {
        listOf(old, new).forEach { phone ->
            listOf("CLUB", "GYM").forEachIndexed { i, who -> phone.store.add(who, "Dinner moved to 8", i.toLong()) }
            phone.organizer.indexAll()
        }
        old.organizer.moveThread(1, Section.PERSONAL); new.organizer.moveThread(1, Section.BUSINESS)
        old.organizer.setLabel(1, Label.PROMO, always = true); new.organizer.setLabel(1, Label.BILL, always = false)
        old.organizer.setBlocked(2, true); old.organizer.archive(listOf(2), true); new.organizer.pin(listOf(2), true)
        new.restore(old.save())
        assertEquals(Section.BUSINESS, new.threadOf("CLUB").userSection)
        assertEquals("choices are merged part by part", SenderChoice("CLUB", Section.BUSINESS, true, Label.PROMO), new.dao.choice("CLUB"))
        assertEquals(Label.BILL, new.dao.message(1)!!.label)
        val gym = new.threadOf("GYM")
        assertTrue("a pinned conversation is never hidden by a restore", gym.pinned && !gym.blocked && !gym.archived)
    }

    @Test fun `a conversation with news since the backup is not archived again`() = runTest {
        old.store.add(mom, "hi", 1); old.organizer.indexAll(); old.organizer.archive(listOf(1), true)
        val file = old.save(now = 100)
        new.store.add(mom, "are you there?", 200)
        new.restore(file)
        assertFalse(new.threadOf(mom).archived)
    }

    @Test fun `one message the phone refuses does not stop the rest`() = runTest {
        old.store.add(mom, "bad", 1); old.store.add(mom, "good", 2); old.organizer.indexAll()
        new.refuse += "bad"
        assertEquals(Restored(added = 1, skipped = 0, labels = 0, failed = 1), new.restore(old.save()))
    }

    @Test fun `a wrong password is told apart from a damaged file`() = runTest {
        old.store.add(mom, "hi", 1); old.organizer.indexAll()
        val file = old.save()
        assertEquals(Problem.WRONG_PASSWORD, refused(file, "wrong password"))
        assertEquals(Problem.WRONG_PASSWORD, refused(file, PASSWORD + " "))
        assertEquals(Problem.NOT_A_BACKUP, refused("just a photo".toByteArray()))
        assertEquals(Problem.NOT_A_BACKUP, refused(ByteArray(0)))
        assertEquals(Problem.TOO_NEW, refused(file.clone().also { it[8] = 9 }))
    }

    @Test fun `any flipped byte is noticed before anything is written`() = runTest {
        repeat(3) { old.store.add(mom, "hi $it", it.toLong()) }; old.organizer.indexAll()
        val file = old.save()
        val places = (9 until HEADER_SIZE step 6) + listOf(HEADER_SIZE - 1, HEADER_SIZE, HEADER_SIZE + 9, file.size / 2, file.size - 17, file.size - 1)
        places.forEach { at -> assertEquals("byte $at", Problem.DAMAGED, refused(file.clone().also { it[at] = (it[at].toInt() xor 1).toByte() })) }
    }

    @Test fun `cut, swapped, repeated and joined files are damaged`() = runTest {
        repeat(3000) { old.store.add("SENDER${it % 9}", "Message number $it, long enough to need several chunks", it.toLong()) }
        old.organizer.indexAll()
        val file = old.save()
        val step = SEALED_CHUNK
        val chunks = (file.size - HEADER_SIZE + step - 1) / step
        assertTrue("needs at least four chunks, has $chunks", chunks >= 4)
        fun chunk(i: Int) = file.copyOfRange(HEADER_SIZE + i * step, minOf(file.size, HEADER_SIZE + (i + 1) * step))
        val header = file.copyOf(HEADER_SIZE)
        val rest = file.copyOfRange(HEADER_SIZE + 2 * step, file.size)
        mapOf(
            "cut in the header" to file.copyOf(20),
            "only the header" to header,
            "cut inside a chunk" to file.copyOf(HEADER_SIZE + step + 1000),
            "cut between chunks" to file.copyOf(HEADER_SIZE + 2 * step),
            "last byte missing" to file.copyOf(file.size - 1),
            "swapped" to header + chunk(1) + chunk(0) + rest,
            "repeated" to header + chunk(0) + chunk(0) + rest,
            "one missing" to header + chunk(0) + rest,
            "extra at the end" to file + byteArrayOf(0),
            "joined" to file + file,
        ).forEach { (name, bytes) -> assertEquals(name, Problem.DAMAGED, refused(bytes)) }
        assertEquals(3000, new.restore(file).added)
    }

    @Test fun `a chunk from another backup with the same password does not fit`() = runTest {
        old.store.add(mom, "hi", 1); old.organizer.indexAll()
        val one = old.save(); val two = old.save()
        assertFalse("every file is locked differently", one.contentEquals(two))
        assertEquals(Problem.DAMAGED, refused(one.copyOf(HEADER_SIZE) + two.copyOfRange(HEADER_SIZE, two.size)))
    }

    @Test fun `a backup that stopped halfway cannot be mistaken for a whole one`() = runTest {
        repeat(3000) { old.store.add(mom, "Message number $it, long enough to need several chunks", it.toLong()) }
        old.organizer.indexAll()
        val file = ByteArrayOutputStream()
        val full = object : OutputStream() {
            override fun write(b: Int) = throw IOException("disk full")
            override fun write(b: ByteArray, off: Int, len: Int) { if (file.size() > 100_000) throw IOException("disk full"); file.write(b, off, len) }
        }
        try { full.use { old.backup.save(it, PASSWORD.toCharArray(), 1) }; fail() } catch (_: IOException) { }
        assertEquals(Problem.DAMAGED, refused(file.toByteArray()))
    }

    @Test fun `nothing readable is in the file and the password is wiped`() = runTest {
        old.store.add(mom, "a very secret sentence", 1); old.organizer.indexAll()
        val typed = PASSWORD.toCharArray(); val out = ByteArrayOutputStream()
        old.backup.save(out, typed, 1)
        val text = out.toString("ISO-8859-1")
        listOf("secret", mom, PASSWORD).forEach { assertFalse(it in text) }
        assertTrue(typed.all { it == '\u0000' })
        val again = PASSWORD.toCharArray()
        new.backup.restore({ ByteArrayInputStream(out.toByteArray()) }, again)
        assertTrue(again.all { it == '\u0000' })
    }

    @Test fun `five thousand messages, with progress`() = runTest {
        repeat(5000) { old.store.add("+1555${1_000_000 + it % 200}", "Message $it", it / 3L, incoming = it % 4 != 0) }
        old.organizer.indexAll()
        val steps = mutableMapOf<Step, Int>()
        val file = ByteArrayOutputStream()
        val saved = old.backup.save(file, PASSWORD.toCharArray(), 1) { step, done, total -> assertTrue(done <= total); steps[step] = done }
        assertEquals(5000, saved.messages)
        val restored = new.backup.restore({ ByteArrayInputStream(file.toByteArray()) }, PASSWORD.toCharArray()) { step, done, total -> assertTrue(done <= total); steps[step] = done }
        assertEquals(5000, restored.added)
        assertEquals(old.content(), new.content())
        assertEquals(mapOf(Step.PREPARING to 0, Step.SAVING to 5000, Step.CHECKING to 5000, Step.ADDING to 5000, Step.SORTING to 5000), steps)
    }

    private companion object { const val PASSWORD = "correct horse ঘোড়া" }
}
