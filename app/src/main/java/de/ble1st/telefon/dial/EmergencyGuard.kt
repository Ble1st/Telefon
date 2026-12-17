package de.ble1st.telefon.dial

import android.content.Context
import android.provider.CallLog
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

    /** Nach einem eigenen Notruf so lange jeden Anruf durchlassen (Rückruf der Leitstelle). */
    const val EMERGENCY_CALLBACK_WINDOW_MS = 60L * 60 * 1000

    /**
     * Wurde in den letzten [EMERGENCY_CALLBACK_WINDOW_MS] eine Notrufnummer angerufen? Grundlage ist
     * die Anrufliste (`TelecomManager.isInEmergencyCall` ist nicht öffentlich). Blockierend (IO).
     * Im Zweifel (Anrufliste nicht lesbar) `false` – die Regeln greifen dann nur, wenn eingerichtet.
     */
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun recentEmergencyCall(context: Context): Boolean {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        val since = System.currentTimeMillis() - EMERGENCY_CALLBACK_WINDOW_MS
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?",
                arrayOf(CallLog.Calls.OUTGOING_TYPE.toString(), since.toString()), null,
            )?.use { c ->
                var found = false
                while (!found && c.moveToNext()) found = isEmergency(context, c.getString(0).orEmpty())
                found
            } ?: false
        } catch (t: Throwable) {
            TLog.w(TAG, "Anrufliste für Notruf-Rückruf nicht lesbar", t)
            false
        }
    }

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
