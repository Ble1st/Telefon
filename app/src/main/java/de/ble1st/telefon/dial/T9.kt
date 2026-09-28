package de.ble1st.telefon.dial

import java.text.Normalizer

/**
 * T9-Suche: Die getippten Ziffern treffen Namen (Buchstaben der Tastatur) oder Nummern. Reine
 * Funktion auf Strings, ohne Android testbar.
 *
 * Namen treffen, wenn die Ziffernfolge am Anfang eines Wortes beginnt („5367“ → „Jens“, „Hans
 * Jensen“) oder die Anfangsbuchstaben aufeinanderfolgender Wörter trifft („53“ → „Jan Eder“).
 * Nummern treffen, wenn die Ziffern darin zusammenhängend vorkommen.
 */
object T9 {
    private val KEYS = mapOf(
        '2' to "abc", '3' to "def", '4' to "ghi", '5' to "jkl",
        '6' to "mno", '7' to "pqrs", '8' to "tuv", '9' to "wxyz",
    )
    private val LETTER_TO_DIGIT: Map<Char, Char> = buildMap {
        KEYS.forEach { (digit, letters) -> letters.forEach { put(it, digit) } }
    }
    private val DIACRITICS = Regex("\\p{Mn}+")

    enum class Match { NONE, NUMBER, NAME_INITIALS, NAME_PREFIX }

    /** Name → Ziffernfolge pro Wort, z. B. "Jürgen Weiß" → ["58743", "9347"]. */
    fun encodeWords(name: String): List<String> {
        val folded = Normalizer.normalize(name.lowercase().replace("ß", "ss"), Normalizer.Form.NFD).replace(DIACRITICS, "")
        return folded.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { word ->
            buildString { word.forEach { c -> append(if (c.isDigit()) c else LETTER_TO_DIGIT[c] ?: '1') } }
        }
    }

    /** Nur Ziffern einer Rufnummer, für den Nummern-Treffer. */
    fun digitsOnly(number: String): String = number.filter { it.isDigit() }

    /**
     * Wie gut [query] (nur Ziffern) zum Eintrag passt. Namens-Präfix vor Initialen vor Nummer –
     * so stehen beim Tippen von „53“ „Jens“ vor irgendeiner Nummer mit „53“ darin.
     */
    fun match(query: String, nameWords: List<String>, numberDigits: String): Match {
        if (query.isEmpty() || query.any { !it.isDigit() }) return Match.NONE
        if (nameWords.any { it.startsWith(query) }) return Match.NAME_PREFIX
        if (matchesInitials(query, nameWords)) return Match.NAME_INITIALS
        if (query.length >= 2 && numberDigits.contains(query)) return Match.NUMBER
        return Match.NONE
    }

    /** Jede Ziffer ist der Anfangsbuchstabe eines aufeinanderfolgenden Wortes ab irgendeinem Wort. */
    private fun matchesInitials(query: String, words: List<String>): Boolean {
        if (query.length < 2 || words.size < query.length) return false
        val initials = words.joinToString("") { it.first().toString() }
        return initials.contains(query)
    }
}
