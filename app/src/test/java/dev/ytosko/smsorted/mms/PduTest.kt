package dev.ytosko.smsorted.mms

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ytosko.smsorted.sms.mms.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PduTest {
    private val picture = ByteArray(5000) { (it * 7).toByte() }
    private val parts = messageParts("Hello, আপনি কেমন? \uD83D\uDE00", Photo(picture, "image/jpeg"))
    private val request = SendRequest("T1", listOf("+1 (555) 010-0001", "+15550100002", "ana@example.test"), parts, 1_700_000_000, deliveryReport = true)

    @Test fun `a notification from the network is understood`() {
        val n = readPdu(notificationPdu()) as Notification
        assertEquals("+15550100001", n.from)
        assertEquals("T18f3a2bc", n.transactionId)
        assertEquals("http://mmsc.example.test/mms?id=18f3a2bc", n.url)
        assertEquals(123456L, n.size)
        assertEquals(172800.0, (n.expiry!! - System.currentTimeMillis() / 1000).toDouble(), 5.0)
    }

    @Test fun `hidden senders, encoded text, unknown headers and named headers do not confuse it`() {
        // From: hidden. Subject: "Hé" in ISO-8859-1. 0xB9 is a header this app does not know. X-A is written out as text.
        val n = readPdu(hex("8C 82 98 41 00 8D 90 89 01 81 96 04 84 48 E9 00 B9 03 01 02 03") + "X-A".toByteArray() + hex("00") + "b".toByteArray() + hex("00 83") + "http://a.test/1".toByteArray() + 0) as Notification
        assertNull(n.from)
        assertEquals("Hé", n.subject)
        assertEquals("http://a.test/1", n.url)
    }

    @Test fun `two-byte alphabets are read to their end`() {
        val subject = "Hi অ".toByteArray(Charsets.UTF_16BE)
        val n = readPdu(hex("8C 82 98 41 00 96") + (subject.size + 5).toByte() + hex("02 03 F7") + subject + hex("00 00 83") + "http://a.test/1".toByteArray() + 0) as Notification
        assertEquals("Hi অ", n.subject)
    }

    @Test fun `a message written by Android's own code is understood`() {
        val m = readPdu(retrievedPdu("+15550100001/TYPE=PLMN", listOf("+15550100009/TYPE=PLMN"), parts, listOf("+15550100002"), "Holiday ছবি")) as Retrieved
        assertTrue(m.ok)
        assertEquals("+15550100001", m.from)
        assertEquals(listOf("+15550100009"), m.to)
        assertEquals(listOf("+15550100002"), m.cc)
        assertEquals("Holiday ছবি", m.subject)
        assertEquals(1_700_000_000L, m.date)
        assertEquals(parts.map { it.type }, m.parts.map { it.type })
        assertArrayEquals(picture, m.parts[1].data)
        assertEquals("Hello, আপনি কেমন? \uD83D\uDE00", m.parts[2].text)
        assertEquals("photo.jpg", m.parts[1].name)
    }

    @Test fun `Android's own code understands what we send`() {
        val sent = androidReads(request.toPdu())!!
        assertEquals("SendReq", sent.javaClass.simpleName)
        val to = (sent.call("getTo") as Array<*>).map { it!!.call("getString") }
        assertEquals(listOf("+15550100001", "+15550100002", "ana@example.test"), to)
        assertTrue("numbers are marked as numbers", "+15550100002/TYPE=PLMN" in String(request.toPdu(), Charsets.ISO_8859_1))
        assertEquals("T1", String(sent.call("getTransactionId") as ByteArray))
        assertEquals(1_700_000_000L, sent.call("getDate"))
        assertEquals(0x80, sent.call("getDeliveryReport"))
        val body = sent.call("getBody")!!
        assertEquals(3, body.call("getPartsNum"))
        val types = (0..2).map { String(body.call("getPart", it)!!.call("getContentType") as ByteArray) }
        assertEquals(listOf("application/smil", "image/jpeg", "text/plain"), types)
        assertArrayEquals(picture, body.call("getPart", 1)!!.call("getData") as ByteArray)
        assertEquals("Hello, আপনি কেমন? \uD83D\uDE00", String(body.call("getPart", 2)!!.call("getData") as ByteArray))
        assertEquals("<photo>", String(body.call("getPart", 1)!!.call("getContentId") as ByteArray))
    }

    @Test fun `the acknowledgement names the message it is about`() {
        val ack = androidReads(receivedPdu("T18f3a2bc"))!!
        assertEquals("NotifyRespInd", ack.javaClass.simpleName)
        assertEquals("T18f3a2bc", String(ack.call("getTransactionId") as ByteArray))
        assertEquals(0x81, ack.call("getStatus"))
    }

    @Test fun `answers from the network`() {
        assertEquals(SendConfirmation(true, "abc"), readPdu(hex("8C 81 98 41 00 8D 92 92 80 8B 61 62 63 00")))
        assertEquals(SendConfirmation(false, null), readPdu(hex("8C 81 98 41 00 8D 92 92 E1")))
        assertEquals(DeliveryReport("abc", true), readPdu(hex("8C 86 8D 92 8B 61 62 63 00 95 81")))
        assertEquals("expired", DeliveryReport("abc", false), readPdu(hex("8C 86 8D 92 8B 61 62 63 00 95 80")))
        val gone = readPdu(hex("8C 84 98 41 00 8D 92 99 E2")) as Retrieved
        assertFalse("the network refused", gone.ok)
    }

    @Test fun `parts inside parts and base64`() {
        val inner = hex("01 01 02 83") + "Hi".toByteArray()
        val encoded = "aGVsbG8=".toByteArray()
        val headers = hex("83") + "Content-Transfer-Encoding".toByteArray() + 0 + "base64".toByteArray() + 0
        val pdu = hex("8C 84 8D 92 84 A3 02 01") + inner.size.toByte() + hex("A6") + inner + headers.size.toByte() + encoded.size.toByte() + headers + encoded
        assertEquals(listOf("Hi", "hello"), (readPdu(pdu) as Retrieved).parts.map { it.text })
    }

    @Test fun `damaged messages are refused, never a crash`() {
        val good = listOf(notificationPdu(), retrievedPdu("+15550100001", listOf("+15550100009"), messageParts("Hi", Photo(ByteArray(40), "image/png"))))
        assertNull(readPdu(ByteArray(0)))
        assertNull(readPdu("not an mms at all".toByteArray()))
        assertNull("claims two billion parts", readPdu(hex("8C 84 84 A3 87 FF FF FF 7F 01 01 83 41")))
        assertNull("claims a part larger than the message", readPdu(hex("8C 84 84 A3 01 01 87 FF FF FF 7F 83 41")))
        good.forEach { pdu -> for (length in 0 until pdu.size) assertNull("cut at $length", readPdu(pdu.copyOf(length))) }
        val random = Random(1)
        repeat(40_000) {
            val bytes = good[it % 2].copyOf()
            repeat(1 + random.nextInt(4)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            readPdu(bytes)
            readPdu(hex("8C 84 84") + random.nextBytes(random.nextInt(60)))
        }
    }
}
