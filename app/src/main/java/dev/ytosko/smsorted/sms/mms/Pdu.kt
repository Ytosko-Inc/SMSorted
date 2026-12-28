package dev.ytosko.smsorted.sms.mms

/** Numbers from the MMS encapsulation standard (OMA-TS-MMS-ENC), shared by the reader and the writer. */
internal object Field {
    const val CC = 0x82
    const val CONTENT_LOCATION = 0x83
    const val CONTENT_TYPE = 0x84
    const val DATE = 0x85
    const val DELIVERY_REPORT = 0x86
    const val EXPIRY = 0x88
    const val FROM = 0x89
    const val MESSAGE_CLASS = 0x8A
    const val MESSAGE_ID = 0x8B
    const val MESSAGE_TYPE = 0x8C
    const val VERSION = 0x8D
    const val MESSAGE_SIZE = 0x8E
    const val PRIORITY = 0x8F
    const val READ_REPORT = 0x90
    const val RESPONSE_STATUS = 0x92
    const val STATUS = 0x95
    const val SUBJECT = 0x96
    const val TO = 0x97
    const val TRANSACTION_ID = 0x98
    const val RETRIEVE_STATUS = 0x99
}

internal object MessageType {
    const val SEND_REQUEST = 128
    const val SEND_CONFIRMATION = 129
    const val NOTIFICATION = 130
    const val NOTIFY_RESPONSE = 131
    const val RETRIEVED = 132
    const val DELIVERY_REPORT = 134
}

/** "Yes", "OK" and "present" are all this one value. */
internal const val OK = 0x80
internal const val STATUS_RETRIEVED = 0x81
internal const val MMS_1_2 = 0x12
internal const val UTF_8 = 106

const val SMIL = "application/smil"
const val RELATED = "application/vnd.wap.multipart.related"

/** Content types that have a number instead of a name. Ones that never occur in messages are left out. */
internal val knownTypes = mapOf(
    0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vCalendar", 0x07 to "text/x-vCard",
    0x0B to "multipart/*", 0x0C to "multipart/mixed", 0x0F to "multipart/alternative",
    0x1C to "image/*", 0x1D to "image/gif", 0x1E to "image/jpeg", 0x1F to "image/tiff", 0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp",
    0x22 to "application/vnd.wap.multipart.*", 0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative",
    0x27 to "application/xml", 0x28 to "text/xml", 0x33 to RELATED, 0x4F to "audio/*", 0x50 to "video/*",
)

class MmsPart(val type: String, val data: ByteArray, val name: String = "", val contentId: String = "", val charset: Int = 0) {
    val isText get() = type.equals("text/plain", ignoreCase = true)
    val isLayout get() = type.equals(SMIL, ignoreCase = true)
    val text: String get() = decode(data, charset)
}

sealed interface Pdu

/** "A message is waiting for you at this address." */
data class Notification(val from: String?, val url: String, val transactionId: String, val size: Long, val expiry: Long?, val subject: String?) : Pdu

/** The message itself. */
class Retrieved(
    val from: String?, val to: List<String>, val cc: List<String>, val subject: String?, val date: Long?,
    val messageId: String?, val ok: Boolean, val parts: List<MmsPart>,
) : Pdu

data class SendConfirmation(val ok: Boolean, val messageId: String?) : Pdu
data class DeliveryReport(val messageId: String, val delivered: Boolean) : Pdu

/** Something valid that needs no action, such as a read report. */
data object OtherPdu : Pdu

/** Character sets are sent as numbers from the IANA list. */
internal fun decode(bytes: ByteArray, charset: Int): String {
    val name = when (charset) {
        3 -> "US-ASCII"
        in 4..12 -> "ISO-8859-${charset - 3}"
        17 -> "Shift_JIS"
        18 -> "EUC-JP"
        38 -> "EUC-KR"
        113 -> "GBK"
        1000, 1015 -> "UTF-16"
        1013 -> "UTF-16BE"
        1014 -> "UTF-16LE"
        2025 -> "GB2312"
        2026 -> "Big5"
        in 2250..2258 -> "windows-${charset - 1000}"
        else -> "UTF-8"
    }
    return String(bytes, runCatching { charset(name) }.getOrDefault(Charsets.UTF_8))
}
