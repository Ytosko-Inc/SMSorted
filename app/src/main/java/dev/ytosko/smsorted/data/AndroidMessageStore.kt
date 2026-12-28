package dev.ytosko.smsorted.data

import android.Manifest
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.provider.Telephony
import android.provider.Telephony.Sms as Table
import dev.ytosko.smsorted.sms.mms.MmsStore
import java.util.concurrent.ConcurrentHashMap

class AndroidMessageStore(private val context: Context, private val mms: MmsStore) : MessageStore {
    private val resolver = context.contentResolver
    private val columns = arrayOf(Table._ID, Table.THREAD_ID, Table.ADDRESS, Table.BODY, Table.DATE, Table.TYPE, Table.READ, Table.STATUS)
    private val notDraft = "${Table.TYPE} != ${Table.MESSAGE_TYPE_DRAFT} AND ${Table.DATE} IS NOT NULL"

    @Volatile private var groups = emptyMap<Long, String>()

    override fun page(beforeDate: Long, beforeId: Long, limit: Int): List<Sms> {
        if (beforeId == Long.MAX_VALUE) groups = mms.groups()
        return (texts(beforeDate, beforeId, limit) + mms.page(beforeDate, beforeId, limit, groups))
            .sortedWith(compareByDescending<Sms> { it.date }.thenByDescending { it.id }).take(limit)
    }

    private fun texts(beforeDate: Long, beforeId: Long, limit: Int): List<Sms> {
        val where = "$notDraft AND (${Table.DATE} < ? OR (${Table.DATE} = ? AND ${Table._ID} < ?))"
        val args = arrayOf("$beforeDate", "$beforeDate", "$beforeId")
        return resolver.query(Table.CONTENT_URI, columns, where, args, "${Table.DATE} DESC, ${Table._ID} DESC LIMIT $limit")?.use { c ->
            buildList(c.count) {
                while (c.moveToNext()) {
                    val type = c.getInt(5)
                    add(
                        Sms(
                            id = c.getLong(0), threadId = c.getLong(1), address = c.getString(2).orEmpty(), body = c.getString(3).orEmpty(),
                            date = c.getLong(4), incoming = type == Table.MESSAGE_TYPE_INBOX, read = c.getInt(6) == 1,
                            status = when (type) {
                                Table.MESSAGE_TYPE_INBOX -> SendStatus.NONE
                                Table.MESSAGE_TYPE_FAILED -> SendStatus.FAILED
                                Table.MESSAGE_TYPE_OUTBOX, Table.MESSAGE_TYPE_QUEUED -> SendStatus.SENDING
                                else -> if (c.getInt(7) == Table.STATUS_COMPLETE) SendStatus.DELIVERED else SendStatus.SENT
                            },
                            group = groups[c.getLong(1)],
                        ),
                    )
                }
            }
        } ?: throw StorageUnavailable()
    }

    override fun count(): Int = resolver.query(Table.CONTENT_URI, arrayOf(Table._ID), notDraft, null, null)?.use { it.count }?.plus(mms.count()) ?: throw StorageUnavailable()

    override fun ids(): Set<Long> = resolver.query(Table.CONTENT_URI, arrayOf(Table._ID), notDraft, null, null)?.use { c ->
        buildSet(c.count) { while (c.moveToNext()) add(c.getLong(0)) }
    }?.plus(mms.ids()) ?: throw StorageUnavailable()

    override fun readable() = context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED &&
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)

    override fun bodies(ids: List<Long>): Map<Long, String> = ids.filterNot { it.isMms }.chunked(200).flatMap { part ->
        resolver.query(Table.CONTENT_URI, arrayOf(Table._ID, Table.BODY), "${Table._ID} IN (${part.joinToString()})", null, null)?.use { c ->
            buildList<Pair<Long, String>> { while (c.moveToNext()) add(c.getLong(0) to c.getString(1).orEmpty()) }
        } ?: throw StorageUnavailable()
    }.toMap()

    override fun idsIn(threadId: Long): List<Long> =
        (resolver.query(Table.CONTENT_URI, arrayOf(Table._ID), "${Table.THREAD_ID} = ?", arrayOf("$threadId"), null)?.use { c ->
            buildList<Long> { while (c.moveToNext()) add(c.getLong(0)) }
        } ?: throw StorageUnavailable()) + mms.idsIn(threadId)

    override fun markMessageRead(id: Long) {
        if (id.isMms) return
        resolver.update(ContentUris.withAppendedId(Table.CONTENT_URI, id), ContentValues().apply { put(Table.READ, 1); put(Table.SEEN, 1) }, null, null)
    }

    override fun insertIncoming(address: String, body: String, date: Long) = insert(address, body, date, incoming = true)
    override fun insertOutgoing(address: String, body: String, date: Long) = insert(address, body, date, incoming = false)

    private fun insert(address: String, body: String, date: Long, incoming: Boolean): Sms {
        val threadId = Telephony.Threads.getOrCreateThreadId(context, address)
        val values = ContentValues().apply {
            put(Table.THREAD_ID, threadId)
            put(Table.ADDRESS, address)
            put(Table.BODY, body)
            put(Table.DATE, date)
            put(Table.TYPE, if (incoming) Table.MESSAGE_TYPE_INBOX else Table.MESSAGE_TYPE_OUTBOX)
            put(Table.READ, if (incoming) 0 else 1)
            put(Table.SEEN, if (incoming) 0 else 1)
        }
        val uri = checkNotNull(resolver.insert(Table.CONTENT_URI, values)) { "Android did not save the message" }
        return Sms(ContentUris.parseId(uri), threadId, address, body, date, incoming, !incoming, if (incoming) SendStatus.NONE else SendStatus.SENDING)
    }

    override fun setStatus(id: Long, status: SendStatus) {
        if (id.isMms) return mms.setStatus(id, status)
        val values = ContentValues()
        when (status) {
            SendStatus.NONE -> return
            SendStatus.SENDING -> values.put(Table.TYPE, Table.MESSAGE_TYPE_OUTBOX)
            SendStatus.FAILED -> values.put(Table.TYPE, Table.MESSAGE_TYPE_FAILED)
            SendStatus.SENT -> values.put(Table.TYPE, Table.MESSAGE_TYPE_SENT)
            SendStatus.DELIVERED -> {
                values.put(Table.TYPE, Table.MESSAGE_TYPE_SENT)
                values.put(Table.STATUS, Table.STATUS_COMPLETE)
            }
        }
        resolver.update(ContentUris.withAppendedId(Table.CONTENT_URI, id), values, null, null)
    }

    override fun markRead(threadId: Long) {
        val values = ContentValues().apply { put(Table.READ, 1); put(Table.SEEN, 1) }
        resolver.update(Table.CONTENT_URI, values, "${Table.THREAD_ID} = ? AND ${Table.READ} = 0", arrayOf("$threadId"))
        mms.markRead(threadId)
    }

    override fun delete(ids: List<Long>) {
        val (photos, texts) = ids.partition { it.isMms }
        texts.chunked(200).forEach { part -> resolver.delete(Table.CONTENT_URI, "${Table._ID} IN (${part.joinToString()})", null) }
        mms.delete(photos)
    }
}

class AndroidContacts(private val context: Context) : Contacts {
    private val none = Person("", null)
    private val cache = ConcurrentHashMap<String, Person>()

    fun clear() = cache.clear()

    override fun find(address: String): Person? {
        if (address.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return cache.getOrPut(address) { lookUp(address) ?: none }.takeIf { it !== none }
    }

    private fun lookUp(address: String): Person? {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        return context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0)?.let { name -> Person(name, it.getString(1)) } else null }
    }
}
