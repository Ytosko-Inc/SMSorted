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

/** The one rule for which SIM is used, so the button can never promise something else. */
fun pickSim(sims: List<Sim>, wanted: Int?, usual: Int): Int? = when {
    sims.isEmpty() -> wanted
    sims.any { it.id == wanted } -> wanted
    sims.any { it.id == usual } -> usual
    else -> sims.first().id
}

@Suppress("DEPRECATION")
fun managerFor(context: Context, sim: Int?): SmsManager {
    val usual = context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
    val id = pickSim(activeSims(context), sim, SubscriptionManager.getDefaultSmsSubscriptionId()) ?: return usual
    return if (Build.VERSION.SDK_INT >= 31) usual.createForSubscriptionId(id) else SmsManager.getSmsManagerForSubscriptionId(id)
}
