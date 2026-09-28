package de.ble1st.telefon.dial

import org.junit.Assert.assertEquals
import org.junit.Test

class T9Test {
    private fun match(query: String, name: String, number: String = "") =
        T9.match(query, T9.encodeWords(name), T9.digitsOnly(number))

    @Test
    fun encodesWordsWithUmlautsAndSharpS() {
        assertEquals(listOf("587436", "93477"), T9.encodeWords("Jürgen Weiß"))
        assertEquals(listOf("2352"), T9.encodeWords("Béla"))
        assertEquals(listOf("6275", "2663"), T9.encodeWords("Mark-Anne"))
    }

    @Test
    fun namePrefixOnAnyWord() {
        assertEquals(T9.Match.NAME_PREFIX, match("5367", "Jens"))
        assertEquals(T9.Match.NAME_PREFIX, match("5367", "Hans Jensen"))
        assertEquals(T9.Match.NONE, match("367", "Jens"))
    }

    @Test
    fun initialsOfConsecutiveWords() {
        assertEquals(T9.Match.NAME_INITIALS, match("53", "Jan Eder"))
        assertEquals(T9.Match.NAME_INITIALS, match("69", "Anna Maria Zeller"))
        assertEquals(T9.Match.NONE, match("52", "Jens Eder"))
    }

    @Test
    fun numberContainsDigits() {
        assertEquals(T9.Match.NUMBER, match("1234", "Xaver", "+49 170 1234567"))
        // Eine einzelne Ziffer trifft nur Namen, keine Nummern (sonst trifft „1“ fast alles).
        assertEquals(T9.Match.NONE, match("1", "Anna", "+49 170 1234567"))
    }

    @Test
    fun namesRankBeforeNumbers() {
        assertEquals(T9.Match.NAME_PREFIX, match("92", "Xaver", "0921"))
    }

    @Test
    fun nonDigitQueryMatchesNothing() {
        assertEquals(T9.Match.NONE, match("*1", "Jens", "*123"))
        assertEquals(T9.Match.NONE, match("", "Jens", "123"))
    }
}
