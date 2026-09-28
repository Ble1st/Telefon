package de.ble1st.telefon.dial

/**
 * Erkennt Sondereingaben auf der Wähltastatur. Reine Funktion, ohne Android testbar.
 *
 * - `*#*#<ziffern>#*#*` → Geheimcode für Hersteller-/Systemmenüs, geht per
 *   `TelephonyManager.sendDialerSpecialCode` an das System (nur als Standard-Dialer erlaubt).
 *   Wird schon beim Tippen ausgelöst, wie in der AOSP-Telefon-App.
 * - `*#06#` → IMEI-Anzeige, ebenfalls beim Tippen.
 * - MMI/USSD (`*100#`, `**21*…#`, `**04*…#` PIN-Wechsel …) → normal über `placeCall`; die
 *   Telefonie des Systems erkennt MMI-Codes im Wählstring selbst und zeigt die Antwort an.
 */
object SpecialCodes {
    sealed interface Code {
        data class Secret(val code: String) : Code
        data object Imei : Code
    }

    private val SECRET = Regex("""^\*#\*#(\d{1,16})#\*#\*$""")

    /** Beim Tippen: sofort auszuführender Code oder null. */
    fun onInput(input: String): Code? {
        if (input == "*#06#") return Code.Imei
        SECRET.matchEntire(input)?.let { return Code.Secret(it.groupValues[1]) }
        return null
    }

    /**
     * Sieht nach MMI/USSD aus (beginnt mit `*` oder `#`, endet mit `#`). Nur für die Anzeige und das
     * Log – gewählt wird trotzdem über placeCall, das System entscheidet.
     */
    fun looksLikeMmi(input: String): Boolean =
        input.length >= 3 && (input.startsWith('*') || input.startsWith('#')) && input.endsWith('#')
}
