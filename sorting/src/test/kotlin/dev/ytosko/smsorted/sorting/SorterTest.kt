package dev.ytosko.smsorted.sorting

import dev.ytosko.smsorted.sorting.Label.*
import org.junit.Assert.*
import org.junit.Test

class SorterTest {
    private val sorter = Sorter(loadPacks())
    private fun label(from: String, text: String, saved: Boolean = false) =
        sorter.label(Incoming(from, text, saved))

    @Test fun `one bank sending transactions and codes gets both labels right`() {
        assertEquals(BANK, label("MYBANK", "Your account was credited \$1,200.00"))
        assertEquals(BANK, label("MYBANK", "Your account was debited \$40.00"))
        assertEquals(OTP, label("MYBANK", "482913 is your login code"))
    }

    @Test fun `other everyday business messages`() {
        assertEquals(BILL, label("POWERCO", "Your bill of \$61.80 is due January 5."))
        assertEquals(DELIVERY, label("PARCEL", "Your parcel is arriving today, 2 to 5 PM."))
        assertEquals(PROMO, label("72451", "Winter sale: 40% off until Sunday."))
    }

    @Test fun `Bangla business messages`() {
        assertEquals(BANK, label("MYBANK", "আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা ডেবিট হয়েছে। ব্যালেন্স ১২০০ টাকা"))
        assertEquals(PROMO, label("SHOP", "নতুন বছর উপলক্ষে ৩০% পর্যন্ত ছাড়!"))
        assertEquals(DELIVERY, label("PARCEL", "আপনার পার্সেল আজ ডেলিভারি করা হবে"))
    }

    @Test fun `India promotional suffix means promo`() =
        assertEquals(PROMO, label("VM-MYSHOP-P", "New arrivals are here"))

    @Test fun `unsure means no label`() =
        assertNull(label("CLINIC", "Your appointment is confirmed for January 4 at 10:30 AM."))

    @Test fun `saved contacts never get built-in labels`() =
        assertNull(label("+15550100142", "the gate code is 4821", saved = true))

    @Test fun `fake bank from an ordinary number is suspicious and gets no Bank label`() {
        val m = Incoming("+15550100187", "Your bank account is locked. Verify now: http://example.test", false)
        assertTrue(sorter.suspicious(m))
        assertNull(sorter.label(m))
    }

    @Test fun `asking for a code is suspicious`() =
        assertTrue(sorter.suspicious(Incoming("+15550100187", "I sent you an OTP by mistake, please send me the code", false)))

    @Test fun `real bank, contacts and small talk are not suspicious`() {
        assertFalse(sorter.suspicious(Incoming("MYBANK", "Your bank account was debited \$40.00", false)))
        assertFalse(sorter.suspicious(Incoming("+15550100142", "Your bank account is locked, verify now, haha", true)))
        assertFalse(sorter.suspicious(Incoming("+15550100142", "I'm at the bank, back in 10", false)))
    }

    @Test fun `people talking about offers are not businesses`() {
        for (text in listOf("Got 10% off at the shop", "Huge sale at the mall, wanna go? https://example.test", "El tren sale a las 5 https://example.test"))
            assertFalse(text, sorter.readsAsBusiness(Incoming("+15550100142", text, false)))
    }

    @Test fun `asking for a door code is not a scam`() =
        assertFalse(sorter.suspicious(Incoming("+15550100142", "Dime el código del portal", false)))

    @Test fun `a Spanish train is not an English sale`() =
        assertNull(label("TREN", "Su tren sale de la vía 4 a las 17:20"))

    @Test fun `reads as business`() {
        assertTrue(sorter.readsAsBusiness(Incoming("+15550100142", "Winter sale: 40% off. Reply STOP to opt out", false)))
        assertFalse(sorter.readsAsBusiness(Incoming("+15550100142", "Hi, is this still your number?", false)))
        assertFalse(sorter.readsAsBusiness(Incoming("+15550100142", "Hello, I'm outside with your parcel", false)))
    }

    @Test fun `small sellers, hosts and family with codes are not businesses`() {
        for (text in listOf(
            "Hi, your order is ready, 25 left to pay",
            "Their customer service is awful",
            "The otp is 739204, type it fast",
            "Your access code for the flat is 4821, see you Friday",
            "Zoom at 6, passcode 482913",
            "Your appointment is at 3 tomorrow, don't forget",
        )) assertFalse(text, sorter.readsAsBusiness(Incoming("+15550100142", text, false)))
    }

    @Test fun `a one-time code from an ordinary number is still a code`() =
        assertEquals(OTP, label("+15550100900", "482913 is your verification code. It expires in 10 minutes."))

    @Test fun `a code that a person could have sent just as well gets no label`() =
        assertNull(label("+15550100903", "Your Hearthly code is 660193. Don't share it with anyone."))

    @Test fun `telling someone not to share a code is not asking for it`() =
        assertFalse(sorter.suspicious(Incoming("+15550100142", "Please don't share your OTP with him", false)))
}
