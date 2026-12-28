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
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Save, then sort, then announce. A problem while sorting must never lose or hide a text. */
class IncomingHandler(private val store: MessageStore, private val organizer: Organizer, private val notifier: Notifier) {
    suspend fun handle(address: String, parts: List<String>, date: Long, sim: Int? = null) {
        val body = parts.joinToString("")
        val sms = attempt { store.insertIncoming(address, body, date) }
        val row = sms?.let { attempt { organizer.index(it) } }
        val thread = sms?.let { attempt { organizer.thread(it.threadId) } }
        if (sms != null && sim != null) attempt { organizer.useSim(sms.threadId, sim, byUser = false) }
        if (thread?.blocked == true) return
        notifier.show(alertFor(address, body, sms, row, thread))
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        coroutineContext.ensureActive()
        null
    }
}

internal fun alertFor(address: String, body: String, sms: Sms?, row: MessageRow?, thread: ThreadRow?) = Alert(
    threadId = sms?.threadId ?: -1,
    messageId = sms?.id ?: -1,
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
