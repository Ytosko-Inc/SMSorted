package dev.ytosko.smsorted.sms.mms

import android.content.Context
import dev.ytosko.smsorted.R
import dev.ytosko.smsorted.data.Attachment
import dev.ytosko.smsorted.data.MessageRow
import dev.ytosko.smsorted.data.SendStatus
import dev.ytosko.smsorted.data.isMms

/** An MMS that is still waiting on the network, either being fetched or after a failed try. */
val MessageRow.isWaiting get() = id.isMms && incoming && status != SendStatus.NONE

/** What to say about a message in one line, also when it has no words of its own. */
fun describe(context: Context, body: String, attachments: List<Attachment>): String = when {
    body.isNotBlank() -> body
    attachments.isEmpty() -> context.getString(R.string.mms_empty)
    attachments.any { it.isImage } -> context.getString(R.string.photo)
    attachments.any { it.type.startsWith("video/") } -> context.getString(R.string.video)
    attachments.any { it.type.startsWith("audio/") } -> context.getString(R.string.audio)
    else -> context.getString(R.string.file)
}

fun MessageRow.words(context: Context): String = when {
    isWaiting -> context.getString(if (status == SendStatus.SENDING) R.string.mms_downloading else R.string.mms_failed)
    id.isMms -> describe(context, body, attachments)
    else -> body
}
