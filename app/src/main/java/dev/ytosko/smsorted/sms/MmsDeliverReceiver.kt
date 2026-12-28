package dev.ytosko.smsorted.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.notify.Alert
import dev.ytosko.smsorted.notify.Channel

/** Photo and group messages. Says so honestly instead of dropping them in silence. */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.app.notifier.show(
            Alert(-1, -1, "", context.getString(R.string.photo_title), context.getString(R.string.photo_text), Channel.PERSONAL),
        )
    }
}
