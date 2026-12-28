package dev.ytosko.smsorted.sms.mms

import java.io.ByteArrayOutputStream
import java.util.Base64

/** Returns null for anything damaged, cut short or not an MMS. Never throws, whatever a stranger sends. */
fun readPdu(bytes: ByteArray): Pdu? = try {
    PduReader(bytes).read()
} catch (_: RuntimeException) {
    null
}

private class Damaged(why: String) : RuntimeException(why)

private const val MAX_NESTING = 4

private class PduReader(private val b: ByteArray, private var at: Int = 0, private val end: Int = b.size) {
    private val more get() = at < end
    private fun peek(): Int = if (more) b[at].toInt() and 0xFF else throw Damaged("ends too early")
    private fun byte(): Int = peek().also { at++ }

    private fun take(length: Int): ByteArray {
        if (length < 0 || length > end - at) throw Damaged("length does not fit")
        return b.copyOfRange(at, at + length).also { at += length }
    }

    /** A reader limited to the next [length] bytes, which this one then skips. */
    private fun inner(length: Int): PduReader {
        if (length < 0 || length > end - at) throw Damaged("length does not fit")
        return PduReader(b, at, at + length).also { at += length }
    }

    private fun uintvar(): Int {
        var value = 0L
        repeat(5) {
            val next = byte()
            value = (value shl 7) or (next and 0x7F).toLong()
            if (next and 0x80 == 0) return if (value <= Int.MAX_VALUE) value.toInt() else throw Damaged("number too large")
        }
        throw Damaged("number too long")
    }

    private fun valueLength(): Int = when (val first = byte()) {
        in 0..30 -> first
        31 -> uintvar()
        else -> throw Damaged("not a length")
    }

    private fun zeroEnded(): ByteArray {
        val start = at
        while (byte() != 0) { /* keep looking */ }
        return b.copyOfRange(start, at - 1)
    }

    /** Text may start with a quote mark, or with 127 when its first letter could be mistaken for a number. */
    private fun text(): String {
        if (peek() == 0x7F || peek() == 0x22) at++
        return String(zeroEnded(), Charsets.UTF_8)
    }

    private fun longInteger(): Long {
        val length = byte()
        if (length > 8) throw Damaged("number too long")
        return take(length).fold(0L) { sum, next -> (sum shl 8) or (next.toLong() and 0xFF) }
    }

    private fun integer(): Long = if (peek() >= 0x80) (byte() and 0x7F).toLong() else longInteger()

    private fun encodedText(): String {
        if (peek() >= 32 || peek() == 0) return text()
        val value = inner(valueLength())
        val charset = value.integer().toInt()
        if (value.more && value.peek() == 0x7F) value.at++
        // Two-byte alphabets contain zeros, so the end comes from the length, not from the first zero.
        val raw = value.take(value.end - value.at)
        val wide = charset == 1000 || charset in 1013..1015
        val length = if (wide) raw.size - raw.size % 2 else raw.indexOf(0).let { if (it < 0) raw.size else it }
        return decode(raw.copyOf(length), charset).trimEnd('\u0000')
    }

    private fun skipValue() {
        when (peek()) {
            in 0..31 -> inner(valueLength())
            in 32..127 -> zeroEnded()
            else -> at++
        }
    }

    private fun address(): String = encodedText().substringBefore('/').trim()

    fun read(): Pdu {
        var type = 0
        var from: String? = null
        val to = mutableListOf<String>()
        val cc = mutableListOf<String>()
        var url: String? = null
        var transaction = ""
        var subject: String? = null
        var messageId: String? = null
        var date: Long? = null
        var expiry: Long? = null
        var size = 0L
        var status = 0
        var response = 0
        var retrieve = OK
        var parts: List<MmsPart>? = null
        while (more && parts == null) {
            if (peek() < 0x80) { zeroEnded(); zeroEnded(); continue }
            when (byte()) {
                Field.MESSAGE_TYPE -> type = byte()
                Field.FROM -> inner(valueLength()).let { if (it.more && it.byte() == OK) from = it.address() }
                Field.TO -> to += address()
                Field.CC -> cc += address()
                Field.CONTENT_LOCATION -> url = text()
                Field.TRANSACTION_ID -> transaction = text()
                Field.SUBJECT -> subject = encodedText()
                Field.MESSAGE_ID -> messageId = text()
                Field.DATE -> date = longInteger()
                Field.EXPIRY -> expiry = inner(valueLength()).let { (if (it.byte() == OK) 0 else System.currentTimeMillis() / 1000) + it.longInteger() }
                Field.MESSAGE_SIZE -> size = longInteger()
                Field.STATUS -> status = byte()
                Field.RESPONSE_STATUS -> response = byte()
                Field.RETRIEVE_STATUS -> retrieve = byte()
                // The content type is always the last header. The message follows it.
                Field.CONTENT_TYPE -> parts = body(contentType(), 0)
                else -> skipValue()
            }
        }
        return when (type) {
            MessageType.NOTIFICATION ->
                Notification(from, url?.takeIf(String::isNotBlank) ?: throw Damaged("no address"), transaction, size, expiry, subject)
            MessageType.RETRIEVED -> {
                val ok = retrieve == OK
                if (ok && parts == null) throw Damaged("no content")
                Retrieved(from, to, cc, subject, date, messageId, ok, parts.orEmpty())
            }
            MessageType.SEND_CONFIRMATION -> SendConfirmation(response == OK, messageId)
            MessageType.DELIVERY_REPORT -> DeliveryReport(messageId.orEmpty(), status == STATUS_RETRIEVED)
            0 -> throw Damaged("no message type")
            else -> OtherPdu
        }
    }

    private class ContentType(val name: String, val charset: Int = 0, val label: String = "")

    private fun mediaType(): String = if (peek() >= 0x80) (byte() and 0x7F).let { knownTypes[it] ?: "application/octet-stream" } else text()

    private fun contentType(): ContentType {
        if (peek() >= 32) return ContentType(mediaType())
        val value = inner(valueLength())
        if (!value.more) return ContentType("application/octet-stream")
        // A type without a number of its own may be written as a long number here.
        val name = if (value.peek() < 32) knownTypes[value.longInteger().toInt()] ?: "application/octet-stream" else value.mediaType()
        var charset = 0
        var label = ""
        while (value.more) {
            when (value.byte()) {
                0x81 -> charset = value.charset()
                0x85, 0x86, 0x97, 0x98 -> label = value.text()
                in 0x80..0xFF -> value.skipValue()
                else -> {
                    value.at--
                    val word = String(value.zeroEnded(), Charsets.US_ASCII)
                    if (word.equals("charset", true)) charset = value.charset()
                    else if (word.equals("name", true) || word.equals("filename", true)) label = value.text()
                    else if (value.more) value.skipValue()
                }
            }
        }
        return ContentType(name, charset, label)
    }

    private fun charset(): Int = if (peek() in 32..127) charsetNumber(text()) else integer().toInt()

    private fun charsetNumber(name: String) = when (name.lowercase()) {
        "us-ascii" -> 3
        "iso-8859-1" -> 4
        "utf-16" -> 1015
        else -> UTF_8
    }

    private fun body(type: ContentType, depth: Int): List<MmsPart> {
        if ("multipart" !in type.name) return listOf(MmsPart(type.name, take(end - at), type.label, charset = type.charset))
        if (depth > MAX_NESTING) throw Damaged("nested too deep")
        val all = List(uintvar().also { if (it > (end - at) / 2) throw Damaged("too many parts") }) { part(depth) }
        // The same content in several forms: one is enough.
        return if (type.name.endsWith("alternative")) all.firstOrNull { it.isNotEmpty() }.orEmpty() else all.flatten()
    }

    private fun part(depth: Int): List<MmsPart> {
        val headerLength = uintvar()
        val dataLength = uintvar()
        val headers = inner(headerLength)
        val data = inner(dataLength)
        val type = headers.contentType()
        var location = ""
        var id = ""
        var fileName = ""
        var encoding = ""
        while (headers.more) {
            if (headers.peek() < 0x80) {
                val name = String(headers.zeroEnded(), Charsets.US_ASCII)
                val value = headers.text()
                if (name.equals("Content-Transfer-Encoding", true)) encoding = value
                continue
            }
            when (headers.byte()) {
                0x8E -> location = headers.text()
                0xC0 -> id = headers.text().trim('<', '>', '"')
                0xC8 -> encoding = headers.text()
                0xAE, 0xC5 -> fileName = headers.inner(headers.valueLength()).fileName()
                else -> headers.skipValue()
            }
        }
        if ("multipart" in type.name) return data.body(type, depth + 1)
        val raw = data.take(data.end - data.at)
        val bytes = when (encoding.lowercase()) {
            "base64" -> Base64.getMimeDecoder().decode(raw)
            "quoted-printable" -> quotedPrintable(raw)
            else -> raw
        }
        return listOf(MmsPart(type.name, bytes, listOf(type.label, fileName, location).firstOrNull(String::isNotBlank).orEmpty(), id, type.charset))
    }

    private fun fileName(): String {
        if (!more) return ""
        if (peek() >= 0x80) at++ else zeroEnded()
        while (more) {
            val key = byte()
            if (key == 0x86 || key == 0x98) return text()
            if (key < 0x80) { at--; zeroEnded() }
            if (more) skipValue()
        }
        return ""
    }
}

private fun quotedPrintable(raw: ByteArray): ByteArray {
    val out = ByteArrayOutputStream(raw.size)
    var i = 0
    while (i < raw.size) {
        val c = raw[i].toInt()
        if (c != '='.code) { out.write(c); i++; continue }
        val high = raw.getOrNull(i + 1)?.let { Character.digit(it.toInt(), 16) } ?: -1
        val low = raw.getOrNull(i + 2)?.let { Character.digit(it.toInt(), 16) } ?: -1
        when {
            high >= 0 && low >= 0 -> { out.write(high * 16 + low); i += 3 }
            // An equals sign at the end of a line only joins it to the next one.
            raw.getOrNull(i + 1) == '\r'.code.toByte() -> i += 3
            raw.getOrNull(i + 1) == '\n'.code.toByte() -> i += 2
            else -> { out.write(c); i++ }
        }
    }
    return out.toByteArray()
}
