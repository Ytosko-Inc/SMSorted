package dev.ytosko.smsorted

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.ytosko.smsorted.data.*

/** Stands in for the phone's shared storage, which Robolectric does not provide. */
class FakeStore : MessageStore {
    val messages = mutableListOf<Sms>()
    private val threads = mutableMapOf<String, Long>()
    private var next = 1L
    fun add(address: String, body: String, date: Long, incoming: Boolean = true, read: Boolean = false): Sms =
        Sms(next++, threads.getOrPut(address) { threads.size + 1L }, address, body, date, incoming, read).also { messages += it }
    /** Android stops answering after this many pages. */
    var pagesLeft = Int.MAX_VALUE
    override fun page(beforeDate: Long, beforeId: Long, limit: Int) = if (pagesLeft-- <= 0) emptyList() else messages
        .sortedWith(compareByDescending<Sms> { it.date }.thenByDescending { it.id })
        .filter { it.date < beforeDate || (it.date == beforeDate && it.id < beforeId) }.take(limit)
    override fun count() = messages.size
    override fun ids() = messages.map { it.id }.toSet()
    var allowed = true
    override fun readable() = allowed
    override fun bodies(ids: List<Long>) = messages.filter { it.id in ids }.associate { it.id to it.body }
    override fun idsIn(threadId: Long) = messages.filter { it.threadId == threadId }.map { it.id }
    override fun markMessageRead(id: Long) { messages.replaceAll { if (it.id == id) it.copy(read = true) else it } }
    /** How many of the next attempts to save fail. */
    var refusals = 0
    override fun insertIncoming(address: String, body: String, date: Long): Sms {
        if (refusals > 0) { refusals--; error("full") }
        return add(address, body, date)
    }
    override fun insertOutgoing(address: String, body: String, date: Long): Sms {
        val sms = add(address, body, date, incoming = false, read = true).copy(status = SendStatus.SENDING)
        messages[messages.indexOfFirst { it.id == sms.id }] = sms
        return sms
    }
    override fun setStatus(id: Long, status: SendStatus) { messages.replaceAll { if (it.id == id) it.copy(status = status) else it } }
    override fun markRead(threadId: Long) { messages.replaceAll { if (it.threadId == threadId) it.copy(read = true) else it } }
    override fun delete(ids: List<Long>) { messages.removeAll { it.id in ids } }
}

fun testDatabase(): AppDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
        .allowMainThreadQueries().build()

class FakePocket : dev.ytosko.smsorted.sms.Pocket {
    val texts = mutableListOf<dev.ytosko.smsorted.sms.Unsaved>()
    override fun put(text: dev.ytosko.smsorted.sms.Unsaved) { texts += text }
    override fun all() = texts.toList()
    override fun remove(key: String) { texts.removeAll { it.key == key } }
}
