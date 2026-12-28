package dev.ytosko.smsorted.sorting

private val candidate = Regex("(?<!\\d)(?:\\d{4,8}|\\d{3,4}[ -]\\d{3,4})(?!\\d)")
private val money = "tk|taka|bdt|rs|inr|usd|cad|gbp|eur|euro|euros|dollars?|pounds?|rupees?|টাকা|৳|रुपये|रु|₹|\\$|€|£"
private val moneyBefore = Regex("(?:$money)\\.?\\s*$")
private val moneyAfter = Regex("^\\s*(?:$money)(?![a-z])")
private val referenceBefore = Regex(
    "(?:ending(?: in| with)?|a/c|acct?|account|card|order|invoice|ref|reference|booking|ticket|no|number|" +
        "compte|carte|commande|cuenta|tarjeta|pedido|terminada en|अकाउंट|खाता|खाते|कार्ड|অ্যাকাউন্ট|হিসাব|কার্ড|অর্ডার)" +
        "[\\s.:#*x]*$",
)

internal class OtpFinder(packs: List<LanguagePack>) {
    private val words = Phrases(packs.flatMap { it.otp })
    private val notCodes = Phrases(packs.flatMap { it.notOtp })

    /** The code nearest to a word like "OTP", or null. */
    fun find(normalized: String): String? {
        if (notCodes.matches(normalized)) return null
        val mentions = words.find(normalized).toList()
        if (mentions.isEmpty()) return null
        return candidate.findAll(normalized).filter { isFree(normalized, it) }
            .minByOrNull { found -> mentions.minOf { distance(it, found.range) } + if (looksLikeYear(found.value)) 1000 else 0 }
            ?.value?.filter { it.isDigit() }
    }

    /** Not part of an amount, a date, a phone number or a reference. */
    private fun isFree(text: String, found: MatchResult): Boolean {
        val before = text.substring(0, found.range.first)
        val after = text.substring(found.range.last + 1)
        val split = found.value.any { !it.isDigit() }
        return when {
            before.length > 1 && before.last() in ".,/:-" && before[before.length - 2].isDigit() -> false
            before.endsWith("+") || after.startsWith("%") -> false
            after.length > 1 && after[0] in ".,/:-" && after[1].isDigit() -> false
            split && (Regex("\\d[ -]$").containsMatchIn(before) || Regex("^[ -]\\d").containsMatchIn(after)) -> false
            moneyBefore.containsMatchIn(before) || moneyAfter.containsMatchIn(after) -> false
            else -> !referenceBefore.containsMatchIn(before)
        }
    }

    private fun looksLikeYear(value: String) = value.length == 4 && value.startsWith("20")
    private fun distance(a: IntRange, b: IntRange) = maxOf(0, b.first - a.last, a.first - b.last)
}

private val finders = java.util.concurrent.ConcurrentHashMap<List<LanguagePack>, OtpFinder>()

/** The one-time code in a message, as Western digits with no spaces, or null. */
fun findOtp(body: String, packs: List<LanguagePack>): String? =
    finders.getOrPut(packs) { OtpFinder(packs) }.find(normalize(body))
