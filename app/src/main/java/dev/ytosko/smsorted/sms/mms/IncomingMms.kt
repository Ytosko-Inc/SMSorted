package dev.ytosko.smsorted.sms.mms

import android.content.Context
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.Contacts
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.Sms
import dev.ytosko.smsorted.notify.Alert
import dev.ytosko.smsorted.notify.Channel
import dev.ytosko.smsorted.notify.Notifier
import dev.ytosko.smsorted.sms.alertFor
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * An MMS arrives in two steps: a note that it is waiting, then the message itself. The note is saved first and
 * stays visible until the message is safely stored, so a failed download can always be tried again.
 */
class IncomingMms(
    private val context: Context,
    private val store: MmsStore,
    private val organizer: Organizer,
    private val contacts: Contacts,
    private val notifier: Notifier,
    private val gateway: MmsGateway,
    private val delivered: suspend (Long) -> Unit,
) {
    private val lock = Mutex()

    /** Downloads the user started by tapping. They can see the result, so a failure needs no notification. */
    private val tapped: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    suspend fun pushed(bytes: ByteArray?, subId: Int) {
        when (val pdu = bytes?.let(::readPdu)) {
            is Notification -> lock.withLock { offered(pdu, subId) }
            is DeliveryReport -> if (pdu.delivered) store.sentWith(pdu.messageId)?.let { delivered(it) }
            null -> announceUnreadable()
            else -> Unit
        }
    }

    private suspend fun offered(note: Notification, subId: Int) {
        val pending = try {
            store.savePending(note, subId)
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            // Not acknowledged, so the network will offer it again.
            return announceUnreadable()
        }
        if (pending == null) {
            attempt { gateway.acknowledge(Pending(0, note.url, note.transactionId, "", 0, subId)) }
            return
        }
        val saved = store.message(pending.id)
        if (saved?.status == SendStatus.SENDING) return
        attempt { saved?.let { organizer.index(it, wake = false) } }
        fetch(pending)
    }

    suspend fun retry(id: Long) = lock.withLock {
        val pending = store.pending(id) ?: return@withLock
        if (store.message(id)?.status == SendStatus.SENDING) return@withLock
        tapped += id
        fetch(pending)
    }

    private suspend fun fetch(pending: Pending) {
        setStatus(pending.id, SendStatus.SENDING)
        try {
            gateway.download(pending)
        } catch (_: Exception) {
            failed(pending.id)
        }
    }

    /** [bytes] is null when the network could not deliver. */
    suspend fun downloaded(id: Long, bytes: ByteArray?) = lock.withLock {
        // Gone when the user deleted it in the meantime.
        val pending = store.pending(id) ?: return@withLock
        val message = bytes?.let(::readPdu) as? Retrieved
        if (message == null || !message.ok) return@withLock failed(id)
        val sms = try {
            store.saveReceived(message, pending)
        } catch (_: Exception) {
            coroutineContext.ensureActive()
            return@withLock failed(id)
        }
        tapped -= id
        val row = attempt { organizer.index(sms, replaces = id) }
        attempt { store.delete(listOf(id)) }
        attempt { gateway.acknowledge(pending) }
        if (pending.subId >= 0) attempt { organizer.useSim(sms.threadId, pending.subId, byUser = false) }
        val thread = attempt { organizer.thread(sms.threadId) }
        if (thread?.blocked == true) return@withLock
        val words = describe(context, sms.body, sms.attachments)
        val text = if (sms.group == null) words else context.getString(R.string.group_preview, contacts.find(sms.address)?.name ?: sms.address, words)
        notifier.show(alertFor(sms.group ?: sms.address, text, sms, row, thread))
    }

    private suspend fun failed(id: Long) {
        setStatus(id, SendStatus.FAILED)
        if (tapped.remove(id)) return
        val sms = store.message(id) ?: return
        val row = attempt { organizer.index(sms) }
        val thread = attempt { organizer.thread(sms.threadId) }
        if (thread?.blocked == true) return
        notifier.show(alertFor(sms.address, context.getString(R.string.mms_failed), sms, row, thread))
    }

    private suspend fun setStatus(id: Long, status: SendStatus) {
        attempt { organizer.setStatus(id, status) } ?: store.setStatus(id, status)
    }

    private fun announceUnreadable() =
        notifier.show(Alert(-1, -1, "", context.getString(R.string.photo_title), context.getString(R.string.photo_text), Channel.PERSONAL))

    /** A problem in our own sorting must never lose or hide a message. */
    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (_: Exception) {
        coroutineContext.ensureActive()
        null
    }
}
