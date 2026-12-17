package de.ble1st.telefon.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import de.ble1st.telefon.calllog.CallLogRepository
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Telecom schickt `ACTION_SHOW_MISSED_CALLS_NOTIFICATION` an die Standard-Telefon-App (nach einem
 * verpassten Anruf und nach dem Neustart). Der Empfänger ist exportiert und ohne Berechtigung
 * geschützt – deshalb wird aus dem Intent **nur die Anzahl fürs Log** gelesen. Angezeigt wird, was
 * die eigene Abfrage der Anrufliste ergibt; ein gefälschter Broadcast löst höchstens eine
 * Aktualisierung aus.
 */
class MissedCallReceiver : BroadcastReceiver() {
    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val claimed = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, -1)
        TLog.i(TAG, "SHOW_MISSED_CALLS_NOTIFICATION (Telecom meldet $claimed)")
        val pending = goAsync()
        scope.launch {
            try {
                var missed = CallLogRepository.loadNewMissed(context)
                if (missed.isEmpty() && claimed > 0) {
                    // Eintrag evtl. noch nicht geschrieben (herstellerabhängig) – einmal nachfassen.
                    TLog.i(TAG, "Anrufliste noch ohne neuen verpassten Anruf – frage in ${RETRY_MS} ms erneut")
                    delay(RETRY_MS)
                    missed = CallLogRepository.loadNewMissed(context)
                }
                if (claimed >= 0 && missed.size != claimed) TLog.w(TAG, "Telecom meldet $claimed, Anrufliste hat ${missed.size} neue verpasste")
                MissedCallNotifier(context).show(missed)
            } catch (t: Throwable) {
                TLog.e(TAG, "Verpasste Anrufe nicht verarbeitet", t)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "MissedReceiver"
        const val RETRY_MS = 1_500L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
