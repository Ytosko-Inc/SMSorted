package dev.ytosko.smsorted.sms

import dev.ytosko.smsorted.data.MessageStore
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.data.isMms
import dev.ytosko.smsorted.sms.mms.OutgoingMms
import dev.ytosko.smsorted.sms.mms.Photo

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
    /** Returns the new message's id, or null when there was nothing to send. Photos and groups need an MMS. */
    suspend fun send(address: String, body: String, photo: Photo? = null, sim: Int? = null): Long? {
        val text = body.trim()
        if (text.isEmpty() && photo == null) return null
        if (mms != null && (photo != null || isGroup(address))) return mms.send(address, text, photo, sim)
        val sms = store.insertOutgoing(address, text, now())
        organizer.index(sms)
        if (sim != null) organizer.useSim(sms.threadId, sim, byUser = true)
        dispatch(sms.id, address, text)
        return sms.id
    }

    suspend fun retry(id: Long) {
        if (id.isMms) { mms?.dispatch(id); return }
        val row = organizer.message(id) ?: return
        dispatch(id, row.address, row.body)
    }

    private suspend fun dispatch(id: Long, address: String, body: String) {
        val parts = gateway.split(body)
        organizer.setStatus(id, SendStatus.SENDING, parts.size)
        try {
            gateway.send(id, address, parts, organizer.message(id)?.let { organizer.thread(it.threadId) }?.sim)
        } catch (_: Exception) {
            organizer.setStatus(id, SendStatus.FAILED)
        }
    }

    /** A long text counts as sent only when every part was, and as failed as soon as one part is. */
    suspend fun partSent(id: Long, ok: Boolean) {
        val row = organizer.message(id) ?: return
        if (row.status != SendStatus.SENDING) return
        val left = row.partsLeft - 1
        when {
            !ok -> organizer.setStatus(id, SendStatus.FAILED)
            left > 0 -> organizer.setStatus(id, SendStatus.SENDING, left)
            else -> organizer.setStatus(id, SendStatus.SENT)
        }
    }

    /** The answer to an MMS, with the network's own reply when there was one. */
    suspend fun answered(id: Long, ok: Boolean, reply: ByteArray?) = partSent(id, ok && mms?.accepted(id, reply) != false)

    suspend fun delivered(id: Long) {
        if (organizer.message(id)?.status == SendStatus.SENT) organizer.setStatus(id, SendStatus.DELIVERED)
    }
}
