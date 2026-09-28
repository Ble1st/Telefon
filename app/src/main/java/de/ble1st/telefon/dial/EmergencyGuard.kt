package de.ble1st.telefon.dial

import android.content.Context
import android.telephony.TelephonyManager
import de.ble1st.telefon.log.TLog

/**
 * Notrufnummern erkennen – ausschließlich, um sie **nie** zu behindern: keine SIM-Vorauswahl, keine
 * Rückfrage, keine Sperrregel, keine Sondercode-Auswertung. Die Nummernliste kennt nur das System
 * (SIM, Netz, Land); eine eigene Liste gäbe es falsch.
 *
 * Im Zweifel (Prüfung wirft) gilt eine Nummer als Notruf: Dann entfallen nur Komfortfunktionen,
 * der Anruf selbst geht trotzdem über placeCall.
 */
object EmergencyGuard {
    private const val TAG = "Emergency"

    fun isEmergency(context: Context, number: String): Boolean {
        if (number.isEmpty()) return false
        return try {
            context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number)
        } catch (t: Throwable) {
            TLog.w(TAG, "isEmergencyNumber nicht prüfbar – behandle als Notruf", t)
            true
        }
    }
}
