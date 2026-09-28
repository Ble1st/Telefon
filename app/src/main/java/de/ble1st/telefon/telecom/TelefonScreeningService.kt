package de.ble1st.telefon.telecom

import android.telecom.Call
import android.telecom.CallScreeningService
import de.ble1st.telefon.log.TLog

/**
 * Anruf-Filter (ROLE_CALL_SCREENING). Phase 1: lässt jeden Anruf durch und protokolliert nur, was
 * das System zur Prüfung vorlegt (unbekannte Nummern, STIR/SHAKEN-Ergebnis). Die Regeln kommen in
 * Phase 6. Telecom wartet nur kurz auf die Antwort – deshalb wird im finally in jedem Fall geantwortet.
 */
class TelefonScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        try {
            TLog.i(TAG, "onScreenCall: ${CallDescriber.details(callDetails)}")
        } catch (t: Throwable) {
            TLog.e(TAG, "Beschreiben des Anrufs fehlgeschlagen", t)
        } finally {
            try {
                respondToCall(callDetails, CallResponse.Builder().build())
                TLog.i(TAG, "Antwort: durchlassen (Phase 1, noch keine Regeln)")
            } catch (t: Throwable) {
                TLog.e(TAG, "respondToCall fehlgeschlagen", t)
            }
        }
    }

    private companion object {
        const val TAG = "Screening"
    }
}
