package dev.ytosko.smsorted.mms

import dev.ytosko.smsorted.sms.mms.MmsPart

fun hex(text: String): ByteArray = text.filterNot(Char::isWhitespace).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

/** An M-Notification.ind as networks send it, with a sender, a size, a relative expiry and an address. */
fun notificationPdu(from: String = "+15550100001", transaction: String = "T18f3a2bc", url: String = "http://mmsc.example.test/mms?id=18f3a2bc"): ByteArray {
    val sender = "$from/TYPE=PLMN".toByteArray()
    return hex("8C 82 98") + transaction.toByteArray() + hex("00 8D 92 89") + (sender.size + 2).toByte() + hex("80") + sender +
        hex("00 8A 80 8E 03 01 E2 40 88 05 81 03 02 A3 00 83") + url.toByteArray() + 0
}

private val aosp = "com.google.android.mms.pdu."
private fun make(name: String, vararg args: Any): Any = Class.forName(aosp + name).constructors.first { c ->
    c.parameterCount == args.size && c.parameterTypes.zip(args).all { (type, arg) -> type.kotlin.javaObjectType.isInstance(arg) }
}.newInstance(*args)

fun Any.call(name: String, vararg args: Any): Any? = javaClass.methods.first { m ->
    m.name == name && m.parameterCount == args.size && m.parameterTypes.zip(args).all { (type, arg) -> type.kotlin.javaObjectType.isInstance(arg) }
}.invoke(this, *args)

fun words(text: String) = make("EncodedStringValue", text)

/** Android's own reader and writer, which are not in the public SDK. They keep ours honest. */
fun androidReads(bytes: ByteArray): Any? = make("PduParser", bytes, true).call("parse")

fun retrievedPdu(from: String?, to: List<String>, parts: List<MmsPart>, cc: List<String> = emptyList(), subject: String? = null): ByteArray {
    val pdu = make("RetrieveConf")
    if (from != null) pdu.call("setFrom", words(from))
    to.forEach { pdu.call("addTo", words(it)) }
    cc.forEach { pdu.call("addCc", words(it)) }
    if (subject != null) pdu.call("setSubject", words(subject))
    pdu.call("setDate", 1_700_000_000L)
    pdu.call("setTransactionId", "T18f3a2bc".toByteArray())
    pdu.call("setContentType", "application/vnd.wap.multipart.related".toByteArray())
    val body = make("PduBody")
    parts.forEach { part ->
        val p = make("PduPart")
        p.call("setContentType", part.type.toByteArray())
        p.call("setContentLocation", part.name.toByteArray())
        p.call("setContentId", part.contentId.toByteArray())
        p.call("setCharset", part.charset)
        p.call("setData", part.data)
        body.call("addPart", p)
    }
    pdu.call("setBody", body)
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    return make("PduComposer", context, pdu).call("make") as ByteArray
}
