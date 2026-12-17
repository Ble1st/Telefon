package de.ble1st.telefon.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallerTextSanitizerTest {
    private fun name(s: String) = CallerTextSanitizer.sanitizeName(s)

    @Test
    fun plainNameUnchanged() {
        val r = name("Erika Mustermann")
        assertEquals("Erika Mustermann", r.text)
        assertFalse(r.changed)
        assertFalse(r.mixedConfusableScripts)
    }

    @Test
    fun rightToLeftOverrideIsRemoved() {
        val r = name("Bank\u202Eknab")
        assertEquals("Bankknab", r.text)
        assertEquals(1, r.removedCount)
    }

    @Test
    fun allBidiControlsAndIsolatesAreRemoved() {
        val controls = "\u200E\u200F\u061C\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"
        val r = name("A${controls}B")
        assertEquals("AB", r.text)
        assertEquals(controls.length, r.removedCount)
    }

    @Test
    fun invisibleCharactersAreRemoved() {
        // Nullbreiten-Leerzeichen, Soft-Hyphen, BOM, Wortverbinder, Tag-Zeichen
        val r = name("Pa\u200Bul\u00AD\uFEFF⁠${String(Character.toChars(0xE0041))}")
        assertEquals("Paul", r.text)
        assertEquals(5, r.removedCount)
    }

    @Test
    fun controlCharactersRemovedAndWhitespaceCollapsed() {
        val r = name("  Max\u0007\n\n\tMüller  Jr  ")
        assertEquals("Max Müller Jr", r.text)
        assertEquals(1, r.removedCount)
    }

    @Test
    fun zwjEmojiSequenceSurvives() {
        val family = "👨\u200D👩\u200D👧"
        assertEquals("Familie $family", name("Familie $family").text)
    }

    @Test
    fun nfcNormalization() {
        assertEquals("Müller", name("Müller").text)
    }

    @Test
    fun truncatesByGraphemesWithEllipsis() {
        val r = CallerTextSanitizer.sanitizeName("a".repeat(100), maxGraphemes = 10)
        assertEquals("a".repeat(10) + "…", r.text)
        assertTrue(r.truncated)
    }

    @Test
    fun truncationNeverSplitsAnEmoji() {
        val family = "👨\u200D👩\u200D👧"
        val r = CallerTextSanitizer.sanitizeName(family.repeat(5), maxGraphemes = 2)
        assertEquals(family.repeat(2) + "…", r.text)
    }

    @Test
    fun exactlyMaxIsNotTruncated() {
        val r = CallerTextSanitizer.sanitizeName("abcde", maxGraphemes = 5)
        assertEquals("abcde", r.text)
        assertFalse(r.truncated)
    }

    @Test
    fun cyrillicLookalikeInLatinNameIsFlagged() {
        assertTrue(name("Pаypal").mixedConfusableScripts) // kyrillisches а
        assertTrue(name("Microοsoft").mixedConfusableScripts) // griechisches ο
    }

    @Test
    fun pureCyrillicOrLatinWithCjkIsNotFlagged() {
        assertFalse(name("Анна Иванова").mixedConfusableScripts)
        assertFalse(name("Li 李").mixedConfusableScripts)
    }

    @Test
    fun nullAndEmpty() {
        assertEquals("", CallerTextSanitizer.sanitizeName(null).text)
        assertEquals("", CallerTextSanitizer.sanitizeName("").text)
        assertEquals("", CallerTextSanitizer.sanitizeName("\u202E\u200B").text)
    }

    @Test
    fun numberKeepsDialableCharactersOnly() {
        assertEquals("+491701234567", CallerTextSanitizer.sanitizeNumber("+49 (170) 123-45 67"))
        assertEquals("*100#", CallerTextSanitizer.sanitizeNumber("*100#"))
        assertEquals("0301234,1;2", CallerTextSanitizer.sanitizeNumber("030 1234,1;2"))
    }

    @Test
    fun numberDropsLettersControlsAndInnerPlus() {
        assertEquals("+4930", CallerTextSanitizer.sanitizeNumber("+49\u202E30+abc"))
    }

    @Test
    fun numberWithoutDigitsIsEmpty() {
        assertEquals("", CallerTextSanitizer.sanitizeNumber("Unbekannt"))
        assertEquals("", CallerTextSanitizer.sanitizeNumber("+,;"))
        assertEquals("", CallerTextSanitizer.sanitizeNumber(null))
    }

    @Test
    fun numberIsLengthLimited() {
        assertEquals("1".repeat(32), CallerTextSanitizer.sanitizeNumber("1".repeat(100)))
    }
}
