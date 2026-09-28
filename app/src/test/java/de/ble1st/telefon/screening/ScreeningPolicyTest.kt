package de.ble1st.telefon.screening

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreeningPolicyTest {
    private fun input(
        number: String = "+491701234567",
        hidden: Boolean = false,
        contact: Boolean? = false,
        spoofed: Boolean = false,
        emergency: Boolean = false,
    ) = ScreeningInput(number, hidden, contact, spoofed, emergency)

    private val strict = ScreeningConfig(
        hidden = RuleAction.REJECT,
        unknown = RuleAction.SILENCE,
        spoofed = RuleAction.REJECT,
        prefixes = listOf(PrefixRule(1, "0900", RuleAction.REJECT)),
    )

    @Test
    fun defaultConfigAllowsEverything() {
        assertEquals(RuleAction.ALLOW, ScreeningPolicy.decide(input(hidden = true, spoofed = true), ScreeningConfig(), "49").action)
    }

    @Test
    fun emergencyContextAlwaysWins() {
        val d = ScreeningPolicy.decide(input(number = "", hidden = true, emergency = true), strict, "49")
        assertEquals(RuleAction.ALLOW, d.action)
    }

    @Test
    fun contactsAreNeverFiltered() {
        assertEquals(RuleAction.ALLOW, ScreeningPolicy.decide(input(contact = true, spoofed = true), strict, "49").action)
    }

    @Test
    fun strongestRuleWins() {
        // unbekannt (stumm) + gefälscht (abweisen) → abweisen
        val d = ScreeningPolicy.decide(input(spoofed = true), strict, "49")
        assertEquals(RuleAction.REJECT, d.action)
        assertTrue(d.reason.contains("gefälscht"))
    }

    @Test
    fun unknownRuleNeedsContactInformation() {
        val onlyUnknown = ScreeningConfig(unknown = RuleAction.REJECT)
        assertEquals(RuleAction.REJECT, ScreeningPolicy.decide(input(contact = false), onlyUnknown, "49").action)
        // Ohne Kontakte-Berechtigung nicht prüfbar → im Zweifel erlauben.
        assertEquals(RuleAction.ALLOW, ScreeningPolicy.decide(input(contact = null), onlyUnknown, "49").action)
    }

    @Test
    fun hiddenNumberRule() {
        val cfg = ScreeningConfig(hidden = RuleAction.SILENCE)
        assertEquals(RuleAction.SILENCE, ScreeningPolicy.decide(input(number = "", hidden = true, contact = null), cfg, "49").action)
    }

    @Test
    fun prefixMatchesAcrossNationalAndInternationalForm() {
        assertTrue(ScreeningPolicy.matchesPrefix("+49900123456", "0900", "49"))
        assertTrue(ScreeningPolicy.matchesPrefix("0049900123456", "0900", "49"))
        assertTrue(ScreeningPolicy.matchesPrefix("0900 123 456", "+49900", "49"))
        assertFalse(ScreeningPolicy.matchesPrefix("+43900123456", "0900", "49"))
        assertFalse(ScreeningPolicy.matchesPrefix("0170900", "0900", "49"))
        assertTrue(ScreeningPolicy.matchesPrefix("+43900123", "+43900", null))
    }

    @Test
    fun prefixRuleIgnoresHiddenNumbers() {
        val cfg = ScreeningConfig(prefixes = listOf(PrefixRule(1, "0900", RuleAction.REJECT)))
        assertEquals(RuleAction.ALLOW, ScreeningPolicy.decide(input(number = "", hidden = true, contact = null), cfg, "49").action)
        assertEquals(RuleAction.REJECT, ScreeningPolicy.decide(input(number = "+49900555", contact = false), cfg, "49").action)
    }

    @Test
    fun prefixValidation() {
        assertTrue(ScreeningPolicy.isValidPrefix("0900"))
        assertTrue(ScreeningPolicy.isValidPrefix("+49 900"))
        assertFalse(ScreeningPolicy.isValidPrefix("0"))
        assertFalse(ScreeningPolicy.isValidPrefix(""))
        assertFalse(ScreeningPolicy.isValidPrefix("12345678901234567"))
    }

    @Test
    fun storedActionFallsBackToAllow() {
        assertEquals(RuleAction.REJECT, RuleAction.fromStored(2))
        assertEquals(RuleAction.ALLOW, RuleAction.fromStored(99))
    }
}
