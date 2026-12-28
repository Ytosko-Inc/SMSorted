package dev.ytosko.smsorted.sms.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** The way to the phone network. Android does the actual sending and fetching, so the app needs no internet permission. */
interface MmsGateway {
    /** The largest message the carrier takes, in bytes. */
    val maxSize: Int
    fun send(id: Long, pdu: ByteArray)
    fun download(message: Pending)
    /** Without this, the network keeps offering a message we already have. */
    fun acknowledge(message: Pending)
}

private const val DEFAULT_MAX_SIZE = 1024 * 1024
private const val DAY = 24 * 60 * 60 * 1000L

/** Messages pass between us and Android as files in this folder. */
class MmsFiles(private val context: Context) {
    private val folder get() = File(context.cacheDir, "mms").apply { mkdirs() }
    fun uri(file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    fun find(name: String) = File(folder, File(name).name)

    fun create(content: ByteArray? = null): File {
        folder.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > DAY }?.forEach { it.delete() }
        return File(folder, UUID.randomUUID().toString()).apply { if (content == null) createNewFile() else writeBytes(content) }
    }
}

class AndroidMmsGateway(private val context: Context) : MmsGateway {
    private val files = MmsFiles(context)

    @Suppress("DEPRECATION")
    private fun manager(subId: Int = -1): SmsManager {
        val usual = context.getSystemService(SmsManager::class.java) ?: SmsManager.getDefault()
        return when {
            subId < 0 -> usual
            Build.VERSION.SDK_INT >= 31 -> usual.createForSubscriptionId(subId)
            else -> SmsManager.getSmsManagerForSubscriptionId(subId)
        }
    }

    private fun config(manager: SmsManager): Bundle = runCatching { manager.carrierConfigValues }.getOrNull() ?: Bundle.EMPTY

    override val maxSize: Int get() = config(manager()).getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0).takeIf { it > 0 } ?: DEFAULT_MAX_SIZE

    override fun send(id: Long, pdu: ByteArray) {
        val file = files.create(pdu)
        manager().sendMultimediaMessage(context, files.uri(file), null, null, answer(MmsStatusReceiver.SENT, id, file))
    }

    override fun download(message: Pending) {
        val manager = manager(message.subId)
        // Some networks leave the end of the address for the phone to fill in.
        val unfinished = message.url.endsWith("=") && config(manager).getBoolean(SmsManager.MMS_CONFIG_APPEND_TRANSACTION_ID)
        val file = files.create()
        manager.downloadMultimediaMessage(
            context, if (unfinished) message.url + message.transactionId else message.url, files.uri(file), null, answer(MmsStatusReceiver.DOWNLOADED, message.id, file),
        )
    }

    override fun acknowledge(message: Pending) {
        val manager = manager(message.subId)
        val file = files.create(receivedPdu(message.transactionId))
        val address = message.url.takeIf { config(manager).getBoolean(SmsManager.MMS_CONFIG_NOTIFY_WAP_MMSC_ENABLED) }
        manager.sendMultimediaMessage(context, files.uri(file), address, null, answer(MmsStatusReceiver.ACKNOWLEDGED, message.id, file))
    }

    /** Mutable, because Android adds the network's reply to it. It can only ever reach our own receiver. */
    private fun answer(action: String, id: Long, file: File): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(action, Uri.parse("smsorted://${file.name}/$id"), context, MmsStatusReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
    )
}

/** Our own numbers, as far as the SIM cards know them. Needed to leave ourselves out of group conversations. */
fun ownNumbers(context: Context, subId: Int): List<String> {
    val phone = context.getSystemService(TelephonyManager::class.java) ?: return emptyList()
    val sims = setOf(
        subId, SubscriptionManager.getDefaultSmsSubscriptionId(), SubscriptionManager.getDefaultVoiceSubscriptionId(), SubscriptionManager.getDefaultDataSubscriptionId(),
    ).filter { it >= 0 }
    return sims.mapNotNull { sim ->
        // Android allows this for apps that can read texts.
        @Suppress("DEPRECATION", "MissingPermission", "HardwareIds")
        runCatching { phone.createForSubscriptionId(sim).line1Number }.getOrNull()?.takeIf(String::isNotBlank)
    }.distinct()
}
