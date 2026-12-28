package dev.ytosko.smsorted.sms

import dev.ytosko.smsorted.data.MessageStore
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.SendStatus

interface SmsGateway {
    fun split(body: String): List<String>
    fun send(id: Long, address: String, parts: List<String>)
}

class OutgoingTexts(
    private val store: MessageStore,
    private val organizer: Organizer,
    private val gateway: SmsGateway,
    private val now: () -> Long,
) {
    /** Returns the new message's id, or null when there was nothing to send. */
    suspend fun send(address: String, body: String): Long? {
        val text = body.trim()
        if (text.isEmpty()) return null
        val sms = store.insertOutgoing(address, text, now())
        organizer.index(sms)
        dispatch(sms.id, address, text)
        return sms.id
    }

    suspend fun retry(id: Long) {
        val row = organizer.message(id) ?: return
        dispatch(id, row.address, row.body)
    }

    private suspend fun dispatch(id: Long, address: String, body: String) {
        val parts = gateway.split(body)
        organizer.setStatus(id, SendStatus.SENDING, parts.size)
        try {
            gateway.send(id, address, parts)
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

    suspend fun delivered(id: Long) {
        if (organizer.message(id)?.status == SendStatus.SENT) organizer.setStatus(id, SendStatus.DELIVERED)
    }
}
