package de.ble1st.telefon.ui.incall

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.theme.TelefonTheme

/**
 * Anruf-Bildschirm. Wird vom [de.ble1st.telefon.telecom.TelefonInCallService] gestartet, liegt in
 * einer eigenen Task (nicht in den Recents) und zeigt sich auch über dem Sperrbildschirm. Beendet
 * sich selbst, sobald kein Anruf mehr existiert.
 */
class InCallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // Kein Vorschaubild mit Anrufer in der Übersicht der letzten Apps.
        setRecentsScreenshotEnabled(false)
        TLog.i(TAG, "onCreate")
        setContent {
            TelefonTheme {
                InCallScreen(onNoCalls = {
                    TLog.i(TAG, "Keine Anrufe mehr – beende Anruf-Bildschirm")
                    finishAndRemoveTask()
                })
            }
        }
    }

    private companion object {
        const val TAG = "InCallActivity"
    }
}
