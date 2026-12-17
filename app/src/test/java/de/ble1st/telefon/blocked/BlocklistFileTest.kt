package de.ble1st.telefon.blocked

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistFileTest {
    @Test
    fun parsesNumbersCommentsAndDuplicates() {
        val p = BlocklistFile.parse("# Kopf\n+49 170 1234567\n\n0900-123456 # Abzocke\n+491701234567\n")
        assertEquals(listOf("+491701234567", "0900123456"), p.numbers)
        assertEquals(0, p.invalidLines)
        assertFalse(p.truncated)
    }

    @Test
    fun rejectsLettersCodesAndTooShort() {
        val p = BlocklistFile.parse("Hallo 0170\n*#06#\n12\n\u202E0170123\n")
        assertTrue(p.numbers.isEmpty())
        assertEquals(4, p.invalidLines)
    }

    @Test
    fun limitsEntries() {
        val text = (1..BlocklistFile.MAX_ENTRIES + 10).joinToString("\n") { "0170$it" }
        val p = BlocklistFile.parse(text)
        assertEquals(BlocklistFile.MAX_ENTRIES, p.numbers.size)
        assertTrue(p.truncated)
    }

    @Test
    fun formatRoundTrips() {
        val numbers = listOf("+491701234567", "0900123456")
        assertEquals(numbers, BlocklistFile.parse(BlocklistFile.format(numbers)).numbers)
    }
}
