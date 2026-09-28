package de.ble1st.telefon.screening

/** Was eine Regel mit einem Anruf macht. [ALLOW] heißt: Regel ist aus. */
enum class RuleAction(val severity: Int) {
    ALLOW(0), SILENCE(1), REJECT(2);

    companion object {
        fun fromStored(value: Int): RuleAction = entries.firstOrNull { it.ordinal == value } ?: ALLOW
    }
}

data class PrefixRule(val id: Long, val prefix: String, val action: RuleAction)

data class ScreeningConfig(
    val hidden: RuleAction = RuleAction.ALLOW,
    val unknown: RuleAction = RuleAction.ALLOW,
    val spoofed: RuleAction = RuleAction.ALLOW,
    val prefixes: List<PrefixRule> = emptyList(),
) {
    val anyActive: Boolean get() = hidden != RuleAction.ALLOW || unknown != RuleAction.ALLOW || spoofed != RuleAction.ALLOW || prefixes.isNotEmpty()
}

/**
 * Was über einen eingehenden Anruf bekannt ist.
 * @param isContact null = nicht prüfbar (ohne Kontakte-Berechtigung) → Regel „unbekannt“ greift nicht.
 * @param emergencyContext Notrufnummer oder kürzlich selbst einen Notruf gewählt (Rückruf der Leitstelle).
 */
data class ScreeningInput(
    val number: String,
    val numberHidden: Boolean,
    val isContact: Boolean?,
    val verificationFailed: Boolean,
    val emergencyContext: Boolean,
)

data class Decision(val action: RuleAction, val reason: String)

/**
 * Entscheidung des Anruf-Filters. Grundsätze:
 * - **Notruf-Kontext gewinnt immer** (erlauben), Kontakte werden nie gefiltert.
 * - Im Zweifel erlauben: fehlende Information schaltet eine Regel ab, statt Anrufe zu verlieren.
 * - Greifen mehrere Regeln, gewinnt die strengste.
 */
object ScreeningPolicy {
    fun decide(input: ScreeningInput, config: ScreeningConfig, countryCode: String?): Decision {
        if (input.emergencyContext) return Decision(RuleAction.ALLOW, "Notruf-Kontext – nie filtern")
        if (input.isContact == true) return Decision(RuleAction.ALLOW, "Kontakt")
        val hits = buildList {
            if (input.numberHidden && config.hidden != RuleAction.ALLOW) add(config.hidden to "unterdrückte Nummer")
            if (input.isContact == false && config.unknown != RuleAction.ALLOW) add(config.unknown to "unbekannte Nummer")
            if (input.verificationFailed && config.spoofed != RuleAction.ALLOW) add(config.spoofed to "Nummer möglicherweise gefälscht")
            if (!input.numberHidden) {
                config.prefixes.filter { matchesPrefix(input.number, it.prefix, countryCode) }
                    .forEach { add(it.action to "Vorwahl-Regel #${it.id}") }
            }
        }.filter { it.first != RuleAction.ALLOW }
        val strongest = hits.maxByOrNull { it.first.severity } ?: return Decision(RuleAction.ALLOW, "keine Regel greift")
        return Decision(strongest.first, hits.joinToString { it.second })
    }

    /**
     * Beginnt [number] mit [prefix]? Beide werden auf Ziffern (+ führendes `+`) gebracht; mit
     * [countryCode] (z. B. "49") gelten `+49…`, `0049…` und `0…` als gleich – „0900“ trifft also
     * auch `+49900…`.
     */
    fun matchesPrefix(number: String, prefix: String, countryCode: String?): Boolean {
        val n = national(normalize(number), countryCode)
        val p = national(normalize(prefix), countryCode)
        return p.length >= 2 && n.startsWith(p)
    }

    /** Gültige Vorwahl für eine Regel: 2–16 Ziffern, optional mit führendem `+`. */
    fun isValidPrefix(prefix: String): Boolean = Regex("""^\+?\d{2,16}$""").matches(normalize(prefix))

    fun normalize(s: String): String {
        val trimmed = s.trim()
        val digits = trimmed.filter { it.isDigit() }
        return if (trimmed.startsWith("+")) "+$digits" else digits
    }

    private fun national(n: String, countryCode: String?): String {
        if (countryCode.isNullOrEmpty()) return n
        return when {
            n.startsWith("+$countryCode") -> "0" + n.removePrefix("+$countryCode")
            n.startsWith("00$countryCode") -> "0" + n.removePrefix("00$countryCode")
            else -> n
        }
    }
}
