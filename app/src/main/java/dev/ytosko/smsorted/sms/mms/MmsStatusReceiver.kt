package dev.ytosko.smsorted.sms.mms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.sms.finishLater

/** Android's answers about messages it sent or fetched for us. */
class MmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        val file = MmsFiles(context).find(intent.data?.authority ?: return)
        val ok = resultCode == Activity.RESULT_OK
        finishLater(context) {
            try {
                when (intent.action) {
                    SENT -> context.app.outgoing.answered(id, ok, intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA))
                    DOWNLOADED -> context.app.incomingMms.downloaded(id, if (ok && file.exists()) file.readBytes() else null)
                }
            } finally {
                file.delete()
            }
        }
    }

    companion object {
        const val SENT = "dev.ytosko.smsorted.MMS_SENT"
        const val DOWNLOADED = "dev.ytosko.smsorted.MMS_DOWNLOADED"
        const val ACKNOWLEDGED = "dev.ytosko.smsorted.MMS_ACKNOWLEDGED"
    }
}
