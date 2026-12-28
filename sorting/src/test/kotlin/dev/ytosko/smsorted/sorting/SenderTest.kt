package dev.ytosko.smsorted.sorting

import dev.ytosko.smsorted.sorting.SenderType.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SenderTest {
    @Test fun `ordinary numbers are phones`() {
        assertEquals(PHONE, senderType("+1 555 010 0142"))
        assertEquals(PHONE, senderType("01555010142"))
        assertEquals(PHONE, senderType("+15550100142"))
    }

    @Test fun `short codes and names are recognized`() {
        assertEquals(SHORT_CODE, senderType("72451"))
        assertEquals(NAME, senderType("MYBANK"))
        assertEquals(NAME, senderType("VM-MYBANK-S"))
    }

    @Test fun `emergency numbers count as phones so they stay in Personal`() {
        assertEquals(PHONE, senderType("911"))
        assertEquals(PHONE, senderType("112"))
    }

    @Test fun `email senders count as names`() = assertEquals(NAME, senderType("news@shop.test"))

    @Test fun `India suffix is read only from sender names`() {
        assertEquals('P', indiaSuffix("VM-MYSHOP-P"))
        assertEquals('S', indiaSuffix("VM-MYBANK-S"))
        assertNull(indiaSuffix("MYBANK"))
        assertNull(indiaSuffix("VM-MYBANK-X"))
        assertNull(indiaSuffix("+15550100142"))
    }
}
