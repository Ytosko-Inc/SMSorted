package dev.ytosko.smsorted.sorting

enum class Section { PERSONAL, BUSINESS }

data class SectionInput(
    val userChoice: Section?,
    val type: SenderType,
    val savedContact: Boolean,
    val replies: List<String>,
    val allReadAsBusiness: Boolean,
)

data class SectionResult(val section: Section, val unknownSender: Boolean)

private val keywordReplies = setOf("STOP", "STOPALL", "UNSUBSCRIBE", "CANCEL", "END", "QUIT", "HELP", "INFO", "START")

/** Texting STOP to a promotion does not make it a friend. */
fun isRealReply(text: String): Boolean = text.trim().trimEnd('.', '!').uppercase() !in keywordReplies

fun decideSection(i: SectionInput): SectionResult = when {
    i.userChoice != null -> SectionResult(i.userChoice, false)
    i.type != SenderType.PHONE -> SectionResult(Section.BUSINESS, false)
    i.savedContact || i.replies.any(::isRealReply) -> SectionResult(Section.PERSONAL, false)
    i.allReadAsBusiness -> SectionResult(Section.BUSINESS, false)
    else -> SectionResult(Section.PERSONAL, true)
}
