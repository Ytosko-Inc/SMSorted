package dev.ytosko.smsorted.sms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

/** A SIM card in the phone. [slot] is 1 or 2, as printed next to the SIM trays. */
data class Sim(val id: Int, val slot: Int, val name: String)

@SuppressLint("MissingPermission")
fun activeSims(context: Context): List<Sim> {
    if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val sims = runCatching { context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList }.getOrNull()
    return sims.orEmpty().map { Sim(it.subscriptionId, it.simSlotIndex + 1, (it.displayName ?: it.carrierName ?: "").toString()) }.sortedBy { it.slot }
}

/** The SIM a text arrived on, or null when the phone did not say. */
fun simOf(intent: Intent): Int? =
    intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, intent.getIntExtra("subscription", -1)).takeIf { it >= 0 }

/** The wanted SIM, or the usual one if that SIM has since been taken out. */
@Suppress("DEPRECATION")
fun managerFor(context: Context, sim: Int?): SmsManager {
    val usual = context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
    val sims = activeSims(context)
    // With two SIMs and no usual one, Android would fail or ask each time, so take the first.
    val wanted = sim?.takeIf { id -> sims.isEmpty() || sims.any { it.id == id } }
        ?: if (sims.size > 1 && SubscriptionManager.getDefaultSmsSubscriptionId() < 0) sims.first().id else return usual
    return if (Build.VERSION.SDK_INT >= 31) usual.createForSubscriptionId(wanted) else SmsManager.getSmsManagerForSubscriptionId(wanted)
}
