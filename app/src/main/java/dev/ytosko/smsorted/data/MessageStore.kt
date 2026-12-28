package dev.ytosko.smsorted.data

import android.telephony.PhoneNumberUtils

enum class SendStatus { NONE, SENDING, SENT, DELIVERED, FAILED }

/** Android numbers SMS and MMS separately, so both have a message 1. Ours start here to keep them apart. */
const val MMS_IDS = 1L shl 40
val Long.isMms get() = this >= MMS_IDS

/** A group conversation's address is all its members' addresses in one line. */
const val GROUP_SEPARATOR = ", "
fun isGroup(address: String) = ',' in address
fun members(address: String): List<String> = address.split(',').map(String::trim).filter(String::isNotEmpty)

/** Phone numbers are the same with or without a country code or spaces. */
@Suppress("DEPRECATION")
fun samePerson(a: String, b: String): Boolean =
    if ((a + b).any(Char::isLetter)) a.equals(b, ignoreCase = true) else PhoneNumberUtils.compare(a, b)

/** A picture or file inside an MMS. The file itself stays in the phone's storage. */
data class Attachment(val id: Long, val type: String, val name: String) {
    val isImage get() = type.startsWith("image/")
}

/** A text message, or an MMS when its id says so. */
data class Sms(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val incoming: Boolean,
    val read: Boolean,
    val status: SendStatus = SendStatus.NONE,
    val attachments: List<Attachment> = emptyList(),
    /** Everyone in the conversation when it is a group, otherwise null. */
    val group: String? = null,
)

/** The phone's storage did not answer. That is never the same as having no messages. */
class StorageUnavailable : java.io.IOException("The phone's message storage did not answer")

/** The phone's own message storage, shared by every default SMS app. It is the source of truth. */
interface MessageStore {
    /** Newest first, strictly older than the given message. */
    fun page(beforeDate: Long, beforeId: Long, limit: Int): List<Sms>
    fun count(): Int
    fun ids(): Set<Long>
    /** False once the app may no longer read messages, when Android starts answering with empty lists. */
    fun readable(): Boolean = true
    /** What these messages say right now, leaving out those that are gone. */
    fun bodies(ids: List<Long>): Map<Long, String>
    fun idsIn(threadId: Long): List<Long>
    fun markMessageRead(id: Long)
    fun insertIncoming(address: String, body: String, date: Long): Sms
    fun insertOutgoing(address: String, body: String, date: Long): Sms
    fun setStatus(id: Long, status: SendStatus)
    fun markRead(threadId: Long)
    fun delete(ids: List<Long>)
}

data class Person(val name: String, val photo: String?)

fun interface Contacts {
    /** The saved contact for an address, or null. */
    fun find(address: String): Person?
}
