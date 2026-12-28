package dev.ytosko.smsorted.sms

import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsManager
import dev.ytosko.smsorted.app
import kotlinx.coroutines.launch

/** Runs work past the end of onReceive, which Android would otherwise cut short. */
internal fun BroadcastReceiver.finishLater(context: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    context.app.scope.launch { try { block() } finally { pending.finish() } }
}

/** New texts. Android sends this only to the default SMS app. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        val address = parts.firstOrNull()?.displayOriginatingAddress ?: return
        finishLater(context) {
            context.app.incoming.handle(address, parts.map { it.displayMessageBody.orEmpty() }, System.currentTimeMillis())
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
                DELIVERED -> if (ok) context.app.outgoing.delivered(id)
            }
        }
    }

    companion object {
        const val SENT = "dev.ytosko.smsorted.SENT"
        const val DELIVERED = "dev.ytosko.smsorted.DELIVERED"
    }
}

class AndroidSmsGateway(private val context: Context, private val wantsReports: () -> Boolean) : SmsGateway {
    private val manager get() = context.getSystemService(SmsManager::class.java) ?: @Suppress("DEPRECATION") SmsManager.getDefault()

    override fun split(body: String): List<String> = manager.divideMessage(body)

    override fun send(id: Long, address: String, parts: List<String>) {
        fun answer(action: String, part: Int) = PendingIntent.getBroadcast(
            context, 0, Intent(action, Uri.parse("smsorted://$part/$id"), context, SendStatusReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val sent = ArrayList(parts.indices.map { answer(SendStatusReceiver.SENT, it) })
        val delivered = if (wantsReports()) ArrayList(parts.indices.map { answer(SendStatusReceiver.DELIVERED, it) }) else null
        manager.sendMultipartTextMessage(address, null, ArrayList(parts), sent, delivered)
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
