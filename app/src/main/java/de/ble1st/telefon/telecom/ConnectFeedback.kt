package de.ble1st.telefon.telecom

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import de.ble1st.telefon.data.TelefonStore
import de.ble1st.telefon.log.TLog

/** „Vibrieren beim Verbinden“: kurzer Impuls, wenn ein ausgehender Anruf angenommen wird (Telefon am Ohr). */
object ConnectFeedback {
    private const val TAG = "ConnectFeedback"
    private const val PULSE_MS = 80L

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun onOutgoingConnected(context: Context, id: String) {
        if (!TelefonStore.prefs.value.vibrateOnConnect) return
        try {
            val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(
                VibrationEffect.createOneShot(PULSE_MS, VibrationEffect.DEFAULT_AMPLITUDE),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_COMMUNICATION_REQUEST),
            )
            TLog.i(TAG, "id=$id verbunden → Vibration")
        } catch (t: Throwable) {
            TLog.w(TAG, "Vibration beim Verbinden fehlgeschlagen", t)
        }
    }
}
