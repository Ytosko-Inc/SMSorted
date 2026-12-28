package dev.ytosko.smsorted.notify

enum class Channel { PERSONAL, CODES, BUSINESS, PROMOTIONS }

data class Alert(
    val threadId: Long,
    val messageId: Long,
    val address: String,
    val title: String,
    val text: String,
    val channel: Channel,
    val code: String? = null,
    val possibleScam: Boolean = false,
)

fun interface Notifier { fun show(alert: Alert) }
