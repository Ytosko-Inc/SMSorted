package dev.ytosko.smsorted.sorting

import java.util.concurrent.ConcurrentHashMap

/**
 * Stricter than the OTP label, because deleting cannot be undone. When in doubt, keep.
 * The text itself has to prove that the code is short-lived, and nothing in it may hint at a later use.
 */
fun maySafelyDelete(
    m: Incoming,
    label: Label?,
    section: Section,
    userLabelled: Boolean,
    suspicious: Boolean,
    packs: List<LanguagePack>,
): Boolean {
    if (m.savedContact || section != Section.BUSINESS || label != Label.OTP || userLabelled || suspicious) return false
    // A person may be passing on a code they were sent.
    if (senderType(m.address) == SenderType.PHONE) return false
    val text = plain(m.body)
    return isCertainlyOneTime(normalize(m.body), packs) && rules.getOrPut(packs) { CleanupRule(packs) }.isShortLived(text)
}

private val rules = ConcurrentHashMap<List<LanguagePack>, CleanupRule>()

/** [normalize], plus one form for spaces and hyphens, so that "wi-fi" and "wi fi" are the same and nothing hides a word. */
private fun plain(text: String): String = normalize(text)
    .replace(Regex("\\p{Z}"), " ")
    .replace(Regex("\\p{Cf}"), "")
    .replace(Regex("[\\u2010-\\u2015]"), "-")
    .replace(Regex("(?<=\\p{L})-(?=\\p{L})"), " ")

private class CleanupRule(packs: List<LanguagePack>) {
    private val clear = phrases(packs.flatMap { it.clearOtp })
    private val secrecy = phrases(packs.flatMap { it.secrecy })
    private val purposeWords = phrases(packs.flatMap { it.purposeWords })
    private val purposes = phrases(packs.flatMap { it.purposes })
    private val validity = phrases(packs.flatMap { it.validity })
    private val later = phrases(packs.flatMap { it.later })
    private val harmless = phrases(packs.flatMap { it.harmless })
    private val completed = phrases(packs.flatMap { it.completed })

    private val minutes = Regex("(?<![\\d.,])(\\d{1,5})[\\s-]*" + anyOf(packs.flatMap { it.minutes }))
    private val hours = Regex("(?<![\\p{L}\\p{M}])" + anyOf(packs.flatMap { it.hours }))
    private val upTo24 = Regex("(?<![\\d.,])(?:1?\\d|2[0-4])[\\s-]*$")
    private val days = Regex("(?<![\\p{L}\\p{N}])\\d{1,3}[\\s-]*" + anyOf(packs.flatMap { it.days }))
    private val dates = anyOf(packs.flatMap { it.months }).let { month ->
        listOf(
            Regex("(?<!\\d)\\d{1,2}(?:st|nd|rd|th|er)?[\\s.,-]*(?:(?:of|de)\\s+)?$month"),
            Regex("(?<![\\p{L}\\p{M}])$month[\\s.,-]*\\d{1,2}(?!\\d)"),
            Regex("(?<![\\p{L}\\p{N}])(?:\\d{1,2}(?:st|nd|rd|th)|(?:el|le) \\d{1,2})(?![\\p{L}\\p{N}]|[.,]\\d)"),
            // 14/03, 14-03, 14/3/27 and 2027-03-14, but not 24/7 or part of a longer number.
            Regex("(?<![\\d./-])(?!24/7)(?:0?[1-9]|[12]\\d|3[01])(?:/|-(?=\\d\\d))(?:0?[1-9]|[12]\\d|3[01])(?![\\d-])"),
            Regex("(?<![\\d./-])\\d{1,2}([./-])\\d{1,2}\\1(?:\\d{4}|\\d{2})(?!\\d|[./-]\\d)"),
            Regex("(?<!\\d)\\d{4}[./-]\\d{1,2}[./-]\\d{1,2}(?!\\d)"),
        )
    }

    fun isShortLived(text: String): Boolean =
        clear.matches(text) && !completed.matches(text) && !isNeededLater(text) &&
            (lastsMinutes(text) || saysNothingElse(text))

    /** "Do not show this to anyone" is no reason to keep a code, so such warnings are taken out first. */
    private fun isNeededLater(text: String): Boolean {
        val rest = secrecy.removeFrom(text)
        return later.matches(harmless.removeFrom(rest)) || days.containsMatchIn(rest) || dates.any { it.containsMatchIn(rest) } ||
            hours.findAll(rest).any { !upTo24.containsMatchIn(rest.substring(0, it.range.first)) } ||
            minutes.findAll(rest).any { it.groupValues[1].toInt() > DAY_IN_MINUTES }
    }

    /** "Expires in 10 minutes": a number of minutes or seconds, at most four words away from a word about validity. */
    private fun lastsMinutes(text: String): Boolean {
        val times = minutes.findAll(text).map { it.range }.toList()
        return times.isNotEmpty() && validity.find(text).any { word ->
            times.any { time ->
                val between = if (word.first < time.first) text.between(word, time) else text.between(time, word)
                !Regex("[.!?।](?:\\s|$)").containsMatchIn(between) && between.split(' ').count { it.isNotBlank() } <= 4
            }
        }
    }

    /**
     * One short sentence such as "482913 is your login code", with nothing around it but a greeting and warnings such as
     * "Do not share it". No word list knows every use a code can have, so any other text is a reason to keep it.
     */
    private fun saysNothingElse(text: String): Boolean {
        val sentences = text.split(sentenceEnd).map { it.split(clauseEnd).filter { part -> part.any(Char::isLetterOrDigit) } }
        // What follows a warning belongs to it: "If you did not request this, change your password".
        if (sentences.any { parts -> parts.any(secrecy::matches) && parts.sumOf(::words) > LONGEST_WARNING }) return false
        val rest = sentences.flatMap { parts -> parts.takeWhile { !secrecy.matches(it) } }
        val greeted = rest.size == 2 && words(rest[0]) <= 3 && rest[0].none(Char::isDigit)
        val code = rest.lastOrNull() ?: return true
        return (rest.size == 1 || greeted) && words(code) <= LONGEST_CODE_SENTENCE &&
            (!purposeWords.matches(code) || purposes.matches(code))
    }

    private fun words(part: String) = part.split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) }

    private fun String.between(a: IntRange, b: IntRange) = if (a.last + 1 >= b.first) "" else substring(a.last + 1, b.first)

    /** Longer phrases first, so that taking one out never leaves half of a longer one behind. */
    private fun phrases(all: List<String>) = Phrases(all.map(::plain).distinct().sortedByDescending { it.length })

    /** Only Latin words need a clean end, as in [Phrases]. */
    private fun anyOf(words: List<String>): String = words.map(::plain).distinct().sortedByDescending { it.length }
        .joinToString("|", "(?:", ")") { Regex.escape(it) + if (it.last() in 'a'..'z') "(?![\\p{L}\\p{M}\\p{N}])" else "" }

    private companion object {
        const val DAY_IN_MINUTES = 24 * 60
        const val LONGEST_WARNING = 18
        const val LONGEST_CODE_SENTENCE = 14
        // The full stop in "Rs. 500" ends nothing.
        val sentenceEnd = Regex("(?<!\\s(?:rs|tk|mr|mrs|ms|dr))[.](?=\\s|$)|[!।;](?=\\s|$)|\\n")
        val clauseEnd = Regex("[?,](?=\\s|$)")
    }
}
