package de.ble1st.telefon.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactTest {
    @Test
    fun internationalNumberKeepsCountryCodeAndLastTwoDigits() {
        assertEquals("+49••••••••23", Redact.number("+49 170 1234523"))
    }

    @Test
    fun doubleZeroPrefixKeepsCountryCode() {
        // 14 Ziffern: 4 sichtbar (0049) + 8 maskiert + 2 sichtbar
        assertEquals("0049••••••••23", Redact.number("0049 1701234523"))
    }

    @Test
    fun nationalNumberKeepsLeadingZeroOnly() {
        assertEquals("0••••••••45", Redact.number("0170/123 4545"))
    }

    @Test
    fun shortAndServiceNumbersStayVisible() {
        assertEquals("112", Redact.number("112"))
        assertEquals("*100#", Redact.number("*100#"))
        assertEquals("*#06#", Redact.number("*#06#"))
        assertEquals("11833", Redact.number("11833"))
    }

    @Test
    fun nullAndEmpty() {
        assertEquals("null", Redact.number(null))
        assertEquals("\"\"", Redact.number(""))
    }

    @Test
    fun noDigitsInTheMiddleSurvive() {
        val raw = "+491701234567"
        val masked = Redact.number(raw)
        assertFalse(masked.contains("7012345"))
        assertEquals(raw.length, masked.length)
    }

    @Test
    fun nameIsHashedStableWithinSessionAndHidesText() {
        val a = Redact.name("Erika Mustermann")
        assertEquals(a, Redact.name("Erika Mustermann"))
        assertNotEquals(a, Redact.name("Max Mustermann"))
        assertTrue(a.startsWith("N[16]#"))
        assertFalse(a.contains("Erika"))
    }

    @Test
    fun nameCountsCodePointsNotChars() {
        assertTrue(Redact.name("😀a").startsWith("N[2]#"))
    }

    @Test
    fun telUriIsMasked() {
        // 13 Ziffern: 2 + 9 maskiert + 2
        assertEquals("tel:+49•••••••••89", Redact.uri("tel:+4930123456789"))
        assertEquals("tel:112", Redact.uri("tel:112"))
    }

    @Test
    fun sipUriMasksUserKeepsHost() {
        assertEquals("sip:+49•••••••••89@pbx.example", Redact.uri("sip:+4930123456789@pbx.example;transport=tls"))
        assertTrue(Redact.uri("sip:erika@pbx.example").matches(Regex("""sip:N\[5]#[0-9a-f]{4}@pbx\.example""")))
    }

    @Test
    fun freeTextMasksNumbersAndUris() {
        val out = Redact.freeText("Anruf von +49 170 1234567 über tel:030123456 beendet")
        assertFalse(out.contains("1234567"))
        assertFalse(out.contains("030123456"))
        assertTrue(out.contains("Anruf von +49"))
        assertTrue(out.contains("tel:0"))
    }

    @Test
    fun freeTextLeavesDiagnosticNumbersAlone() {
        val line = "pid=12345 tid=23456 epoch=1727521234567 dauer=00:01:23 größe=8388608 Bytes api=36 mono=0.123456"
        assertEquals(line, Redact.freeText(line))
    }

    @Test
    fun freeTextMasksNationalNumberWithSeparators() {
        val out = Redact.freeText("Nummer (030) 123-4567 gewählt")
        assertFalse(out.contains("123-4567"))
        assertFalse(out.contains("1234567"))
    }

    @Test
    fun freeTextKeepsShortPrefixedNumbers() {
        assertEquals("Notruf 0112 und +112", Redact.freeText("Notruf 0112 und +112"))
    }
}
