package dev.ytosko.smsorted.sorting

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupTest {
    private val packs = loadPacks()
    private fun may(
        text: String, saved: Boolean = false, label: Label? = Label.OTP, section: Section = Section.BUSINESS,
        userLabelled: Boolean = false, suspicious: Boolean = false, from: String = "MYBANK",
    ) = maySafelyDelete(Incoming(from, text, saved), label, section, userLabelled, suspicious, packs)

    @Test fun `a used code may go`() = assertTrue(may("482913 is your login code"))
    @Test fun `a code that mentions a payment may go`() =
        assertTrue(may("482913 is your OTP for a payment of Tk 5,000"))
    @Test fun `contacts are never touched`() = assertFalse(may("the gate code is 4821", saved = true, from = "+15550100142"))
    @Test fun `Personal is never touched`() = assertFalse(may("the gate code is 4821", section = Section.PERSONAL, from = "+15550100142"))
    @Test fun `messages the user labelled are kept`() = assertFalse(may("482913 is your login code", userLabelled = true))
    @Test fun `suspected scams are kept`() = assertFalse(may("482913 is your login code", suspicious = true))
    @Test fun `other labels are kept`() = assertFalse(may("Your account was debited", label = Label.BANK))
    @Test fun `completed transactions are kept`() =
        assertFalse(may("Your account was debited \$40.00. Security code 482913 was used."))
    @Test fun `codes from ordinary phone numbers are kept, since a person may be passing one on`() =
        assertFalse(may("482913 is your login code", from = "+15550100142"))
    @Test fun `a label without a findable code is kept`() = assertFalse(may("Your code is on its way"))
}
