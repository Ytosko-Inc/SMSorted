package dev.ytosko.smsorted.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput as CompatRemoteInput
import dev.ytosko.smsorted.MainActivity
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.app
import dev.ytosko.smsorted.data.isGroup
import dev.ytosko.smsorted.sms.finishLater
import dev.ytosko.smsorted.sorting.SenderType
import dev.ytosko.smsorted.sorting.senderType

class AndroidNotifier(private val context: Context) : Notifier {
    init {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun channel(c: Channel, name: Int, importance: Int) = NotificationChannel(c.name, context.getString(name), importance)
        manager.createNotificationChannels(
            listOf(
                channel(Channel.PERSONAL, R.string.channel_personal, NotificationManager.IMPORTANCE_HIGH),
                channel(Channel.CODES, R.string.channel_codes, NotificationManager.IMPORTANCE_HIGH),
                channel(Channel.BUSINESS, R.string.channel_business, NotificationManager.IMPORTANCE_DEFAULT),
                channel(Channel.PROMOTIONS, R.string.channel_promotions, NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    override fun show(alert: Alert) {
        val hidden = context.app.settings.choices.value.hidePreviews
        val open = Intent(context, MainActivity::class.java).setData(Uri.parse("smsorted://thread/${alert.threadId}"))
            .putExtra(MainActivity.THREAD, alert.threadId).putExtra(MainActivity.MESSAGE, alert.messageId).putExtra(MainActivity.KEY, context.app.settings.key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val shownText = when {
            hidden -> context.getString(R.string.new_message)
            alert.possibleScam -> context.getString(R.string.scam_prefix, alert.text)
            else -> alert.text
        }
        val builder = NotificationCompat.Builder(context, alert.channel.name)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0A6C80.toInt())
            .setContentTitle(alert.title)
            .setContentText(shownText)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAllowSystemGeneratedContextualActions(false) // One copy button is enough.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, alert.channel.name).setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(context.getString(R.string.app_name)).setContentText(context.getString(R.string.new_message)).build(),
            )
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (alert.channel == Channel.PERSONAL && !hidden && !alert.possibleScam) {
            // Several quick texts from one person stay readable together.
            val earlier = context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull { it.tag == tag(alert) }
                ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it.notification) }
            builder.setStyle(
                (earlier ?: NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.you)).build()))
                    .addMessage(alert.text, System.currentTimeMillis(), Person.Builder().setName(alert.title).build()),
            )
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(shownText))
        }
        if (alert.code != null) builder.addAction(0, if (hidden) context.getString(R.string.copy_hidden_code) else context.getString(R.string.copy_code, alert.code), action(COPY, alert) { putExtra(CODE, alert.code) })
        if (alert.threadId >= 0) {
            if (alert.channel == Channel.PERSONAL && !alert.possibleScam && (isGroup(alert.address) || senderType(alert.address) != SenderType.NAME)) {
                builder.addAction(
                    NotificationCompat.Action.Builder(0, context.getString(R.string.reply), action(REPLY, alert, mutable = true) { putExtra(ADDRESS, alert.address) })
                        .addRemoteInput(CompatRemoteInput.Builder(TEXT).setLabel(context.getString(R.string.text_message)).build())
                        .setAllowGeneratedReplies(false).build(),
                )
            }
            builder.addAction(0, context.getString(R.string.mark_read), action(READ, alert) {})
        }
        try {
            NotificationManagerCompat.from(context).notify(tag(alert), 1, builder.build())
        } catch (_: SecurityException) {
            // The user turned notifications off.
        }
    }

    private fun action(name: String, alert: Alert, mutable: Boolean = false, extras: Intent.() -> Unit) = PendingIntent.getBroadcast(
        context, 0,
        Intent(name, Uri.parse("smsorted://${alert.threadId}/${alert.messageId}"), context, NotificationActions::class.java)
            .putExtra(MainActivity.THREAD, alert.threadId).putExtra(MainActivity.MESSAGE, alert.messageId).apply(extras),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val COPY = "dev.ytosko.smsorted.COPY"
        const val REPLY = "dev.ytosko.smsorted.REPLY"
        const val READ = "dev.ytosko.smsorted.READ"
        const val CODE = "code"
        const val ADDRESS = "address"
        const val TEXT = "text"

        /** Codes get their own notification, so one never covers a bank alert from the same sender. */
        private fun tag(alert: Alert) = when {
            alert.threadId < 0 -> "unsaved${alert.messageId}"
            alert.channel == Channel.CODES -> "code-${alert.threadId}"
            else -> "thread-${alert.threadId}"
        }
        fun clearCode(context: Context, threadId: Long) = NotificationManagerCompat.from(context).cancel("code-$threadId", 1)
        fun clear(context: Context, threadId: Long) {
            clearCode(context, threadId)
            NotificationManagerCompat.from(context).cancel("thread-$threadId", 1)
        }
    }
}

/** Marks the code as sensitive, so newer phones do not show it in the clipboard preview. */
fun copyCode(context: Context, code: String) {
    val clip = ClipData.newPlainText("code", code)
    clip.description.extras = PersistableBundle().apply {
        putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

class NotificationActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val thread = intent.getLongExtra(MainActivity.THREAD, -1)
        val organizer = context.app.organizer
        when (intent.action) {
            AndroidNotifier.COPY -> {
                copyCode(context, intent.getStringExtra(AndroidNotifier.CODE) ?: return)
                Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
                AndroidNotifier.clearCode(context, thread)
                // Only the code has been dealt with, not everything else this sender wrote.
                val message = intent.getLongExtra(MainActivity.MESSAGE, -1)
                if (message >= 0) finishLater(context) { organizer.markMessageRead(message) }
            }
            AndroidNotifier.REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(AndroidNotifier.TEXT)?.toString()
                val address = intent.getStringExtra(AndroidNotifier.ADDRESS)
                AndroidNotifier.clear(context, thread)
                finishLater(context) {
                    if (text != null && address != null) context.app.outgoing.send(address, text)
                    organizer.markRead(thread)
                }
            }
            AndroidNotifier.READ -> {
                AndroidNotifier.clear(context, thread)
                finishLater(context) { organizer.markRead(thread) }
            }
        }
    }
}
