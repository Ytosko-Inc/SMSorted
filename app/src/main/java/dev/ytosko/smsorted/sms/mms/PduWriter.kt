package dev.ytosko.smsorted.sms.mms

import android.util.Patterns
import java.io.ByteArrayOutputStream

class SendRequest(val transactionId: String, val to: List<String>, val parts: List<MmsPart>, val date: Long, val deliveryReport: Boolean)

/** M-Send.req: a message we send. */
fun SendRequest.toPdu(): ByteArray = PduWriter().run {
    byte(Field.MESSAGE_TYPE); byte(MessageType.SEND_REQUEST)
    byte(Field.TRANSACTION_ID); text(transactionId)
    byte(Field.VERSION); byte(MMS_1_2 or 0x80)
    byte(Field.DATE); long(date)
    // The network fills in our own number.
    byte(Field.FROM); byte(1); byte(0x81)
    to.forEach { byte(Field.TO); encoded(wireAddress(it)) }
    byte(Field.MESSAGE_CLASS); byte(0x80)
    byte(Field.EXPIRY); sized { byte(0x81); long(WEEK) }
    byte(Field.PRIORITY); byte(0x81)
    byte(Field.DELIVERY_REPORT); byte(if (deliveryReport) 0x80 else 0x81)
    byte(Field.READ_REPORT); byte(0x81)
    byte(Field.CONTENT_TYPE)
    val first = parts.first()
    sized {
        type(RELATED)
        byte(0x8A); text("<${first.contentId}>")
        byte(0x89); text(first.type)
    }
    uintvar(parts.size)
    parts.forEach { part ->
        val headers = PduWriter().apply {
            sized {
                type(part.type)
                byte(0x85); text(part.name)
                if (part.charset != 0) { byte(0x81); byte(part.charset or 0x80) }
            }
            byte(0xC0); byte('"'.code); text("<${part.contentId}>")
            byte(0x8E); text(part.name)
        }.bytes()
        uintvar(headers.size)
        uintvar(part.data.size)
        raw(headers)
        raw(part.data)
    }
    bytes()
}

/** M-NotifyResp.ind: tells the network we have the message, so it stops offering it. */
fun receivedPdu(transactionId: String): ByteArray = PduWriter().run {
    byte(Field.MESSAGE_TYPE); byte(MessageType.NOTIFY_RESPONSE)
    byte(Field.TRANSACTION_ID); text(transactionId)
    byte(Field.VERSION); byte(MMS_1_2 or 0x80)
    byte(Field.STATUS); byte(STATUS_RETRIEVED)
    bytes()
}

private const val WEEK = 7L * 24 * 60 * 60

private fun wireAddress(address: String): String =
    if (Patterns.EMAIL_ADDRESS.matcher(address).matches()) address
    else address.mapNotNull { if (it.isDigit()) it.digitToInt().toString() else if (it in "+*#") "$it" else null }.joinToString("") + "/TYPE=PLMN"

private class PduWriter {
    private val out = ByteArrayOutputStream()
    fun bytes(): ByteArray = out.toByteArray()
    fun byte(value: Int) = out.write(value)
    fun raw(value: ByteArray) = out.write(value, 0, value.size)

    fun text(value: String) {
        val bytes = value.toByteArray()
        if (bytes.isNotEmpty() && bytes[0] < 0) byte(0x7F)
        raw(bytes)
        byte(0)
    }

    fun encoded(value: String) = sized { byte(UTF_8 or 0x80); text(value) }

    fun type(value: String) {
        val number = knownTypes.entries.firstOrNull { it.value == value }?.key
        if (number != null) byte(number or 0x80) else text(value)
    }

    fun long(value: Long) {
        val bytes = value.toBigInteger().toByteArray().dropWhile { it == 0.toByte() }.ifEmpty { listOf<Byte>(0) }.toByteArray()
        byte(bytes.size)
        raw(bytes)
    }

    fun uintvar(value: Int) {
        for (shift in 28 downTo 7 step 7) if (value ushr shift != 0) byte((value ushr shift) and 0x7F or 0x80)
        byte(value and 0x7F)
    }

    /** Writes the length of what follows, then what follows. */
    fun sized(block: PduWriter.() -> Unit) {
        val inner = PduWriter().apply(block).bytes()
        if (inner.size < 31) byte(inner.size) else { byte(31); uintvar(inner.size) }
        raw(inner)
    }
}
