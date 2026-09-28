package de.ble1st.telefon.dial

import de.ble1st.telefon.security.CallerTextSanitizer

/** Was ein fremder Wähl-Intent von uns will: Wähltastatur öffnen, ggf. mit Nummer bzw. Mailbox. */
data class DialRequest(val number: String, val voicemail: Boolean = false)

/**
 * Wertet DIAL/VIEW/CALL_BUTTON-Intents anderer Apps aus. Die Daten sind fremd: Es gilt nur das Schema
 * `tel:` bzw. `voicemail:`, die Nummer läuft durch [CallerTextSanitizer.sanitizeNumber]. Ein Intent
 * startet **nie** direkt einen Anruf – er füllt höchstens die Wähltastatur vor, gewählt wird erst
 * nach deinem Tippen (Schutz gegen Apps/Webseiten, die heimlich Mehrwertnummern anrufen lassen).
 *
 * Reine Funktion auf Strings (Action, Schema, schemeSpecificPart), damit sie ohne Android testbar ist.
 */
object DialIntentParser {
    const val ACTION_DIAL = "android.intent.action.DIAL"
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_CALL_BUTTON = "android.intent.action.CALL_BUTTON"

    fun parse(action: String?, scheme: String?, schemeSpecificPart: String?): DialRequest? {
        return when (action) {
            ACTION_CALL_BUTTON -> DialRequest("")
            ACTION_DIAL, ACTION_VIEW -> when (scheme?.lowercase()) {
                null -> if (action == ACTION_DIAL) DialRequest("") else null
                "tel" -> DialRequest(CallerTextSanitizer.sanitizeNumber(stripParameters(schemeSpecificPart)))
                "voicemail" -> DialRequest("", voicemail = true)
                else -> null
            }
            else -> null
        }
    }

    /** RFC 3966: `tel:+49301234;phone-context=…` – Parameter nach `;` gehören nicht zur Nummer. */
    private fun stripParameters(ssp: String?): String? {
        if (ssp == null) return null
        // Nur echte RFC-3966-Parameter (name=wert) abschneiden; ein ";" als Wartezeichen (DTMF) bleibt.
        val idx = ssp.indexOf(';')
        if (idx < 0) return ssp
        val rest = ssp.substring(idx + 1)
        return if ('=' in rest.substringBefore(';')) ssp.substring(0, idx) else ssp
    }
}
