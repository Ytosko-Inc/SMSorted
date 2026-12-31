package dev.ytosko.smsorted

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrganizerTest {
    private val db = testDatabase()
    private val dao = db.dao()
    private val store = FakeStore()
    private val people = mutableMapOf<String, Person>()
    private val organizer = Organizer(store, db) { people[it] }
    private val mom = "+15550100001"
    private val stranger = "+15550100142"
    @After fun close() = db.close()

    private suspend fun recent(s: Section) = dao.recent(s).first()

    @Test fun `one bank with transactions and a code appears correctly in each tab`() = runTest {
        store.add("MYBANK", "Your account was credited \$1,200.00", 1)
        store.add("MYBANK", "Your account was debited \$40.00", 2, read = true)
        store.add("MYBANK", "482913 is your login code", 3)
        organizer.indexAll()
        val business = recent(Section.BUSINESS).single()
        assertEquals("482913", business.message.code)
        assertEquals(2, business.unread)
        assertEquals(listOf("482913"), dao.codeList().first().map { it.message.code })
        val bank = dao.byLabel(Label.BANK).first().single()
        assertEquals("Your account was debited \$40.00", bank.message.body)
        assertEquals("the unread code is not counted here", 1, bank.unread)
    }

    @Test fun `sorting everything twice changes nothing and reports progress`() = runTest {
        repeat(1200) { store.add("S$it", "Hello $it", it.toLong()) }
        val seen = mutableListOf<Int>()
        organizer.indexAll { done, total -> seen += done; assertEquals(1200, total) }
        val first = dao.everything().first()
        organizer.indexAll()
        assertEquals(first, dao.everything().first())
        assertEquals(1200, seen.last())
        assertTrue("reports along the way", seen.size > 1)
    }

    @Test fun `a quick check finds new, read and deleted messages without sorting everything again`() = runTest {
        repeat(1500) { store.add("S$it", "Hello $it", it.toLong()) }
        organizer.indexAll()
        val untouched = dao.message(5)!!.copy(label = Label.PROMO) // would be lost if everything were sorted again
        dao.save(listOf(untouched))
        val old = store.add("LATE", "482913 is your login code", 2)
        store.markRead(store.messages[1499].threadId)
        store.delete(listOf(9))
        organizer.indexChanges()
        assertEquals("482913", dao.message(old.id)!!.code)
        assertTrue(dao.message(1500)!!.read)
        assertNull(dao.message(9))
        assertEquals(Label.PROMO, dao.message(5)!!.label)
    }

    @Test fun `saving a stranger as a contact updates names and sorting`() = runTest {
        store.add(stranger, "50% off today. Reply STOP to opt out", 1); organizer.indexAll()
        assertEquals(1, recent(Section.BUSINESS).size)
        people[stranger] = Person("Nadia", null)
        organizer.refreshContacts()
        val row = recent(Section.PERSONAL).single()
        assertEquals("Nadia", row.thread.name); assertNull(row.message.label)
    }

    /** People already have this database. If it changes, raise its version and add a migration, or the app crashes after the update. */
    @Test fun `the database is still the one people have`() {
        val found = db.openHelper.writableDatabase.query("SELECT identity_hash FROM room_master_table").use { it.moveToFirst(); it.getString(0) }
        assertEquals("version 1 to dd7743d1aeea54f87751eedb371a0320", 1 to "dd7743d1aeea54f87751eedb371a0320", db.openHelper.writableDatabase.version to found)
    }

    @Test fun `an empty answer from the phone does not wipe what the user organized`() = runTest {
        val m = store.add(mom, "hi", 1); store.add(stranger, "hello", 2); organizer.indexAll()
        organizer.pin(listOf(m.threadId), true)
        val all = store.messages.toList()
        store.messages.clear(); organizer.indexChanges()
        store.messages += all[1]; store.allowed = false; organizer.indexChanges()
        store.messages.clear(); store.messages += all; store.allowed = true; organizer.indexChanges()
        assertTrue(dao.thread(m.threadId)!!.pinned)
    }

    @Test fun `deleting a conversation also deletes what was not sorted yet, and refuses when it cannot`() = runTest {
        val m = store.add(mom, "hi", 5); organizer.index(m); store.add(mom, "older, not sorted yet", 1)
        store.allowed = false
        try { organizer.deleteThreads(listOf(m.threadId)); fail("should refuse") } catch (_: StorageUnavailable) { }
        store.allowed = true; organizer.deleteThreads(listOf(m.threadId))
        assertTrue(store.messages.isEmpty())
    }

    @Test fun `messages deleted by another app disappear`() = runTest {
        val gone = store.add(mom, "hi", 1); store.add(mom, "there", 2)
        organizer.indexAll(); store.delete(listOf(gone.id)); organizer.indexAll()
        assertNull(dao.message(gone.id))
        assertEquals("there", dao.everything().first().single().message.body)
    }

    @Test fun `contacts and strangers go to Personal`() = runTest {
        people[mom] = Person("Mom", null)
        store.add(mom, "the gate code is 4821", 1); store.add(stranger, "Hi, is this still your number?", 2)
        organizer.indexAll()
        val rows = recent(Section.PERSONAL)
        assertEquals(listOf(true, false), rows.map { it.thread.unknownSender })
        assertEquals("Mom", rows[1].thread.name)
        assertNull(rows[1].message.label)
    }

    @Test fun `replying STOP does not make a promotion personal, a real reply does`() = runTest {
        store.add(stranger, "MEGA SALE! 50% off. Reply STOP to opt out", 1); store.add(stranger, "STOP", 2, incoming = false)
        organizer.indexAll()
        assertEquals(1, recent(Section.BUSINESS).size)
        store.add(stranger, "Do you still have the blue one?", 3, incoming = false)
        organizer.indexAll()
        assertEquals(1, recent(Section.PERSONAL).size)
    }

    @Test fun `one personal looking text brings a number back to Personal`() = runTest {
        organizer.index(store.add(stranger, "50% off today. Reply STOP to opt out", 1))
        assertEquals(1, recent(Section.BUSINESS).size)
        organizer.index(store.add(stranger, "Hello, I'm outside with your parcel", 2))
        assertEquals(1, recent(Section.PERSONAL).size)
    }

    @Test fun `moving a conversation sticks, also for new messages`() = runTest {
        val m = store.add("CLINIC", "See you on Monday", 1); organizer.indexAll()
        organizer.moveThread(m.threadId, Section.PERSONAL)
        organizer.index(store.add("CLINIC", "Please bring your card", 2)); organizer.indexAll()
        assertEquals(1, recent(Section.PERSONAL).size)
    }

    @Test fun `a corrected label sticks, and always applies only when asked`() = runTest {
        val m = store.add("CLUB", "Dinner moved to 8", 1); store.add("CLUB", "Bring shoes", 2); organizer.indexAll()
        organizer.setLabel(m.id, Label.PROMO, always = false); organizer.indexAll()
        assertEquals(listOf(Label.PROMO, null), store.messages.map { dao.message(it.id)!!.label })
        organizer.setLabel(m.id, Label.PROMO, always = true)
        organizer.index(store.add("CLUB", "New hours", 3))
        assertEquals(List(3) { Label.PROMO }, store.messages.map { dao.message(it.id)!!.label })
    }

    @Test fun `always for a sender never swallows its codes`() = runTest {
        val m = store.add("CLUB", "Dinner moved to 8", 1); organizer.indexAll()
        organizer.setLabel(m.id, Label.PROMO, always = true)
        val code = store.add("CLUB", "Your login code is 5527", 2); organizer.index(code)
        assertEquals(Label.OTP, dao.message(code.id)!!.label)
    }

    @Test fun `a folder label hides whole conversations but not one with a single labelled message`() = runTest {
        val a = store.add(mom, "hi", 1); val b = store.add(stranger, "hello", 2); organizer.indexAll()
        val folder = dao.add(UserLabel(name = "Travel", color = 1, keepOut = true))
        organizer.labelThreads(listOf(a.threadId), folder); organizer.labelMessage(b.id, folder)
        assertEquals(listOf(stranger), recent(Section.PERSONAL).map { it.thread.address })
        assertEquals(2, dao.everything().first().size)
        assertEquals(listOf(mom), dao.threadsWith(folder).first().map { it.thread.address })
        assertEquals(listOf("hello"), dao.messagesWith(folder).first().map { it.message.body })
    }

    @Test fun `trusting a number clears its scam warning`() = runTest {
        val m = store.add(stranger, "Your bank account is locked. Verify now: http://example.test", 1); organizer.indexAll()
        assertTrue(dao.message(m.id)!!.suspicious)
        organizer.trust(m.threadId); organizer.indexAll()
        assertFalse(dao.message(m.id)!!.suspicious)
    }

    @Test fun `deleting removes messages, labels and empty conversations everywhere`() = runTest {
        val m = store.add(mom, "hi", 1); organizer.indexAll()
        organizer.labelMessage(m.id, dao.add(UserLabel(name = "Keep", color = 1)))
        organizer.deleteThreads(listOf(m.threadId))
        assertTrue(store.messages.isEmpty()); assertNull(dao.thread(m.threadId)); assertEquals(0, dao.labelsOnMessage(m.id))
    }

    @Test fun `pinned first, search finds names, text and odd characters`() = runTest {
        people[mom] = Person("Mom", null)
        val m = store.add(mom, "100% sure_thing", 1); store.add(stranger, "newer", 2); organizer.indexAll()
        organizer.pin(listOf(m.threadId), true)
        assertEquals("Mom", dao.everything().first().first().thread.name)
        assertEquals(1, organizer.search("mom").size)
        assertEquals(1, organizer.search("100%").size)
        assertEquals("an underscore is not a wildcard", 0, organizer.search("n_wer").size)
        assertEquals(0, organizer.search("  ").size)
    }
}
