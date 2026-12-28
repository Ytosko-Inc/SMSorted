package dev.ytosko.smsorted.sorting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpTest {
    private val packs = loadPacks()
    private fun code(text: String) = findOtp(text, packs)

    @Test fun `finds a plain code`() =
        assertEquals("482913", code("482913 is your login code. Do not share it."))

    @Test fun `joins a split code`() {
        assertEquals("482913", code("Your verification code: 482-913"))
        assertEquals("482913", code("Your verification code is 482 913."))
    }

    @Test fun `reads Bangla digits`() = assertEquals("482913", code("আপনার ওটিপি ৪৮২৯১৩"))

    @Test fun `reads Bangla typed in Latin letters`() =
        assertEquals("5527", code("Apnar OTP code 5527. Karo sathe share korben na."))

    @Test fun `reads codes written with a letter prefix`() =
        assertEquals("704186", code("G-704186 is your verification code."))

    @Test fun `a payment amount is not mistaken for the code`() =
        assertEquals("482913", code("482913 is your OTP for a payment of Tk 5,000"))

    @Test fun `a lifetime in minutes is not mistaken for the code`() =
        assertEquals("118204", code("Your code expires in 10 minutes: 118204"))

    @Test fun `ignores money and balances`() =
        assertNull(code("Your account was debited \$40.00. Balance \$2,160.00."))

    @Test fun `ignores order numbers`() = assertNull(code("Your order 482913 has shipped"))

    @Test fun `ignores phone numbers`() = assertNull(code("Call 01555010142 for your code"))

    @Test fun `ignores discount codes`() =
        assertNull(code("Use promo code 2026 for 30% off this weekend"))

    @Test fun `ignores dates`() = assertNull(code("Your security code was changed on 12/05/2026"))
}
