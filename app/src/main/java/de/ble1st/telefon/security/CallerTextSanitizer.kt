package de.ble1st.telefon.security

import java.text.BreakIterator
import java.text.Normalizer

/**
 * Bereinigt Anrufer-Texte, bevor sie angezeigt werden. Anzeigename, CNAP-Name und Rufnummer kommen
 * aus dem Netz bzw. vom Anrufer und sind nicht vertrauenswürdig; auch Kontaktnamen können aus einem
 * synchronisierten Fremdkonto stammen.
 *
 * Abgewehrt wird vor allem:
 * - **Bidi-Spoofing**: Steuerzeichen wie U+202E (RIGHT-TO-LEFT OVERRIDE) drehen die Darstellung um,
 *   aus "Bank\u202Eknab" wird optisch etwas anderes, als dasteht. Alle Bidi-Steuerzeichen fliegen raus.
 * - **Unsichtbare Zeichen**: Nullbreiten-Leerzeichen, Soft-Hyphen, Tag-Zeichen, BOM – Text, der
 *   gleich aussieht, aber anders ist.
 * - **Überlänge**: begrenzt auf [maxGraphemes] sichtbare Zeichen, damit kein Name die Oberfläche
 *   sprengt oder Knöpfe verdrängt.
 * - **Homoglyphen**: werden nicht verändert (das würde echte Namen zerstören), aber gemeldet, wenn
 *   Latein mit Kyrillisch oder Griechisch gemischt ist ("Pаypal" mit kyrillischem а). Die
 *   Oberfläche kann dann warnen.
 *
 * Reine Funktion ohne Android-Abhängigkeit, damit sie vollständig per Unit-Test abgedeckt ist.
 */
object CallerTextSanitizer {
    const val DEFAULT_MAX_GRAPHEMES = 64
    private const val ELLIPSIS = "…"

    data class Result(
        val text: String,
        /** Anzahl entfernter Steuer-, Bidi- und unsichtbarer Zeichen. */
        val removedCount: Int,
        val truncated: Boolean,
        /** Latein gemischt mit Kyrillisch/Griechisch – möglicher Homoglyphen-Trick. */
        val mixedConfusableScripts: Boolean,
    ) {
        val changed: Boolean get() = removedCount > 0 || truncated
    }

    fun sanitizeName(input: CharSequence?, maxGraphemes: Int = DEFAULT_MAX_GRAPHEMES): Result {
        if (input.isNullOrEmpty()) return Result("", 0, truncated = false, mixedConfusableScripts = false)
        val normalized = Normalizer.normalize(input, Normalizer.Form.NFC)

        var removed = 0
        val kept = StringBuilder(normalized.length)
        var lastWasSpace = false
        var i = 0
        while (i < normalized.length) {
            val cp = normalized.codePointAt(i)
            i += Character.charCount(cp)
            when {
                isForbidden(cp) -> removed++
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> {
                    // Jede Art von Leerraum (auch Zeilenumbruch, geschütztes Leerzeichen) wird zu
                    // genau einem normalen Leerzeichen – keine mehrzeiligen Namen.
                    if (!lastWasSpace && kept.isNotEmpty()) kept.append(' ')
                    lastWasSpace = true
                }
                else -> {
                    kept.appendCodePoint(cp)
                    lastWasSpace = false
                }
            }
        }
        val collapsed = kept.toString().trimEnd()
        val (text, truncated) = truncateGraphemes(collapsed, maxGraphemes)
        return Result(text, removed, truncated, hasMixedConfusableScripts(text))
    }

    /**
     * Rufnummer für die Anzeige: nur Ziffern, ein führendes `+` und die Wählzeichen `* # , ;`.
     * Alles andere (Buchstaben, Steuerzeichen, Leerzeichen) fällt weg. Liefert `""`, wenn nichts
     * Wählbares übrig bleibt (z. B. unterdrückte Nummer).
     */
    fun sanitizeNumber(input: CharSequence?, maxDigits: Int = 32): String {
        if (input.isNullOrEmpty()) return ""
        val out = StringBuilder()
        var digits = 0
        for (c in input) {
            when {
                c in '0'..'9' -> {
                    if (digits >= maxDigits) break
                    out.append(c)
                    digits++
                }
                c == '+' && out.isEmpty() -> out.append(c)
                c == '*' || c == '#' || c == ',' || c == ';' -> out.append(c)
            }
        }
        return if (out.any { it.isDigit() || it == '*' || it == '#' }) out.toString() else ""
    }

    private fun isForbidden(cp: Int): Boolean {
        if (cp in BIDI_CONTROLS) return true
        if (cp in 0xE0000..0xE007F) return true // Tag-Zeichen (unsichtbar)
        return when (Character.getType(cp).toByte()) {
            Character.CONTROL -> !Character.isWhitespace(cp) // \n, \t → werden oben zu Leerzeichen
            Character.FORMAT -> cp != ZWJ // ZWJ bleibt: nötig für Emoji-Sequenzen, dreht nichts um
            Character.PRIVATE_USE, Character.SURROGATE, Character.UNASSIGNED -> true
            else -> false
        }
    }

    private fun truncateGraphemes(text: String, max: Int): Pair<String, Boolean> {
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        var count = 0
        var end = it.first()
        while (true) {
            val next = it.next()
            if (next == BreakIterator.DONE) return text to false
            count++
            if (count > max) break
            end = next
        }
        return (text.substring(0, end).trimEnd() + ELLIPSIS) to true
    }

    private fun hasMixedConfusableScripts(text: String): Boolean {
        var latin = false
        var confusable = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            when (Character.UnicodeScript.of(cp)) {
                Character.UnicodeScript.LATIN -> latin = true
                Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK -> confusable = true
                else -> Unit
            }
        }
        return latin && confusable
    }

    private const val ZWJ = 0x200D

    /** LRM/RLM/ALM, Embeddings/Overrides (U+202A–202E), Isolates (U+2066–2069). */
    private val BIDI_CONTROLS = setOf(
        0x200E, 0x200F, 0x061C,
        0x202A, 0x202B, 0x202C, 0x202D, 0x202E,
        0x2066, 0x2067, 0x2068, 0x2069,
    )
}
