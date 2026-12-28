package dev.ytosko.smsorted.sms

import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.MessageStore
import dev.ytosko.smsorted.data.Organizer
import dev.ytosko.smsorted.data.Sms
import dev.ytosko.smsorted.data.ThreadRow
import dev.ytosko.smsorted.notify.Alert
import dev.ytosko.smsorted.notify.Channel
import dev.ytosko.smsorted.notify.Notifier
import dev.ytosko.smsorted.sorting.Label
import dev.ytosko.smsorted.sorting.Section
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** A text the phone would not store. It waits here instead of getting lost. */
data class Unsaved(val key: String, val address: String, val body: String, val date: Long, val sim: Int?)

interface Pocket {
    fun put(text: Unsaved)
    fun all(): List<Unsaved>
    fun remove(key: String)
}

/** Save, then sort, then announce. A problem while sorting must never lose or hide a text. */
class IncomingHandler(private val store: MessageStore, private val organizer: Organizer, private val notifier: Notifier, private val pocket: Pocket, private val unblocked: (String) -> Boolean) {
    suspend fun handle(address: String, parts: List<String>, date: Long, sim: Int? = null) {
        val body = parts.joinToString("")
        val sms = save(address, body, date)
        if (sms == null) pocket.put(Unsaved(UUID.randomUUID().toString(), address, body, date, sim))
        val row = sms?.let { attempt { organizer.index(it) } }
        var thread = sms?.let { attempt { organizer.thread(it.threadId) } }
        if (sms != null && sim != null) attempt { organizer.useSim(sms.threadId, sim, byUser = false) }
        if (thread?.blocked == true) {
            // Only numbers can be on the phone's list. If this one no longer is, it was unblocked in the phone's settings.
            if (senderType(address) == SenderType.NAME || !unblocked(address)) return
            attempt { organizer.setBlocked(sms!!.threadId, false) }
            thread = thread.copy(blocked = false)
        }
        notifier.show(alertFor(address, body, sms, row, thread, date))
    }

    private suspend fun save(address: String, body: String, date: Long): Sms? {
        repeat(3) { round ->
            attempt { store.insertIncoming(address, body, date) }?.let { return it }
            delay(150L * (round + 1))
        }
        return null
    }

    /** Tries again to store what the phone refused before. */
    suspend fun rescue() {
        for (text in pocket.all()) {
            val sms = attempt { store.insertIncoming(text.address, text.body, text.date) } ?: return
            pocket.remove(text.key)
            attempt { organizer.index(sms) }
            if (text.sim != null) attempt { organizer.useSim(sms.threadId, text.sim, byUser = false) }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        coroutineContext.ensureActive()
        null
    }
}

internal fun alertFor(address: String, body: String, sms: Sms?, row: MessageRow?, thread: ThreadRow?, date: Long = 0) = Alert(
    threadId = sms?.threadId ?: -1,
    // Without a message to point at, the time keeps one notification from replacing another.
    messageId = sms?.id ?: -date,
    address = address,
    title = thread?.name ?: address,
    text = body,
    channel = when {
        row?.label == Label.OTP -> Channel.CODES
        row?.label == Label.PROMO -> Channel.PROMOTIONS
        thread?.section == Section.BUSINESS -> Channel.BUSINESS
        else -> Channel.PERSONAL
    },
    code = row?.code,
    possibleScam = row?.suspicious == true,
)
