package dev.ytosko.smsorted.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import dev.ytosko.smsorted.app

/** News about photo and group messages. Android sends this only to the default SMS app. */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val sim = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, intent.getIntExtra("subscription", -1))
        finishLater(context) { context.app.incomingMms.pushed(intent.getByteArrayExtra("data"), sim) }
    }
}
