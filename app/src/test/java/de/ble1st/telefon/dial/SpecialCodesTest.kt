package de.ble1st.telefon.dial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialCodesTest {
    @Test
    fun secretCode() {
        assertEquals(SpecialCodes.Code.Secret("4636"), SpecialCodes.onInput("*#*#4636#*#*"))
    }

    @Test
    fun incompleteOrMalformedSecretCodeIsIgnored() {
        assertNull(SpecialCodes.onInput("*#*#4636#*#"))
        assertNull(SpecialCodes.onInput("*#*##*#*"))
        assertNull(SpecialCodes.onInput("*#*#46a6#*#*"))
        assertNull(SpecialCodes.onInput("1*#*#4636#*#*"))
    }

    @Test
    fun imei() {
        assertEquals(SpecialCodes.Code.Imei, SpecialCodes.onInput("*#06#"))
        assertNull(SpecialCodes.onInput("*#06"))
    }

    @Test
    fun normalNumbersAreNotSpecial() {
        assertNull(SpecialCodes.onInput("01701234567"))
        assertNull(SpecialCodes.onInput("112"))
    }

    @Test
    fun mmiDetection() {
        assertTrue(SpecialCodes.looksLikeMmi("*100#"))
        assertTrue(SpecialCodes.looksLikeMmi("**21*0301234#"))
        assertTrue(SpecialCodes.looksLikeMmi("#31#"))
        assertFalse(SpecialCodes.looksLikeMmi("#31"))
        assertFalse(SpecialCodes.looksLikeMmi("0301234#"))
        assertFalse(SpecialCodes.looksLikeMmi("*#"))
    }
}
