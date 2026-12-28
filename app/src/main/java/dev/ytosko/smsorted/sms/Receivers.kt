package dev.ytosko.smsorted.sms

import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsMessage
import android.telephony.SmsManager
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import kotlinx.coroutines.launch

/** Runs work past the end of onReceive, which Android would otherwise cut short. */
internal fun BroadcastReceiver.finishLater(context: Context, block: suspend () -> Unit) {
    // Null when Android did not call us, or when someone asked twice. The work matters more than the courtesy.
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    context.app.scope.launch { try { block() } finally { pending?.finish() } }
}

/** New texts. Android sends this only to the default SMS app. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        val address = parts.first().displayOriginatingAddress?.takeIf(String::isNotBlank) ?: context.getString(R.string.unknown_sender)
        finishLater(context) {
            context.app.incoming.handle(address, parts.map { it.displayMessageBody.orEmpty() }, System.currentTimeMillis(), simOf(intent))
        }
    }
}

/** The network's answers about texts we sent. */
class SendStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        val ok = resultCode == Activity.RESULT_OK
        finishLater(context) {
            when (intent.action) {
                SENT -> context.app.outgoing.partSent(id, ok)
                DELIVERED -> if (arrived(intent)) context.app.outgoing.delivered(id)
            }
        }
    }

    /** Android says OK for every report. Whether the text arrived is inside it. */
    private fun arrived(intent: Intent): Boolean {
        val format = intent.getStringExtra("format")
        val report = runCatching { SmsMessage.createFromPdu(intent.getByteArrayExtra("pdu"), format) }.getOrNull() ?: return false
        return wasDelivered(report.status, format)
    }

    companion object {
        const val SENT = "dev.ytosko.smsorted.SENT"
        const val DELIVERED = "dev.ytosko.smsorted.DELIVERED"
    }
}

/** GSM counts from 0 to 31 for "received". CDMA networks keep their own numbers in the upper half. */
fun wasDelivered(status: Int, format: String?): Boolean =
    if (format == "3gpp2") (status shr 16) and 0xFF == 2 else status in 0..31

class AndroidSmsGateway(private val context: Context, private val wantsReports: () -> Boolean) : SmsGateway {
    override fun split(body: String): List<String> = managerFor(context, null).divideMessage(body)

    override fun send(id: Long, address: String, parts: List<String>, sim: Int?) {
        // Changeable, because Android adds the network's report to it. It can only ever reach our own receiver.
        val changeable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        fun answer(action: String, part: Int) = PendingIntent.getBroadcast(
            context, 0, Intent(action, Uri.parse("smsorted://$part/$id"), context, SendStatusReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or if (action == SendStatusReceiver.DELIVERED) changeable else PendingIntent.FLAG_IMMUTABLE,
        )
        val sent = ArrayList(parts.indices.map { answer(SendStatusReceiver.SENT, it) })
        val delivered = if (wantsReports()) ArrayList(parts.indices.map { answer(SendStatusReceiver.DELIVERED, it) }) else null
        managerFor(context, sim).sendMultipartTextMessage(address, null, ArrayList(parts), sent, delivered)
    }
}

/** "Reply with a text" when declining a call. */
class RespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val address = intent?.data?.schemeSpecificPart?.substringBefore('?')?.let(Uri::decode)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (address.isNullOrBlank() || text.isNullOrBlank()) stopSelf(startId)
        else app.scope.launch { app.outgoing.send(address, text); stopSelf(startId) }
        return START_NOT_STICKY
    }
}
