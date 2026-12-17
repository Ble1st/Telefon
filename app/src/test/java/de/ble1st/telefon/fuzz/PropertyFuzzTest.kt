package de.ble1st.telefon.fuzz

import de.ble1st.telefon.blocked.BlocklistFile
import de.ble1st.telefon.dial.DialIntentParser
import de.ble1st.telefon.dial.SpecialCodes
import de.ble1st.telefon.dial.T9
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.screening.PrefixRule
import de.ble1st.telefon.screening.RuleAction
import de.ble1st.telefon.screening.ScreeningConfig
import de.ble1st.telefon.screening.ScreeningInput
import de.ble1st.telefon.screening.ScreeningPolicy
import de.ble1st.telefon.security.CallerTextSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.BreakIterator
import kotlin.random.Random

/**
 * Eigenschafts-/Fuzz-Tests (Phase 8) für alles, was fremde Daten verarbeitet: Wähl-Intents,
 * Anrufer-Texte, Log-Schwärzung, Sperrlisten-Import, Filterlogik. Feste Seeds, damit ein Fehlschlag
 * reproduzierbar ist; die Eingaben mischen Ziffern, Wählzeichen, Bidi-/Steuer-/unsichtbare
 * Zeichen, einzelne Surrogates, Emoji und kyrillische Homoglyphen.
 */
class PropertyFuzzTest {
    private val iterations = 3_000

    private val alphabet: List<String> = buildList {
        addAll(("0123456789").map { it.toString() })
        addAll(listOf("+", "*", "#", ",", ";", " ", "-", "/", "(", ")", ".", "=", ":", "@", "%", "\n", "\t", "\r"))
        addAll(listOf("a", "Z", "ä", "ß", "é", "а", "о", "Ω", "中"))
        addAll(listOf("\u202E", "\u202A", "\u2066", "\u200E", "\u200B", "\u00AD", "\uFEFF", "\u200D", "\u0000", "\u001B", "\u0007"))
        addAll(listOf("😀", "👨\u200D👩", "\uD800", "\uDC00", "󠁁", ""))
        addAll(listOf("tel:", "sip:", "voicemail:", "00", "+49", "0900", "*#*#", "#*#*", "*#06#"))
    }

    private fun Random.text(maxParts: Int = 40): String = buildString {
        repeat(nextInt(0, maxParts)) { append(alphabet[nextInt(alphabet.size)]) }
    }

    private fun graphemes(s: String): Int {
        val it = BreakIterator.getCharacterInstance().apply { setText(s) }
        var n = 0
        while (it.next() != BreakIterator.DONE) n++
        return n
    }

    private val bidiAndInvisible = setOf(0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069, 0x200E, 0x200F, 0x061C, 0x200B, 0x00AD, 0xFEFF)

    @Test
    fun sanitizeNameNeverLetsControlOrBidiThrough() {
        val r = Random(81)
        repeat(iterations) {
            val input = r.text(120)
            val max = r.nextInt(1, 80)
            val out = CallerTextSanitizer.sanitizeName(input, max)
            val cps = out.text.codePoints().toArray()
            assertTrue("Bidi/unsichtbar in ${cps.toList()}", cps.none { it in bidiAndInvisible })
            assertTrue("Steuerzeichen", cps.none { Character.getType(it) == Character.CONTROL.toInt() })
            assertTrue("Surrogat/privat", cps.none { Character.getType(it) == Character.SURROGATE.toInt() || Character.getType(it) == Character.PRIVATE_USE.toInt() })
            assertTrue("zu lang: ${graphemes(out.text)} > $max+1", graphemes(out.text) <= max + 1)
            assertEquals(out.text.trim(), out.text)
            if (!out.truncated) assertEquals(out.text, CallerTextSanitizer.sanitizeName(out.text, max).text)
        }
    }

    @Test
    fun sanitizeNumberYieldsOnlyDialableCharacters() {
        val r = Random(82)
        val allowed = Regex("""^\+?[0-9*#,;]*$""")
        repeat(iterations) {
            val out = CallerTextSanitizer.sanitizeNumber(r.text(80))
            assertTrue("unerlaubt: $out", allowed.matches(out))
            assertTrue(out.count { it.isDigit() } <= 32)
            assertTrue(out.isEmpty() || out.any { it.isDigit() || it == '*' || it == '#' })
            assertEquals(out, CallerTextSanitizer.sanitizeNumber(out))
        }
    }

    @Test
    fun redactNumberShowsAtMostSixDigitsOfLongNumbers() {
        val r = Random(83)
        repeat(iterations) {
            val input = r.text(60)
            val out = Redact.number(input)
            if (input.count { it.isDigit() } > Redact.SHORT_NUMBER_DIGITS) {
                assertTrue("zu viele Ziffern sichtbar: $out", out.count { it.isDigit() } <= 6)
                assertTrue("Fremdzeichen in $out", out.all { it.isDigit() || it in "•+*#" })
            }
        }
    }

    @Test
    fun freeTextHidesEmbeddedPhoneNumbers() {
        val r = Random(84)
        repeat(iterations) {
            val digits = (1..r.nextInt(8, 12)).map { r.nextInt(10) }.joinToString("")
            val number = listOf("+49$digits", "0$digits", "0049$digits", "tel:+49$digits").random(r)
            val line = "${r.text(6).filter { !it.isDigit() && it != '+' }} Anruf $number fertig"
            val out = Redact.freeText(line)
            assertFalse("Nummer im Klartext: $out", out.contains(digits))
        }
    }

    @Test
    fun dialIntentParserOnlyAcceptsKnownActionsAndSchemes() {
        val r = Random(85)
        val actions = listOf(DialIntentParser.ACTION_DIAL, DialIntentParser.ACTION_VIEW, DialIntentParser.ACTION_CALL_BUTTON, "android.intent.action.CALL", null, "x")
        val schemes = listOf("tel", "TEL", "voicemail", "sip", "http", "content", null, "")
        repeat(iterations) {
            val action = actions.random(r)
            val scheme = schemes.random(r)
            val result = DialIntentParser.parse(action, scheme, r.text(60))
            when {
                action !in listOf(DialIntentParser.ACTION_DIAL, DialIntentParser.ACTION_VIEW, DialIntentParser.ACTION_CALL_BUTTON) -> assertNull(result)
                action != DialIntentParser.ACTION_CALL_BUTTON && scheme != null && scheme.lowercase() !in setOf("tel", "voicemail") -> assertNull(result)
            }
            if (result != null) {
                assertEquals(result.number, CallerTextSanitizer.sanitizeNumber(result.number))
                if (result.voicemail) assertEquals("", result.number)
            }
        }
    }

    @Test
    fun blocklistImportIsBoundedAndClean() {
        val r = Random(86)
        repeat(500) {
            val text = (0 until r.nextInt(0, 60)).joinToString("\n") { r.text(20) }
            val parsed = BlocklistFile.parse(text)
            assertTrue(parsed.numbers.size <= BlocklistFile.MAX_ENTRIES)
            assertEquals(parsed.numbers.size, parsed.numbers.toSet().size)
            parsed.numbers.forEach { assertTrue("nicht sperrbar: $it", BlocklistFile.isBlockable(it)) }
            assertEquals(parsed.numbers, BlocklistFile.parse(BlocklistFile.format(parsed.numbers)).numbers)
        }
    }

    @Test
    fun screeningNeverFiltersEmergencyContextOrContacts() {
        val r = Random(87)
        val actions = RuleAction.entries
        repeat(iterations) {
            val config = ScreeningConfig(
                hidden = actions.random(r), unknown = actions.random(r), spoofed = actions.random(r),
                prefixes = (0 until r.nextInt(0, 4)).map { PrefixRule(it.toLong(), r.text(6), actions.random(r)) },
            )
            val input = ScreeningInput(
                number = r.text(20),
                numberHidden = r.nextBoolean(),
                isContact = listOf(true, false, null).random(r),
                verificationFailed = r.nextBoolean(),
                emergencyContext = r.nextInt(4) == 0,
            )
            val decision = ScreeningPolicy.decide(input, config, listOf("49", "43", null, "").random(r))
            if (input.emergencyContext || input.isContact == true) assertEquals(RuleAction.ALLOW, decision.action)
            if (!config.anyActive) assertEquals(RuleAction.ALLOW, decision.action)
        }
    }

    @Test
    fun codesAndT9SurviveGarbage() {
        val r = Random(88)
        repeat(iterations) {
            val input = r.text(30)
            when (val code = SpecialCodes.onInput(input)) {
                is SpecialCodes.Code.Secret -> assertTrue(code.code.all { it.isDigit() } && code.code.length in 1..16)
                SpecialCodes.Code.Imei -> assertEquals("*#06#", input)
                null -> Unit
            }
            SpecialCodes.looksLikeMmi(input)
            val words = T9.encodeWords(input)
            T9.match(r.text(8).filter { it.isDigit() }, words, T9.digitsOnly(r.text(20)))
        }
    }
}
