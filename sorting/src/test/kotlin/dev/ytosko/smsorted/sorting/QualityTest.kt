package dev.ytosko.smsorted.sorting

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Invented messages only. Each line is a kind, a sender (left out for people and scams) and the text.
 * A code can be written as OTP:482913 to also check that exactly that number is found.
 */
class QualityTest {
    private data class Case(val kind: String, val message: Incoming, val language: String, val code: String?)

    private val packs = loadPacks()
    private val sorter = Sorter(packs)
    private val cases = listOf("en", "bn", "es", "fr", "hi").flatMap { language ->
        javaClass.getResource("/quality/$language.txt")!!.readText().lines().filter { it.isNotBlank() }.map { line ->
            val kind = line.substringBefore('|').substringBefore(':')
            val code = line.substringBefore('|').substringAfter(':', "").ifEmpty { null }
            val rest = line.substringAfter('|').trim()
            val fromPerson = kind == "P" || kind == "SCAM"
            val sender = if (fromPerson) "+15550100142" else rest.substringBefore('|')
            Case(kind, Incoming(sender, if (fromPerson) rest else rest.substringAfter('|'), false), language, code)
        }
    }

    private fun section(m: Incoming) =
        decideSection(SectionInput(null, senderType(m.address), false, emptyList(), sorter.readsAsBusiness(m))).section

    private fun assertRate(what: String, wanted: Double, all: List<Case>, ok: (Case) -> Boolean) {
        val wrong = all.filterNot(ok)
        val rate = 1 - wrong.size.toDouble() / all.size
        val report = "$what: ${"%.1f".format(rate * 100)}% of ${all.size}\n" +
            wrong.joinToString("\n") { "  ${it.language} ${it.kind} got ${sorter.label(it.message)}: ${it.message.body}" }
        println(report)
        assertTrue(report, rate >= wanted)
    }

    @Test fun `personal messages never land in Business`() =
        assertRate("Personal stays personal", 1.0, cases.filter { it.kind == "P" }) { section(it.message) == Section.PERSONAL }

    @Test fun `people are not accused of being scammers`() =
        assertRate("People not flagged", 0.99, cases.filter { it.kind == "P" }) { !sorter.suspicious(it.message) }

    @Test fun `codes are recognized in every language`() = cases.filter { it.kind == "OTP" }.groupBy { it.language }
        .forEach { (language, all) -> assertRate("Codes $language", 0.98, all) { sorter.label(it.message) == Label.OTP } }

    @Test fun `the right number is found`() =
        assertRate("Right code", 1.0, cases.filter { it.code != null }) { findOtp(it.message.body, packs) == it.code }

    @Test fun `scams are flagged`() =
        assertRate("Scams flagged", 0.9, cases.filter { it.kind == "SCAM" }) { sorter.suspicious(it.message) }

    @Test fun `business labels are right`() {
        for (label in Label.entries - Label.OTP)
            assertRate("$label", 0.9, cases.filter { it.kind == label.name }) { sorter.label(it.message) == label }
    }

    @Test fun `messages without a clear kind get no label`() =
        assertRate("No label", 0.9, cases.filter { it.kind == "NONE" }) { sorter.label(it.message) == null }

    @Test fun `only real codes may ever be deleted`() =
        assertRate("Safe deletion", 1.0, cases.filter { it.kind != "OTP" }) {
            !maySafelyDelete(it.message, sorter.label(it.message), section(it.message), false, sorter.suspicious(it.message), packs)
        }
}
