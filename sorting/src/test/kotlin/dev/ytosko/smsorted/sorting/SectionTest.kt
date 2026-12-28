package dev.ytosko.smsorted.sorting

import dev.ytosko.smsorted.sorting.Section.*
import dev.ytosko.smsorted.sorting.SenderType.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SectionTest {
    private fun decide(
        type: SenderType, choice: Section? = null, saved: Boolean = false,
        replies: List<String> = emptyList(), business: Boolean = false,
    ) = decideSection(SectionInput(choice, type, saved, replies, business))

    @Test fun `the user's choice always wins`() {
        assertEquals(SectionResult(PERSONAL, false), decide(NAME, choice = PERSONAL))
        assertEquals(SectionResult(BUSINESS, false), decide(PHONE, choice = BUSINESS, saved = true))
    }

    @Test fun `names and short codes are business even after a reply`() {
        assertEquals(SectionResult(BUSINESS, false), decide(NAME, replies = listOf("Yes please")))
        assertEquals(SectionResult(BUSINESS, false), decide(SHORT_CODE, replies = listOf("STOP")))
    }

    @Test fun `contacts and people replied to are personal`() {
        assertEquals(SectionResult(PERSONAL, false), decide(PHONE, saved = true, business = true))
        assertEquals(SectionResult(PERSONAL, false), decide(PHONE, replies = listOf("On my way"), business = true))
    }

    @Test fun `opting out is not a real reply`() {
        for (word in listOf("STOP", "stop", " Stop. ", "UNSUBSCRIBE", "HELP"))
            assertEquals(SectionResult(BUSINESS, false), decide(PHONE, replies = listOf(word), business = true))
    }

    @Test fun `unknown numbers stay visible in Personal`() =
        assertEquals(SectionResult(PERSONAL, true), decide(PHONE))

    @Test fun `an ordinary number that only sends marketing is business`() =
        assertEquals(SectionResult(BUSINESS, false), decide(PHONE, business = true))
}
