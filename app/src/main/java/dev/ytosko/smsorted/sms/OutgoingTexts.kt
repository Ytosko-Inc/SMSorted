package dev.ytosko.smsorted.sms

import dev.ytosko.smsorted.data.MessageStore
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.data.isMms
import dev.ytosko.smsorted.sms.mms.OutgoingMms
import dev.ytosko.smsorted.sms.mms.Photo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface SmsGateway {
    fun split(body: String): List<String>
    /** [sim] is null when the phone should use its usual one. */
    fun send(id: Long, address: String, parts: List<String>, sim: Int?)
}

class OutgoingTexts(
    private val store: MessageStore,
    private val organizer: Organizer,
    private val gateway: SmsGateway,
    private val mms: OutgoingMms? = null,
    private val now: () -> Long,
) {
    /** The parts of a long text answer separately, sometimes at the same moment. Each has to be counted. */
    private val counting = Mutex()

    /** Returns the new message's id, or null when there was nothing to send. Photos and groups need an MMS. */
    suspend fun send(address: String, body: String, photo: Photo? = null, sim: Int? = null, simByUser: Boolean = false): Long? {
        val text = body.trim()
        if (text.isEmpty() && photo == null) return null
        if (mms != null && (photo != null || isGroup(address))) return mms.send(address, text, photo, sim, simByUser)
        val sms = store.insertOutgoing(address, text, now())
        organizer.index(sms)
        if (sim != null) organizer.useSim(sms.threadId, sim, simByUser)
        dispatch(sms.id, address, text, sim ?: organizer.thread(sms.threadId)?.sim)
        return sms.id
    }

    /** Only a failed message can be sent again, and only once per failure. */
    suspend fun retry(id: Long) {
        if (!organizer.claimRetry(id)) return
        if (id.isMms) { mms?.dispatch(id); return }
        val row = organizer.message(id) ?: return
        dispatch(id, row.address, row.body, organizer.thread(row.threadId)?.sim)
    }

    private suspend fun dispatch(id: Long, address: String, body: String, sim: Int?) {
        val parts = gateway.split(body)
        organizer.setStatus(id, SendStatus.SENDING, parts.size)
        organizer.setReports(id, parts.size)
        try {
            gateway.send(id, address, parts, sim)
        } catch (_: Exception) {
            organizer.setStatus(id, SendStatus.FAILED)
        }
    }

    /** A long text counts as sent only when every part was, and as failed as soon as one part is. */
    suspend fun partSent(id: Long, ok: Boolean) = counting.withLock {
        val row = organizer.message(id) ?: return@withLock
        // Given up on, but the network answered after all.
        val late = row.status == SendStatus.FAILED && row.partsLeft > 0
        if (row.status != SendStatus.SENDING && !late) return@withLock
        val left = row.partsLeft - 1
        when {
            !ok -> organizer.setStatus(id, SendStatus.FAILED)
            left > 0 -> organizer.setStatus(id, SendStatus.SENDING, left)
            else -> organizer.setStatus(id, SendStatus.SENT)
        }
    }

    /** The answer to an MMS, with the network's own reply when there was one. */
    suspend fun answered(id: Long, ok: Boolean, reply: ByteArray?) = partSent(id, ok && mms?.accepted(id, reply) != false)

    /** One report per part. A long text has arrived when all of it has. */
    suspend fun delivered(id: Long) = counting.withLock {
        val row = organizer.message(id) ?: return@withLock
        if (row.status != SendStatus.SENT && row.status != SendStatus.SENDING) return@withLock
        val left = row.reportsLeft - 1
        if (left > 0) organizer.setReports(id, left) else organizer.setStatus(id, SendStatus.DELIVERED)
    }
}
