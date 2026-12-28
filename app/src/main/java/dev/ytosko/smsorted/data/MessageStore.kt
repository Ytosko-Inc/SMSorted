package dev.ytosko.smsorted.data

enum class SendStatus { NONE, SENDING, SENT, DELIVERED, FAILED }

data class Sms(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val incoming: Boolean,
    val read: Boolean,
    val status: SendStatus = SendStatus.NONE,
)

/** The phone's own message storage, shared by every default SMS app. It is the source of truth. */
interface MessageStore {
    /** Newest first, strictly older than the given message. */
    fun page(beforeDate: Long, beforeId: Long, limit: Int): List<Sms>
    fun count(): Int
    fun ids(): Set<Long>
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
