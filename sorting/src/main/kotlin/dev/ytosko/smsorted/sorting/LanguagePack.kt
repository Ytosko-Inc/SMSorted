package dev.ytosko.smsorted.sorting

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Words that give a message away, for one language. In a phrase, `~` stands for up to three words
 * and a trailing `*` for any word ending. A leading `^` means within the first three words.
 * A final `#` means a number comes right after. Accents and case are ignored.
 */
@Serializable
data class LanguagePack(
    val language: String,
    val otp: List<String>,
    val notOtp: List<String>,
    val bank: List<String>,
    val bill: List<String>,
    val delivery: List<String>,
    val promo: List<String>,
    /** Signs that a message was written by a business, whoever sent it. */
    val business: List<String>,
    /** Records of money that has already moved. These are never cleaned up. */
    val completed: List<String>,
    /** What scammers pretend to be about, and how they rush people. */
    val claims: List<String>,
    val urgent: List<String>,
    val asksForCode: List<String>,
    /** Words for a code that people use too, so they count only when a business name or short code sent them. */
    val weakOtp: List<String> = emptyList(),
    /** Words that also fit member numbers, card PINs and the like: enough to show a code, never enough to delete it. */
    val vagueOtp: List<String> = emptyList(),
    /** Signs that a person wrote it, which keep an ordinary number out of Business. */
    val person: List<String> = emptyList(),
    /** "Don't share your ...": the opposite of asking for a code. */
    val refuses: List<String> = emptyList(),
    /** Someone warning about a scam rather than running one. */
    val warnsOfScam: List<String> = emptyList(),
    /** Each scam is a few groups of phrases. It is a match when every group has a phrase in the message. */
    val scams: List<List<List<String>>> = emptyList(),

    // The rest decide only whether a code may be deleted. See Cleanup.kt. There, a hyphen between letters counts as a space.
    /** Words that clearly name a login, verification or payment code. */
    val clearOtp: List<String> = emptyList(),
    /** "Do not share this", "if you did not request it": warnings that come with login codes. */
    val secrecy: List<String> = emptyList(),
    /** "For", "at". A code that says what or where it is for has to name one of [purposes], unless it states a short validity. */
    val purposeWords: List<String> = emptyList(),
    /** Paying, signing in and the like. */
    val purposes: List<String> = emptyList(),
    /** Words that say how long a code works, such as "expires". They count only close to a number of minutes or seconds. */
    val validity: List<String> = emptyList(),
    val minutes: List<String> = emptyList(),
    val hours: List<String> = emptyList(),
    /** Short words for days and longer that count only right after a number, such as "7 din". The rest are in [later]. */
    val days: List<String> = emptyList(),
    /** Month names, which count only next to a day number. */
    val months: List<String> = emptyList(),
    /** Any sign that a code is needed later, or shown or told to someone. One is enough to keep the message. */
    val later: List<String> = emptyList(),
    /** Phrases that contain a word from [later] but do not mean it. */
    val harmless: List<String> = emptyList(),
)

private val languages = listOf("en", "bn", "es", "fr", "hi")
private val packs: List<LanguagePack> by lazy {
    languages.map { code ->
        val stream = checkNotNull(LanguagePack::class.java.getResourceAsStream("/packs/$code.json")) { "Missing pack $code" }
        Json.decodeFromString<LanguagePack>(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }
}

fun loadPacks(): List<LanguagePack> = packs

/** One form for comparing: lower case, no Latin accents, Western digits. */
internal fun normalize(text: String): String {
    val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).filterNot { it in '\u0300'..'\u036f' }
    return Normalizer.normalize(decomposed, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        .map { if (it.isDigit()) '0' + Character.digit(it, 10) else if (it == '’') '\'' else it }
        .joinToString("")
}

/** All the phrases of one kind, across languages, as a single pattern. */
internal class Phrases(phrases: List<String>) {
    private val regex = Regex(if (phrases.isEmpty()) "(?!)" else phrases.joinToString("|") { pattern(normalize(it)) })
    fun find(normalized: String): Sequence<IntRange> = regex.findAll(normalized).map { it.range }
    fun matches(normalized: String): Boolean = regex.containsMatchIn(normalized)
    fun removeFrom(normalized: String): String = regex.replace(normalized, " ")

    private fun pattern(phrase: String): String {
        val open = phrase.endsWith("*")
        val early = phrase.startsWith("^")
        val body = phrase.removeSuffix("*").removePrefix("^")
        val middle = body.split(" ~ ").joinToString("(?:\\s+\\S+){0,3}?\\s+") { part ->
            part.split(" ").joinToString("\\s+") { if (it == "#") "(?=\\d)" else Regex.escape(it) }
        }
        val before = if (body.first().isLetterOrDigit()) "(?<![\\p{L}\\p{M}\\p{N}])" else ""
        // Bangla and Hindi join endings to the word, so only Latin words need a clean end.
        val after = if (!open && body.last() in 'a'..'z') "(?![\\p{L}\\p{M}\\p{N}])" else ""
        return (if (early) "^\\W*(?:\\S+\\s+){0,2}" else "") + before + middle + after
    }
}
