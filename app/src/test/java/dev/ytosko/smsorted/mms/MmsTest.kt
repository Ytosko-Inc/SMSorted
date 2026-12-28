package dev.ytosko.smsorted.mms

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.data.*
import dev.ytosko.smsorted.notify.Alert
import dev.ytosko.smsorted.notify.Channel
import dev.ytosko.smsorted.sms.OutgoingTexts
import dev.ytosko.smsorted.sms.SmsGateway
import dev.ytosko.smsorted.sms.mms.*
import dev.ytosko.smsorted.testDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MmsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = testDatabase()
    private val dao = db.dao()
    private val people = mutableMapOf<String, Person>()
    private var own = emptyList<String>()
    private var time = 1_700_000_000_000L
    private val gateway = FakeGateway()
    private val alerts = mutableListOf<Alert>()
    private val texts = mutableListOf<String>()
    private var reports = false
    private lateinit var mms: MmsStore
    private lateinit var store: AndroidMessageStore
    private lateinit var organizer: Organizer
    private lateinit var incoming: IncomingMms
    private lateinit var outgoing: OutgoingTexts

    private val ana = "+15550100001"
    private val ben = "+15550100002"
    private val me = "+15550100009"
    private val picture = ByteArray(3000) { (it * 3).toByte() }

    @Before fun start() { FakePhone.install(); restart() }
    @After fun close() = db.close()

    /** As after the phone or the app was restarted: only what was stored is left. */
    private fun restart() {
        mms = MmsStore(context, { own }) { time }
        store = AndroidMessageStore(context, mms)
        organizer = Organizer(store, db) { people[it] }
        val plain = object : SmsGateway {
            override fun split(body: String) = listOf(body)
            override fun send(id: Long, address: String, parts: List<String>, sim: Int?) { texts += address }
        }
        outgoing = OutgoingTexts(store, organizer, plain, OutgoingMms(mms, organizer, gateway) { reports }) { time }
        incoming = IncomingMms(context, mms, organizer, { people[it] }, { alerts += it }, gateway) { outgoing.delivered(it) }
    }

    private fun message(from: String? = ana, to: List<String> = listOf(me), text: String = "", photo: Boolean = true) =
        retrievedPdu(from, to, messageParts(text, if (photo) Photo(picture, "image/jpeg") else null))

    private suspend fun receive(transaction: String, pdu: ByteArray?, from: String = ana) {
        incoming.pushed(notificationPdu(from, transaction, "http://mmsc.example.test/$transaction"), 1)
        incoming.downloaded(gateway.downloads.last().id, pdu)
    }

    private suspend fun all() = dao.everything().first()
    private suspend fun conversation(row: ListRow) = dao.newest(row.thread.threadId, 100)
    private suspend fun rows() = dao.messages(dao.messageIds())

    @Test fun `a photo is fetched, saved for every app, acknowledged and announced`() = runTest {
        incoming.pushed(notificationPdu(), 2)
        val waiting = all().single().message
        assertEquals("visible while it is being fetched", SendStatus.SENDING, waiting.status)
        assertTrue(waiting.isWaiting)
        assertEquals("http://mmsc.example.test/mms?id=18f3a2bc", gateway.downloads.single().url)
        assertEquals(2, gateway.downloads.single().subId)
        assertTrue("nothing to announce yet", alerts.isEmpty())

        incoming.downloaded(waiting.id, message(text = "Look at this"))
        val row = all().single()
        assertEquals("Look at this", row.message.body)
        assertEquals(SendStatus.NONE, row.message.status)
        assertEquals(ana, row.thread.address)
        assertEquals(1, row.unread)
        val photo = row.message.attachments.single()
        assertEquals("image/jpeg", photo.type)
        assertArrayEquals(picture, context.contentResolver.openInputStream(MmsStore.partUri(photo.id))!!.readBytes())
        assertEquals("the note is replaced", 1, FakePhone.count("pdu"))
        assertEquals(1, FakePhone.count("addr", "type = 137 AND address = '$ana'"))
        assertEquals(1, FakePhone.count("addr", "type = 151 AND address = '$me'"))
        assertEquals(listOf("T18f3a2bc"), gateway.acknowledged)
        assertEquals("Look at this", alerts.single().text)
        assertEquals(row.message.id, alerts.single().messageId)
    }

    @Test fun `a photo without words says that it is a photo`() = runTest {
        receive("T1", message())
        assertEquals("Photo", alerts.single().text)
        assertEquals("Photo", all().single().message.words(context))
    }

    @Test fun `a failed download stays, survives a restart and can be tried again`() = runTest {
        receive("T1", null)
        assertEquals(SendStatus.FAILED, all().single().message.status)
        assertEquals(1, alerts.size)
        assertTrue(gateway.acknowledged.isEmpty())
        restart(); organizer.indexAll()
        val row = all().single()
        assertEquals(SendStatus.FAILED, row.message.status)
        assertTrue(row.message.isWaiting)

        incoming.retry(row.message.id)
        assertEquals(SendStatus.SENDING, all().single().message.status)
        organizer.indexAll()
        assertEquals("still being fetched", SendStatus.SENDING, all().single().message.status)
        incoming.downloaded(row.message.id, null)
        assertEquals("the user is watching, no second alert", 1, alerts.size)
        incoming.retry(row.message.id)
        incoming.downloaded(row.message.id, message(text = "At last"))
        assertEquals("At last", all().single().message.body)
        assertEquals(1, FakePhone.count("pdu"))
    }

    @Test fun `a restart in the middle of a download leaves something to tap`() = runTest {
        incoming.pushed(notificationPdu(), 1)
        restart(); organizer.indexAll()
        assertEquals(SendStatus.FAILED, all().single().message.status)
    }

    @Test fun `damaged, refused and unsavable messages are kept for another try`() = runTest {
        receive("T1", message().copyOf(500))
        receive("T2", hex("8C 84 98 41 00 8D 92 99 E2"), ben)
        FakePhone.refuse = "part"
        receive("T3", message(), "+15550100003")
        FakePhone.refuse = null
        assertEquals(3, all().size)
        assertTrue(rows().all { it.status == SendStatus.FAILED && it.isWaiting })
        assertEquals("nothing half saved", 3, FakePhone.count("pdu"))
        assertTrue(gateway.acknowledged.isEmpty())
        gateway.breaks = true
        incoming.pushed(notificationPdu("+15550100004", "T4", "http://a.test/4"), 1)
        assertEquals("no network at all", 4, rows().count { it.status == SendStatus.FAILED })
    }

    @Test fun `a note that cannot be read or saved is still announced`() = runTest {
        incoming.pushed(notificationPdu().copyOf(20), 1)
        incoming.pushed(null, 1)
        FakePhone.refuse = "pdu"
        incoming.pushed(notificationPdu(), 1)
        assertEquals(3, alerts.size)
        assertTrue(all().isEmpty())
    }

    @Test fun `if our own sorting breaks, the photo is still saved and announced`() = runTest {
        db.close()
        receive("T1", message(text = "important"))
        assertEquals(1, FakePhone.count("pdu", "m_type = 132"))
        assertEquals("important", alerts.single().text)
    }

    @Test fun `the same offer twice is fetched once`() = runTest {
        val note = notificationPdu()
        incoming.pushed(note, 1); incoming.pushed(note, 1)
        assertEquals(1, gateway.downloads.size)
        incoming.downloaded(gateway.downloads.single().id, message())
        incoming.pushed(note, 1)
        assertEquals(1, gateway.downloads.size)
        assertEquals("told again that we have it", 2, gateway.acknowledged.size)
        assertEquals(1, FakePhone.count("pdu"))
    }

    @Test fun `deleting while it is being fetched means it stays deleted`() = runTest {
        incoming.pushed(notificationPdu(), 1)
        organizer.deleteThreads(all().map { it.thread.threadId })
        incoming.downloaded(gateway.downloads.single().id, message())
        assertTrue(all().isEmpty()); assertEquals(0, FakePhone.count("pdu")); assertTrue(alerts.isEmpty())
    }

    @Test fun `a group has everyone's name, one conversation, and answers go to all`() = runTest {
        people[ana] = Person("Ana", null)
        own = listOf("5550100009")
        receive("T1", message(ana, listOf(me, ben), "Dinner?", photo = false))
        receive("T2", message(ben, listOf(ana, me), "Yes!", photo = false), ben)
        val row = all().single()
        assertEquals(setOf(ana, ben), members(row.thread.address).toSet())
        assertEquals(setOf("Ana", ben), row.thread.name!!.split(", ").toSet())
        assertEquals("each message knows who wrote it", listOf(ben, ana), conversation(row).map { it.address })
        assertEquals(listOf("Ana: Dinner?", "$ben: Yes!"), alerts.map { it.text })
        assertTrue(alerts.all { it.title == row.thread.name && isGroup(it.address) && it.channel == Channel.PERSONAL })

        val id = outgoing.send(row.thread.address, "See you there")!!
        assertEquals("same conversation", row.thread.threadId, dao.message(id)!!.threadId)
        val to = (androidReads(gateway.sent.single().second)!!.call("getTo") as Array<*>).map { it!!.call("getString") }
        assertEquals(setOf(ana, ben), to.toSet())
        assertTrue(texts.isEmpty())
        val before = all()
        restart(); organizer.indexAll()
        assertEquals("sorting again changes nothing", before, all())
        organizer.index(store.insertIncoming(ana, "just you", time))
        assertEquals("a text from Ana alone is a separate conversation", 2, all().size)
    }

    @Test fun `our own number is learned from a photo sent only to us`() = runTest {
        receive("T1", message(ben, listOf(me)), ben)
        receive("T2", message(ana, listOf(me, ben), "Hi both"))
        assertEquals(setOf(ana, ben), members(all().first { isGroup(it.thread.address) }.thread.address).toSet())
    }

    @Test fun `a message to one person is never a group, even when our number is unknown`() = runTest {
        receive("T1", message(ana, listOf(me)))
        assertEquals(ana, all().single().thread.address)
    }

    @Test fun `texts and photos with the same number do not mix`() = runTest {
        val text = store.insertIncoming(ana, "plain text", time)
        receive("T1", null)
        FakePhone.db.execSQL("UPDATE pdu SET _id = ${text.id}"); FakePhone.db.execSQL("UPDATE addr SET msg_id = ${text.id}")
        organizer.indexAll()
        val photo = text.id + MMS_IDS
        assertEquals(setOf(text.id, photo), store.ids())
        assertEquals(2, store.count())
        assertEquals(setOf(text.id, photo), dao.messageIds().toSet())
        organizer.markRead(text.threadId)
        assertEquals(0, FakePhone.count("sms", "read = 0") + FakePhone.count("pdu", "read = 0"))
        organizer.deleteMessages(listOf(photo))
        assertEquals("plain text", all().single().message.body)
        assertEquals(1, FakePhone.count("sms")); assertEquals(0, FakePhone.count("pdu")); assertEquals(0, FakePhone.count("addr"))
    }

    @Test fun `deleting a text leaves the photo with the same number`() = runTest {
        receive("T1", message())
        val photo = rows().single().id
        val text = store.insertIncoming(ana, "plain text", time)
        FakePhone.db.execSQL("UPDATE sms SET _id = ${photo - MMS_IDS}")
        organizer.indexAll()
        organizer.deleteMessages(listOf(photo - MMS_IDS))
        assertEquals(listOf(photo), dao.messageIds()); assertEquals(1, FakePhone.count("pdu")); assertEquals(0, FakePhone.count("sms"))
        assertNotEquals(text.id, photo)
    }

    @Test fun `old messages of both kinds are read page by page, in order, without gaps`() = runTest {
        repeat(30) { i ->
            time = 1_700_000_000_000L + (i / 4) * 1000 + if (i % 3 == 0) 0 else 500
            if (i % 2 == 0) store.insertIncoming(ana, "text $i", time) else mms.saveOutgoing(listOf(ana), messageParts("photo $i", null), false)
        }
        val found = mutableListOf<Sms>()
        while (true) {
            val last = found.lastOrNull()
            found += store.page(last?.date ?: Long.MAX_VALUE, last?.id ?: Long.MAX_VALUE, 4).ifEmpty { break }
        }
        assertEquals(30, found.size); assertEquals(store.ids(), found.map { it.id }.toSet())
        assertEquals(found.map { it.date }.sortedDescending(), found.map { it.date })
    }

    @Test fun `messages from another app show their subject, text and attachments, drafts stay hidden`() = runTest {
        val thread = FakePhone.thread(listOf(ana))
        FakePhone.db.execSQL("INSERT INTO pdu (_id, thread_id, date, msg_box, m_type, read, sub, sub_cs) VALUES (7, $thread, 1700000000, 1, 132, 1, ?, 106)", arrayOf(String("ছবি".toByteArray(), Charsets.ISO_8859_1)))
        FakePhone.db.execSQL("INSERT INTO addr (msg_id, address, type, charset) VALUES (7, '$ana', 137, 106)")
        FakePhone.db.execSQL("INSERT INTO part (mid, seq, ct, text) VALUES (7, -1, 'application/smil', '<smil/>'), (7, 0, 'text/plain', 'Our trip'), (7, 1, 'video/mp4', NULL)")
        FakePhone.db.execSQL("INSERT INTO part (mid, seq, ct, cl) VALUES (7, 2, 'text/x-vCard', 'ana.vcf')")
        FakePhone.db.execSQL("INSERT INTO pdu (_id, thread_id, date, msg_box, m_type) VALUES (8, $thread, 1700000001, 3, 128), (9, $thread, 1700000001, 1, 134)")
        organizer.indexAll()
        val m = all().single().message
        assertEquals("ছবি\nOur trip", m.body)
        assertEquals(listOf("video/mp4" to "", "text/x-vcard" to "ana.vcf"), m.attachments.map { it.type to it.name })
        assertEquals(1_700_000_000_000L, m.date); assertTrue(m.incoming && m.read)
    }

    @Test fun `sending a photo goes through the same steps as a text`() = runTest {
        reports = true
        val id = outgoing.send(ana, "Look", Photo(picture, "image/jpeg"))!!
        assertTrue(id.isMms)
        assertEquals(SendStatus.SENDING, dao.message(id)!!.status)
        val body = androidReads(gateway.sent.single().second)!!.call("getBody")!!
        assertArrayEquals(picture, body.call("getPart", 1)!!.call("getData") as ByteArray)
        outgoing.answered(id, ok = true, reply = hex("8C 81 98 41 00 8D 92 92 80 8B 61 62 63 00"))
        assertEquals(SendStatus.SENT, dao.message(id)!!.status); assertEquals(1, FakePhone.count("pdu", "msg_box = 2"))
        incoming.pushed(hex("8C 86 8D 92 8B 61 62 63 00 95 81"), 1)
        assertEquals(SendStatus.DELIVERED, dao.message(id)!!.status)
        restart(); organizer.indexAll()
        assertEquals(SendStatus.DELIVERED, dao.message(id)!!.status)
        assertTrue("a report is not a message", alerts.isEmpty())
    }

    @Test fun `a refused or unsent photo fails and can be sent again after a restart`() = runTest {
        val id = outgoing.send(ana, "", Photo(picture, "image/jpeg"))!!
        outgoing.answered(id, ok = true, reply = hex("8C 81 98 41 00 8D 92 92 E1"))
        assertEquals("the network said no", SendStatus.FAILED, dao.message(id)!!.status)
        restart(); organizer.indexAll()
        assertEquals(SendStatus.FAILED, dao.message(id)!!.status)
        outgoing.retry(id)
        assertArrayEquals("the very same message", gateway.sent[0].second, gateway.sent[1].second)
        outgoing.answered(id, ok = false, reply = null)
        assertEquals(SendStatus.FAILED, dao.message(id)!!.status)
        gateway.breaks = true; outgoing.retry(id)
        assertEquals(SendStatus.FAILED, dao.message(id)!!.status); assertEquals(1, FakePhone.count("pdu"))
    }

    @Test fun `a text to one person stays an ordinary text`() = runTest {
        assertFalse(outgoing.send(ana, "hi")!!.isMms)
        assertEquals(listOf(ana), texts); assertTrue(gateway.sent.isEmpty())
        assertNull(outgoing.send("$ana, $ben", "  "))
    }

    @Test fun `silenced groups stay silent`() = runTest {
        own = listOf(me)
        receive("T1", message(ana, listOf(me, ben)))
        organizer.setBlocked(all().single().thread.threadId, true)
        receive("T2", message(ana, listOf(me, ben)))
        assertEquals(1, alerts.size); assertEquals(2, FakePhone.count("pdu"))
    }
}
