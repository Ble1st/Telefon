package de.ble1st.telefon.blocked

import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * Textformat für Import/Export der Sperrliste: eine Nummer pro Zeile, `#` leitet einen Kommentar
 * ein. Die Datei kommt über den Dateiauswahldialog von irgendwoher und ist nicht
 * vertrauenswürdig: Größe und Zeilenzahl sind begrenzt, jede Zeile läuft durch den Sanitizer.
 * Reine Funktionen ohne Android-Abhängigkeit (Unit-Test).
 */
object BlocklistFile {
    const val MAX_BYTES = 256 * 1024
    const val MAX_ENTRIES = 5_000
    private const val MIN_DIGITS = 3

    data class Parsed(val numbers: List<String>, val invalidLines: Int, val truncated: Boolean)

    fun parse(text: String): Parsed {
        val numbers = LinkedHashSet<String>()
        var invalid = 0
        var truncated = false
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (numbers.size >= MAX_ENTRIES) {
                truncated = true
                break
            }
            val number = CallerTextSanitizer.sanitizeNumber(line)
            // Zeilen mit Buchstaben o. Ä. nicht still zu einer anderen Nummer zusammenschrumpfen lassen.
            val plausible = line.all { it.isDigit() || it in " +-/()." }
            if (plausible && isBlockable(number)) numbers += number else invalid++
        }
        return Parsed(numbers.toList(), invalid, truncated)
    }

    fun format(numbers: List<String>): String = buildString {
        append("# Telefon – Sperrliste, eine Nummer pro Zeile\n")
        numbers.forEach { append(it).append('\n') }
    }

    /** Sperrbar sind nur echte Rufnummern: Ziffern mit optionalem `+`, keine Dienstcodes. */
    fun isBlockable(number: String): Boolean {
        if (number.isEmpty()) return false
        val digits = number.removePrefix("+")
        return digits.length >= MIN_DIGITS && digits.all { it.isDigit() }
    }
}
