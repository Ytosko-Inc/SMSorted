package dev.ytosko.smsorted.sorting

private val candidate = Regex("(?<!\\d)(?:\\d{4,8}|\\d{3,4}[ -]\\d{3,4})(?!\\d)")
private val money = "tk|taka|bdt|rs|inr|usd|cad|aud|nzd|sgd|aed|sar|myr|pkr|lkr|npr|gbp|eur|euro|euros|dollars?|pounds?|rupees?"
private val sign = "টাকা|৳|रुपये|रु|₹|\\$|€|£"
private val moneyBefore = Regex("(?:(?<![a-z])(?:$money)|$sign)\\.?\\s*$")
private val unitAfter = Regex("^\\s*(?:$money|$sign|hrs|hours|minutes|mins|seconds|days|points|gb|mb|km|miles)(?![a-z])")
private val referenceBefore = Regex(
    "(?<![a-z])(?:ending(?: in| with)?|a/c|acct?|account|card|order|invoice|ref|reference|booking|ticket|no|number|id|trxid|txnid|" +
        "case|policy|flight|train|room|pnr|compte|carte|commande|cuenta|tarjeta|pedido|terminada en|" +
        "अकाउंट|खाता|खाते|कार्ड|অ্যাকাউন্ট|হিসাব|কার্ড|অর্ডার)[\\s.:#*x-]*$",
)
private val callBefore = Regex(
    "(?<![a-z])(?:(?:call|dial|contact|phone|ring|tel|helpline|hotline|customer care|हेल्पलाइन|হেল্পলাইন|হটলাইন)(?: us)?(?: at| on| now)?|" +
        "(?:text|sms|reply)\\s[^.]{0,20}to)[\\s.:#]*$",
)
private val monthBefore = Regex(
    "(?<![a-z])(?:in|since|(?:jan|feb|mar|apr|may|june?|july?|aug|sept?|oct|nov|dec)[a-z]*\\.?(?:\\s\\d{1,2}(?:st|nd|rd|th)?)?,?)\\s$",
)

/** A code that mixes letters and digits, such as A7K2P9 or K7P-4QX. Only read right next to the words for a code. */
private const val MIXED = "(?=[a-z0-9-]*(?:[a-z]\\d|\\d[a-z]))(?!x+\\d+(?![a-z0-9]))(?:[a-z0-9]{5,8}|[a-z0-9]{3,4}-[a-z0-9]{3,4})(?![\\p{L}\\p{N}-])"
private val mixedAfter = Regex("^(?:(?:\\s+(?:is|es|est))?[\\s:]+|(?:\\s+[a-z]+){1,4}:\\s*)($MIXED)")
private val mixedFirst = Regex("^\\W*($MIXED)(?= is your )")
private val amountOrTime = Regex("(?:$money)\\d+|\\d+(?:mins?|minutes|hrs?|hours|days?|secs?)|\\d+[a-z]{3}\\d+")

internal class OtpFinder(packs: List<LanguagePack>) {
    private val words = Phrases(packs.flatMap { it.otp })
    private val weakWords = Phrases(packs.flatMap { it.weakOtp })
    private val vagueWords = Phrases(packs.flatMap { it.vagueOtp })
    private val notCodes = Phrases(packs.flatMap { it.notOtp })

    /**
     * The code nearest to a word like "OTP", or null. Ordinary phone numbers need words that only a machine would use,
     * and [certain] leaves out codes that someone may need again.
     */
    fun find(normalized: String, fromPhone: Boolean = false, certain: Boolean = false): String? {
        if (notCodes.matches(normalized)) return null
        val strong = words.find(normalized).toList()
        val mentions = strong + (if (fromPhone) emptySequence() else weakWords.find(normalized)) +
            (if (fromPhone || certain) emptySequence() else vagueWords.find(normalized))
        if (mentions.isEmpty()) return null
        mixedCode(normalized, strong)?.let { return it }
        return candidate.findAll(normalized).filter { isFree(normalized, it, mentions) }
            .minByOrNull { found -> mentions.minOf { distance(it, found.range) } + if (looksLikeYear(found.value)) 1000 else 0 }
            ?.value?.filter { it.isDigit() }
    }

    private fun mixedCode(text: String, mentions: List<IntRange>): String? {
        if (mentions.isEmpty()) return null
        val found = mentions.firstNotNullOfOrNull { mixedAfter.find(text.substring(it.last + 1)) } ?: mixedFirst.find(text)
        return found?.groupValues?.get(1)?.takeUnless { amountOrTime.matches(it) }
    }

    /** Not part of an amount, a date, a phone number or a reference. */
    private fun isFree(text: String, found: MatchResult, mentions: List<IntRange>): Boolean {
        val before = text.substring(0, found.range.first)
        val after = text.substring(found.range.last + 1)
        val split = found.value.any { !it.isDigit() }
        val named = mentions.any { it.last < found.range.first && text.substring(it.last + 1, found.range.first).all { c -> c in " :.#" } }
        return when {
            before.length > 1 && before.last() in ".,/:-" && before[before.length - 2].isDigit() -> false
            before.lastOrNull() in 'a'..'z' || after.firstOrNull() in 'a'..'z' -> false
            before.endsWith("+") || after.startsWith("%") -> false
            after.length > 1 && after[0] in ".,/:-" && after[1].isDigit() -> false
            split && (Regex("\\d\\)?[ -]$").containsMatchIn(before) || Regex("^[ -]\\d").containsMatchIn(after)) -> false
            moneyBefore.containsMatchIn(before) || unitAfter.containsMatchIn(after) -> false
            looksLikeYear(found.value) && monthBefore.containsMatchIn(before) -> false
            named -> true
            callBefore.containsMatchIn(before) -> false
            else -> !referenceBefore.containsMatchIn(before)
        }
    }

    private fun looksLikeYear(value: String) = value.length == 4 && value.startsWith("20")
    private fun distance(a: IntRange, b: IntRange) = maxOf(0, b.first - a.last, a.first - b.last)
}

private val finders = java.util.concurrent.ConcurrentHashMap<List<LanguagePack>, OtpFinder>()

internal fun isCertainlyOneTime(normalized: String, packs: List<LanguagePack>): Boolean =
    finders.getOrPut(packs) { OtpFinder(packs) }.find(normalized, certain = true) != null

/** The one-time code in a message, with Western digits and no spaces, or null. */
fun findOtp(body: String, packs: List<LanguagePack>): String? {
    val code = finders.getOrPut(packs) { OtpFinder(packs) }.find(normalize(body)) ?: return null
    // Matching ignores case, but a code with letters has to be copied as it was written.
    return if (code.all { it.isDigit() }) code else Regex(Regex.escape(code), RegexOption.IGNORE_CASE).find(body)?.value ?: code
}
