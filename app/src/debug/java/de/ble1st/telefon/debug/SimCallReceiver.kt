package de.ble1st.telefon.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.telecom.Connection
import android.telecom.TelecomManager
import de.ble1st.telefon.dial.EmergencyGuard
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * adb-Steuerung des Simulators (nur Debug, nur mit DUMP – also nur Shell/System):
 *
 *     adb shell am broadcast -a de.ble1st.telefon.debug.SIM_REGISTER -n de.ble1st.telefon/.debug.SimCallReceiver
 *     adb shell am broadcast -a de.ble1st.telefon.debug.SIM_INCOMING -n de.ble1st.telefon/.debug.SimCallReceiver \
 *         [--es number +4930123456] [--es name "Max"] [--es verstat failed|passed] [--ez hidden true]
 *     adb shell am broadcast -a de.ble1st.telefon.debug.SIM_HANGUP -n de.ble1st.telefon/.debug.SimCallReceiver
 *
 * Notrufnummern werden abgewiesen – unter keinen Umständen wird ein Notruf simuliert.
 */
class SimCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REGISTER -> SimConnectionService.register(context)
            ACTION_HANGUP -> SimConnectionService.remoteHangupAll()
            ACTION_INCOMING -> incoming(context, intent)
        }
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    private fun incoming(context: Context, intent: Intent) {
        val hidden = intent.getBooleanExtra("hidden", false)
        val number = CallerTextSanitizer.sanitizeNumber(intent.getStringExtra("number") ?: DEFAULT_NUMBER)
        if (!hidden && (number.count { it.isDigit() } < MIN_DIGITS || EmergencyGuard.isEmergency(context, number))) {
            TLog.w(TAG, "Simulation abgelehnt: ${Redact.number(number)} ist zu kurz oder eine Notrufnummer")
            return
        }
        val verstat = when (intent.getStringExtra("verstat")) {
            "failed" -> Connection.VERIFICATION_STATUS_FAILED
            "passed" -> Connection.VERIFICATION_STATUS_PASSED
            else -> Connection.VERIFICATION_STATUS_NOT_VERIFIED
        }
        val extras = Bundle().apply {
            putString(SimConnectionService.EXTRA_NUMBER, if (hidden) "" else number)
            intent.getStringExtra("name")?.let { putString(SimConnectionService.EXTRA_NAME, it) }
            putInt(SimConnectionService.EXTRA_PRESENTATION, if (hidden) TelecomManager.PRESENTATION_RESTRICTED else TelecomManager.PRESENTATION_ALLOWED)
            putInt(SimConnectionService.EXTRA_VERSTAT, verstat)
        }
        val bundle = Bundle().apply {
            putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, extras)
            if (!hidden) putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, android.net.Uri.fromParts("tel", number, null))
        }
        try {
            context.getSystemService(TelecomManager::class.java).addNewIncomingCall(SimConnectionService.handle(context), bundle)
            TLog.i(TAG, "Simulierten Anruf angefordert: ${if (hidden) "unterdrückt" else Redact.number(number)}, verstat=$verstat")
        } catch (t: Throwable) {
            TLog.e(TAG, "addNewIncomingCall fehlgeschlagen – Konto angemeldet und freigeschaltet?", t)
        }
    }

    private companion object {
        const val TAG = "SimCall"
        const val ACTION_REGISTER = "de.ble1st.telefon.debug.SIM_REGISTER"
        const val ACTION_INCOMING = "de.ble1st.telefon.debug.SIM_INCOMING"
        const val ACTION_HANGUP = "de.ble1st.telefon.debug.SIM_HANGUP"
        const val DEFAULT_NUMBER = "+4930123456"
        const val MIN_DIGITS = 6
    }
}
