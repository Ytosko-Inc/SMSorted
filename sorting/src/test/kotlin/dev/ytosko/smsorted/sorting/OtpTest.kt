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

    @Test fun `a helpline is not a code`() {
        assertNull(code("Never share your OTP or PIN. Helpline 16000"))
        assertNull(code("We never ask for your OTP. Call (800) 555-0142"))
        assertNull(code("Got an OTP you did not ask for? Text REPORT to 72451"))
    }

    @Test fun `a code with letters is found whole and as written`() {
        assertEquals("AB1234", code("Your verification code is AB1234"))
        assertEquals("K7P-4QX", code("Your login code: K7P-4QX"))
        assertEquals("A7K2P9", code("A7K2P9 is your verification code"))
    }

    @Test fun `ignores years in dates`() =
        assertNull(code("Your security code was changed in December 2026"))

    @Test fun `a verification number is a code`() = assertEquals("482913", code("Your verification number: 482913"))

    @Test fun `codes people need later are not one-time codes`() {
        for (text in listOf(
            "Your reservation is confirmed. Confirmation code 35128",
            "Join the meeting at 6 PM, passcode 482913",
            "Your parcel is in locker 12. Open it with code 7306",
            "Out for delivery. Share OTP 3391 with the delivery agent",
        )) assertNull(text, code(text))
    }
}
