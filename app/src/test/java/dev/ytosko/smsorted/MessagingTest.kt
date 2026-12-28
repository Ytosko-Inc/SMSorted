package dev.ytosko.smsorted

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.cleanup.CodeCleanup
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.notify.Alert
import dev.ytosko.smsorted.notify.Channel
import dev.ytosko.smsorted.sms.IncomingHandler
import dev.ytosko.smsorted.sms.OutgoingTexts
import dev.ytosko.smsorted.sms.SmsGateway
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MessagingTest {
    private val db = testDatabase()
    private val dao = db.dao()
    private val store = FakeStore()
    private val people = mutableMapOf<String, Person>()
    private val organizer = Organizer(store, db) { people[it] }
    private val alerts = mutableListOf<Alert>()
    private val incoming = IncomingHandler(store, organizer, { alerts += it })
    private val hour = 3_600_000L
    @After fun close() = db.close()

    @Test fun `a long text in three parts becomes one message`() = runTest {
        incoming.handle("+15550100001", listOf("one ", "two ", "three"), 5)
        assertEquals(listOf("one two three"), store.messages.map { it.body })
        assertEquals(1, alerts.size)
    }

    @Test fun `if our own sorting breaks, the text is still saved and announced`() = runTest {
        db.close()
        incoming.handle("+15550100001", listOf("important"), 5)
        assertEquals("important", store.messages.single().body)
        assertEquals("important", alerts.single().text)
        assertEquals(Channel.PERSONAL, alerts.single().channel)
    }

    @Test fun `codes can be copied, promotions are silent`() = runTest {
        incoming.handle("MYBANK", listOf("482913 is your login code"), 1)
        incoming.handle("SHOP", listOf("Winter sale: 40% off"), 2)
        incoming.handle("MYBANK", listOf("Your account was debited \$40.00"), 3)
        assertEquals(listOf(Channel.CODES, Channel.PROMOTIONS, Channel.BUSINESS), alerts.map { it.channel })
        assertEquals("482913", alerts[0].code)
    }

    @Test fun `a suspected scam warns and offers no copy button`() = runTest {
        incoming.handle("+15550100187", listOf("Your bank account is locked. Verify now, code 482913: http://example.test"), 1)
        assertTrue(alerts.single().possibleScam); assertNull(alerts.single().code)
    }

    @Test fun `blocked businesses are kept but stay silent`() = runTest {
        incoming.handle("SHOP", listOf("Sale!"), 1)
        organizer.setBlocked(store.messages[0].threadId, true)
        incoming.handle("SHOP", listOf("Another sale!"), 2)
        assertEquals(2, store.messages.size); assertEquals(1, alerts.size)
    }

    @Test fun `a new text brings an archived conversation back`() = runTest {
        incoming.handle("+15550100001", listOf("hi"), 1)
        organizer.archive(listOf(store.messages[0].threadId), true)
        incoming.handle("+15550100001", listOf("hello again"), 2)
        assertFalse(dao.thread(store.messages[0].threadId)!!.archived)
    }

    private val sent = mutableListOf<Triple<Long, String, Int>>()
    private var gatewayBreaks = false
    private val sims = mutableListOf<Int?>()
    private val texts = OutgoingTexts(store, organizer, object : SmsGateway {
        override fun split(body: String) = body.chunked(10)
        override fun send(id: Long, address: String, parts: List<String>, sim: Int?) {
            if (gatewayBreaks) error("no signal"); sent += Triple(id, address, parts.size); sims += sim
        }
    }) { 100L }
    private suspend fun status(id: Long) = dao.message(id)!!.status

    @Test fun `replies leave from the SIM the text arrived on, until the user picks another`() = runTest {
        incoming.handle("+15550100001", listOf("hi"), 1, sim = 2)
        val id = texts.send("+15550100001", "hello")!!
        texts.send("+15550100001", "from my other number", sim = 1)
        incoming.handle("+15550100001", listOf("ok"), 2, sim = 2)
        texts.send("+15550100001", "still my choice")
        texts.retry(id)
        assertEquals(listOf<Int?>(2, 1, 1, 1), sims)
    }

    @Test fun `with one SIM nothing is remembered`() = runTest {
        texts.send("+15550100001", "hello")
        assertEquals(listOf<Int?>(null), sims)
    }

    @Test fun `sending goes from sending to sent to delivered`() = runTest {
        val id = texts.send("+15550100001", "hello")!!
        assertEquals(SendStatus.SENDING, status(id))
        texts.partSent(id, ok = true); assertEquals(SendStatus.SENT, status(id))
        texts.delivered(id); assertEquals(SendStatus.DELIVERED, status(id))
        assertEquals(SendStatus.DELIVERED, store.messages.single().status)
    }

    @Test fun `one failed part fails the whole message, and retry reuses it`() = runTest {
        val id = texts.send("+15550100001", "a message longer than ten")!!
        texts.partSent(id, true); assertEquals("still waiting", SendStatus.SENDING, status(id))
        texts.partSent(id, false); texts.partSent(id, true)
        assertEquals(SendStatus.FAILED, status(id))
        texts.retry(id)
        assertEquals(SendStatus.SENDING, status(id)); assertEquals(1, store.messages.size); assertEquals(2, sent.size)
    }

    @Test fun `no signal means failed, not a crash, and blank texts are not sent`() = runTest {
        gatewayBreaks = true
        assertEquals(SendStatus.FAILED, status(texts.send("+15550100001", "hello")!!))
        assertNull(texts.send("+15550100001", "   ")); assertEquals(1, store.messages.size)
    }

    @Test fun `cleanup deletes only used codes, only after a day, only new ones`() = runTest {
        people["+15550100001"] = Person("Mom", null)
        val old = store.add("MYBANK", "111111 is your login code", 1 * hour)
        val code = store.add("MYBANK", "482913 is your login code", 10 * hour)
        val friend = store.add("+15550100001", "the gate code is 4821", 10 * hour)
        val money = store.add("MYBANK", "Your account was debited \$40.00", 10 * hour)
        val kept = store.add("MYBANK", "552013 is your login code", 10 * hour)
        organizer.indexAll()
        organizer.labelMessage(kept.id, dao.add(UserLabel(name = "Important", color = 1)))
        val cleanup = CodeCleanup(organizer)
        assertEquals("off means off", 0, cleanup.run(enabledSince = null, now = 100 * hour))
        assertEquals(0, cleanup.run(enabledSince = 5 * hour, now = 33 * hour))
        assertEquals(1, cleanup.run(enabledSince = 5 * hour, now = 34 * hour))
        assertEquals(setOf(old.id, friend.id, money.id, kept.id), store.ids())
        assertNull(dao.message(code.id))
        assertEquals("old codes are only counted until the user confirms", listOf(old.id), cleanup.oldCodes(now = 100 * hour))
    }
}
