package dev.ytosko.smsorted.sms.mms

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.Telephony
import android.provider.Telephony.Mms
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.Attachment
import dev.ytosko.smsorted.data.GROUP_SEPARATOR
import dev.ytosko.smsorted.data.MMS_IDS
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.Sms
import dev.ytosko.smsorted.data.StorageUnavailable
import dev.ytosko.smsorted.data.samePerson
import java.util.concurrent.ConcurrentHashMap

/** A message the network is still holding for us. */
class Pending(val id: Long, val url: String, val transactionId: String, val from: String, val date: Long, val subId: Int)

private const val FROM = 137
private const val TO = 151
private const val CC = 130
private const val INSERT_ADDRESS = "insert-address-token"
private const val HOUR = 60 * 60 * 1000L

/**
 * MMS in the phone's shared storage. Ids given out here are the phone's own id plus [MMS_IDS], because
 * Android counts SMS and MMS separately. Dates are kept there in seconds.
 */
class MmsStore(private val context: Context, private val ownNumbers: (subId: Int) -> List<String>, private val now: () -> Long = System::currentTimeMillis) {
    private val resolver = context.contentResolver
    private val columns = arrayOf(Mms._ID, Mms.THREAD_ID, Mms.DATE, Mms.MESSAGE_BOX, Mms.MESSAGE_TYPE, Mms.READ, Mms.SUBJECT, Mms.SUBJECT_CHARSET, Mms.STATUS)
    private val shown = "${Mms.DATE} IS NOT NULL AND ${Mms.MESSAGE_BOX} != ${Mms.MESSAGE_BOX_DRAFTS} AND ${Mms.MESSAGE_TYPE} IN (${MessageType.SEND_REQUEST}, ${MessageType.NOTIFICATION}, ${MessageType.RETRIEVED})"

    /** Being sent or fetched right now. After a restart nothing is, so those become retryable again. */
    private val busy: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    private fun uri(id: Long): Uri = ContentUris.withAppendedId(Mms.CONTENT_URI, id - MMS_IDS)
    private fun <T> query(uri: Uri, columns: Array<String>, where: String? = null, args: Array<String>? = null, order: String? = null, read: (Cursor) -> T): List<T> =
        resolver.query(uri, columns, where, args, order)?.use { c -> buildList(c.count) { while (c.moveToNext()) add(read(c)) } } ?: throw StorageUnavailable()

    fun count(): Int = resolver.query(Mms.CONTENT_URI, arrayOf(Mms._ID), shown, null, null)?.use { it.count } ?: throw StorageUnavailable()
    fun ids(): Set<Long> = query(Mms.CONTENT_URI, arrayOf(Mms._ID), shown) { it.getLong(0) + MMS_IDS }.toSet()
    fun idsIn(threadId: Long): List<Long> = query(Mms.CONTENT_URI, arrayOf(Mms._ID), "${Mms.THREAD_ID} = ?", arrayOf("$threadId")) { it.getLong(0) + MMS_IDS }

    fun page(beforeDate: Long, beforeId: Long, limit: Int, groups: Map<Long, String>): List<Sms> {
        val seconds = beforeDate / 1000
        val where = "$shown AND (${Mms.DATE} < ? OR (${Mms.DATE} = ? AND ${Mms._ID} < ?))"
        // Within a second that is only partly over, everything stored as that second is older.
        val args = if (beforeDate % 1000 == 0L) arrayOf("$seconds", "$seconds", "${beforeId - MMS_IDS}") else arrayOf("${seconds + 1}", "0", "0")
        return read(where, args, "${Mms.DATE} DESC, ${Mms._ID} DESC LIMIT $limit", groups)
    }

    private fun one(id: Long, groups: Map<Long, String> = groups()): Sms? = read("$shown AND ${Mms._ID} = ?", arrayOf("${id - MMS_IDS}"), null, groups).firstOrNull()

    private class Row(val id: Long, val threadId: Long, val date: Long, val box: Int, val type: Int, val read: Boolean, val subject: String, val status: Int)

    private fun read(where: String, args: Array<String>, order: String?, groups: Map<Long, String>): List<Sms> {
        val rows = query(Mms.CONTENT_URI, columns, where, args, order) {
            Row(it.getLong(0), it.getLong(1), it.getLong(2) * 1000, it.getInt(3), it.getInt(4), it.getInt(5) == 1, subject(it.getString(6), it.getInt(7)), it.getInt(8))
        }
        val parts = rows.map { it.id }.chunked(200).flatMap(::parts).groupBy { it.message }
        return rows.map { row ->
            val incoming = row.type != MessageType.SEND_REQUEST
            val group = groups[row.threadId]
            val id = row.id + MMS_IDS
            val mine = parts[row.id].orEmpty()
            Sms(
                id = id, threadId = row.threadId,
                address = if (incoming) addresses(id, FROM).firstOrNull() ?: unknown else group ?: addresses(id, TO).firstOrNull() ?: unknown,
                body = (listOf(row.subject) + mine.filter { it.type == "text/plain" }.map { it.text }).filter(String::isNotBlank).joinToString("\n"),
                date = row.date, incoming = incoming, read = row.read || !incoming,
                status = when {
                    row.type == MessageType.RETRIEVED -> SendStatus.NONE
                    id in busy -> SendStatus.SENDING
                    row.type == MessageType.NOTIFICATION -> SendStatus.FAILED
                    row.box == Mms.MESSAGE_BOX_SENT -> if (row.status == STATUS_RETRIEVED) SendStatus.DELIVERED else SendStatus.SENT
                    row.box == Mms.MESSAGE_BOX_OUTBOX && now() - row.date < HOUR -> SendStatus.SENDING
                    else -> SendStatus.FAILED
                },
                attachments = mine.filter { it.type != "text/plain" && it.type != SMIL }.map { Attachment(it.id, it.type, it.name) },
                group = group,
            )
        }
    }

    private val unknown get() = context.getString(R.string.unknown_sender)

    /** Android stores subjects as text that was read one byte per letter. */
    private fun subject(stored: String?, charset: Int): String =
        if (stored.isNullOrEmpty()) "" else if (stored.all { it.code < 256 }) decode(stored.toByteArray(Charsets.ISO_8859_1), charset) else stored

    private class StoredPart(val id: Long, val message: Long, val type: String, val name: String, val text: String, val contentId: String)

    private fun parts(messages: List<Long>): List<StoredPart> = query(
        partsUri, arrayOf(Mms.Part._ID, Mms.Part.MSG_ID, Mms.Part.CONTENT_TYPE, Mms.Part.NAME, Mms.Part.FILENAME, Mms.Part.CONTENT_LOCATION, Mms.Part.TEXT, Mms.Part.CONTENT_ID, Mms.Part._DATA),
        "${Mms.Part.MSG_ID} IN (${messages.joinToString()})", null, "${Mms.Part.SEQ}, ${Mms.Part._ID}",
    ) {
        val type = it.getString(2).orEmpty().lowercase()
        val id = it.getLong(0)
        // Some apps keep the text in a file instead.
        val text = if (type != "text/plain" && type != SMIL) "" else it.getString(6) ?: if (it.isNull(8)) "" else bytes(id)?.decodeToString().orEmpty()
        StoredPart(id, it.getLong(1), type, it.getString(3) ?: it.getString(4) ?: it.getString(5).orEmpty(), text, it.getString(7).orEmpty().trim('<', '>'))
    }

    private fun bytes(part: Long): ByteArray? = runCatching { resolver.openInputStream(partUri(part))?.use { it.readBytes() } }.getOrNull()

    private fun addresses(id: Long, type: Int): List<String> =
        query(addressUri(id), arrayOf(Mms.Addr.ADDRESS), "${Mms.Addr.TYPE} = $type") { it.getString(0).orEmpty() }.filter { it.isNotBlank() && it != INSERT_ADDRESS }

    private fun addressUri(id: Long) = uri(id).buildUpon().appendPath("addr").build()

    /** Conversations with more than one other person, as one line of addresses. */
    fun groups(): Map<Long, String> {
        val threads = query(threadsUri, arrayOf("_id", "recipient_ids")) { it.getLong(0) to it.getString(1).orEmpty().split(' ').filter(String::isNotBlank) }.filter { it.second.size > 1 }
        if (threads.isEmpty()) return emptyMap()
        val people = query(peopleUri, arrayOf("_id", "address")) { it.getString(0) to it.getString(1).orEmpty() }.toMap()
        val own = own()
        return threads.mapNotNull { (id, members) ->
            val others = members.mapNotNull { people[it] }.filter { person -> person.isNotBlank() && own.none { samePerson(it, person) } }
            if (others.size > 1) id to others.joinToString(GROUP_SEPARATOR) else null
        }.toMap()
    }

    /** The SIM often does not know its number. A photo sent to one person tells us, because that person is us. */
    private fun own(subId: Int = -1): List<String> =
        runCatching { ownNumbers(subId) }.getOrDefault(emptyList()) + (learned ?: learn().also { if (it.isNotEmpty()) learned = it })
    private var learned: List<String>? = null

    private fun learn(): List<String> =
        query(Mms.Inbox.CONTENT_URI, arrayOf(Mms._ID), "${Mms.MESSAGE_TYPE} = ${MessageType.RETRIEVED}", null, "${Mms.DATE} DESC LIMIT 40") { it.getLong(0) + MMS_IDS }.firstNotNullOfOrNull { id ->
            (addresses(id, TO) + addresses(id, CC)).singleOrNull()?.let(::listOf)
        }.orEmpty()

    private fun thread(people: Collection<String>): Long = Telephony.Threads.getOrCreateThreadId(context, people.toSet())

    /** Null when the message was offered before and has already been fetched. */
    fun savePending(n: Notification, subId: Int): Pending? {
        val known = query(Mms.CONTENT_URI, arrayOf(Mms._ID, Mms.MESSAGE_TYPE), "${Mms.TRANSACTION_ID} = ? AND ${Mms.CONTENT_LOCATION} = ?", arrayOf(n.transactionId, n.url)) { it.getLong(0) + MMS_IDS to it.getInt(1) }
        if (known.any { it.second == MessageType.RETRIEVED }) return null
        known.firstOrNull { it.second == MessageType.NOTIFICATION }?.let { return pending(it.first) }
        val from = n.from?.takeIf(String::isNotBlank) ?: unknown
        val id = insert(Mms.Inbox.CONTENT_URI, listOf(from), emptyList(), emptyList(), from) {
            put(Mms.THREAD_ID, thread(listOf(from)))
            put(Mms.MESSAGE_TYPE, MessageType.NOTIFICATION)
            put(Mms.CONTENT_LOCATION, n.url)
            put(Mms.TRANSACTION_ID, n.transactionId)
            put(Mms.MESSAGE_SIZE, n.size)
            put(Mms.EXPIRY, n.expiry)
            subject(n.subject)
            received(now(), subId)
        }
        return pending(id)
    }

    fun pending(id: Long): Pending? = query(
        Mms.CONTENT_URI, arrayOf(Mms.CONTENT_LOCATION, Mms.TRANSACTION_ID, Mms.DATE, Mms.SUBSCRIPTION_ID),
        "${Mms._ID} = ? AND ${Mms.MESSAGE_TYPE} = ${MessageType.NOTIFICATION}", arrayOf("${id - MMS_IDS}"),
    ) { Pending(id, it.getString(0).orEmpty(), it.getString(1).orEmpty(), addresses(id, FROM).firstOrNull() ?: unknown, it.getLong(2) * 1000, if (it.isNull(3)) -1 else it.getInt(3)) }.firstOrNull()

    fun message(id: Long): Sms? = one(id)

    /** Saves the fetched message next to the pending one. The caller removes the pending one afterwards. */
    fun saveReceived(message: Retrieved, pending: Pending): Sms {
        val from = message.from?.takeIf(String::isNotBlank) ?: pending.from
        val everyone = message.to + message.cc
        val own = if (everyone.size > 1) own(pending.subId) else everyone
        val others = everyone.filter { person -> person.isNotBlank() && own.none { samePerson(it, person) } && !samePerson(from, person) }
        val id = insert(Mms.Inbox.CONTENT_URI, message.to, message.cc, message.parts, from) {
            put(Mms.THREAD_ID, thread(listOf(from) + others))
            put(Mms.MESSAGE_TYPE, MessageType.RETRIEVED)
            put(Mms.CONTENT_TYPE, RELATED)
            put(Mms.CONTENT_LOCATION, pending.url)
            put(Mms.TRANSACTION_ID, pending.transactionId)
            put(Mms.MESSAGE_ID, message.messageId)
            put(Mms.DATE_SENT, message.date ?: 0)
            subject(message.subject)
            received(pending.date, pending.subId)
        }
        return checkNotNull(one(id)) { "Android did not save the message" }
    }

    fun saveOutgoing(to: List<String>, parts: List<MmsPart>, deliveryReport: Boolean): Sms {
        val id = insert(Mms.Outbox.CONTENT_URI, to, emptyList(), parts, INSERT_ADDRESS) {
            put(Mms.THREAD_ID, thread(to))
            put(Mms.MESSAGE_TYPE, MessageType.SEND_REQUEST)
            put(Mms.CONTENT_TYPE, RELATED)
            put(Mms.TRANSACTION_ID, "T${java.lang.Long.toHexString(now())}")
            put(Mms.DELIVERY_REPORT, if (deliveryReport) 128 else 129)
            put(Mms.DATE, now() / 1000)
            put(Mms.READ, 1)
            put(Mms.SEEN, 1)
        }
        return checkNotNull(one(id)) { "Android did not save the message" }
    }

    private fun ContentValues.subject(text: String?) {
        if (text.isNullOrBlank()) return
        put(Mms.SUBJECT, String(text.toByteArray(), Charsets.ISO_8859_1))
        put(Mms.SUBJECT_CHARSET, UTF_8)
    }

    private fun ContentValues.received(date: Long, subId: Int) {
        put(Mms.DATE, date / 1000)
        put(Mms.READ, 0)
        put(Mms.SEEN, 0)
        if (subId >= 0) put(Mms.SUBSCRIPTION_ID, subId)
    }

    /** All or nothing: a message that could not be saved completely is taken out again. */
    private fun insert(box: Uri, to: List<String>, cc: List<String>, parts: List<MmsPart>, from: String, fill: ContentValues.() -> Unit): Long {
        val values = ContentValues().apply {
            put(Mms.MMS_VERSION, MMS_1_2)
            put(Mms.MESSAGE_CLASS, "personal")
            put(Mms.PRIORITY, 129)
            if (parts.isNotEmpty()) put(Mms.TEXT_ONLY, if (parts.all { it.isText || it.isLayout }) 1 else 0)
            fill()
        }
        val id = ContentUris.parseId(checkNotNull(resolver.insert(box, values)) { "Android did not save the message" }) + MMS_IDS
        try {
            val all = listOf(from to FROM) + (if (values.getAsInteger(Mms.MESSAGE_TYPE) == MessageType.NOTIFICATION) emptyList() else to.map { it to TO }) + cc.map { it to CC }
            all.forEach { (address, type) ->
                resolver.insert(addressUri(id), ContentValues().apply { put(Mms.Addr.ADDRESS, address); put(Mms.Addr.TYPE, type); put(Mms.Addr.CHARSET, UTF_8) })
            }
            parts.forEachIndexed { i, part -> insert(id, i, part) }
        } catch (e: Exception) {
            resolver.delete(uri(id), null, null)
            throw e
        }
        return id
    }

    private fun insert(message: Long, order: Int, part: MmsPart) {
        val asText = part.isText || part.isLayout
        val values = ContentValues().apply {
            put(Mms.Part.MSG_ID, message - MMS_IDS)
            put(Mms.Part.SEQ, if (part.isLayout) -1 else order)
            put(Mms.Part.CONTENT_TYPE, if (asText) part.type.lowercase() else part.type)
            put(Mms.Part.NAME, part.name)
            put(Mms.Part.CONTENT_LOCATION, part.name)
            put(Mms.Part.CONTENT_ID, "<${part.contentId}>")
            if (asText) { put(Mms.Part.CHARSET, UTF_8); put(Mms.Part.TEXT, part.text) }
        }
        val saved = checkNotNull(resolver.insert(uri(message).buildUpon().appendPath("part").build(), values)) { "Android did not save the attachment" }
        if (!asText) checkNotNull(resolver.openOutputStream(saved)) { "Android did not save the attachment" }.use { it.write(part.data) }
    }

    /** Everything needed to send a stored message, also when trying again later. */
    fun request(id: Long): SendRequest? {
        val to = addresses(id, TO)
        val parts = parts(listOf(id - MMS_IDS)).map {
            val plain = it.type == "text/plain"
            MmsPart(it.type, if (plain || it.type == SMIL) it.text.toByteArray() else bytes(it.id) ?: return null, it.name, it.contentId, if (plain) UTF_8 else 0)
        }
        if (to.isEmpty() || parts.isEmpty()) return null
        return query(uri(id), arrayOf(Mms.TRANSACTION_ID, Mms.DATE, Mms.DELIVERY_REPORT)) { SendRequest(it.getString(0).orEmpty(), to, parts, it.getLong(1), it.getInt(2) == 128) }.firstOrNull()
    }

    fun sentAs(id: Long, messageId: String) { resolver.update(uri(id), ContentValues().apply { put(Mms.MESSAGE_ID, messageId) }, null, null) }
    fun sentWith(messageId: String): Long? = query(
        Mms.CONTENT_URI, arrayOf(Mms._ID), "${Mms.MESSAGE_ID} = ? AND ${Mms.MESSAGE_TYPE} = ${MessageType.SEND_REQUEST}", arrayOf(messageId),
    ) { it.getLong(0) + MMS_IDS }.firstOrNull()

    fun setStatus(id: Long, status: SendStatus) {
        if (status == SendStatus.SENDING) busy += id else busy -= id
        if (pending(id) != null) return
        val values = ContentValues()
        when (status) {
            SendStatus.NONE -> return
            SendStatus.SENDING -> values.put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_OUTBOX)
            SendStatus.FAILED -> values.put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_FAILED)
            SendStatus.SENT -> values.put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_SENT)
            SendStatus.DELIVERED -> { values.put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_SENT); values.put(Mms.STATUS, STATUS_RETRIEVED) }
        }
        resolver.update(uri(id), values, null, null)
    }

    fun markRead(threadId: Long) {
        val values = ContentValues().apply { put(Mms.READ, 1); put(Mms.SEEN, 1) }
        resolver.update(Mms.CONTENT_URI, values, "${Mms.THREAD_ID} = ? AND ${Mms.READ} = 0", arrayOf("$threadId"))
    }

    fun delete(ids: List<Long>) = ids.chunked(200).forEach { part ->
        resolver.delete(Mms.CONTENT_URI, "${Mms._ID} IN (${part.joinToString { "${it - MMS_IDS}" }})", null)
    }

    companion object {
        private val partsUri: Uri = Uri.parse("content://mms/part")
        private val threadsUri: Uri = Uri.parse("content://mms-sms/conversations?simple=true")
        private val peopleUri: Uri = Uri.parse("content://mms-sms/canonical-addresses")
        fun partUri(part: Long): Uri = ContentUris.withAppendedId(partsUri, part)
    }
}
