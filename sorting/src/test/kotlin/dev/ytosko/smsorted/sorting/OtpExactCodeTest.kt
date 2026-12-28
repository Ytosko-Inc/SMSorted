package dev.ytosko.smsorted.sorting

import org.junit.Assert.assertEquals
import org.junit.Test

/** Codes that sit next to amounts, dates, phone numbers, references and card endings. Each line is the code, or none, and the text. */
class OtpExactCodeTest {
    private val packs = loadPacks()

    @Test fun `the exact code is found among other numbers`() {
        val lines = javaClass.getResource("/quality/en-codes.txt")!!.readText().lines().filter { it.isNotBlank() }
        val wrong = lines.mapNotNull { line ->
            val wanted = line.substringBefore('|').takeIf { it != "none" }
            val found = findOtp(line.substringAfter('|'), packs)
            if (found == wanted) null else "wanted $wanted, found $found: ${line.substringAfter('|')}"
        }
        println("Exact codes: ${wrong.size} wrong of ${lines.size}\n" + wrong.joinToString("\n"))
        assertEquals("", wrong.joinToString("\n"))
    }
}
