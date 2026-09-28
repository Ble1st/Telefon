package de.ble1st.telefon.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.CallRepository
import de.ble1st.telefon.ui.incall.InCallActivity

/**
 * Ablehnen/Auflegen aus der Benachrichtigung. Nicht exportiert, nur Ziel eigener PendingIntents.
 * „Annehmen“ geht bewusst an die Activity statt hierher: Aus einem Receiver darf seit Android 12
 * keine Activity mehr gestartet werden (Notification-Trampolin), der Anruf-Bildschirm soll aber
 * nach dem Annehmen erscheinen.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(InCallActivity.EXTRA_CALL_ID)
        TLog.i(TAG, "Aktion ${intent.action} für id=$id")
        if (id == null) return
        when (intent.action) {
            ACTION_DECLINE -> CallRepository.reject(id)
            ACTION_HANGUP -> CallRepository.disconnect(id)
            else -> TLog.w(TAG, "Unbekannte Aktion ${intent.action}")
        }
    }

    companion object {
        private const val TAG = "NotifAction"
        const val ACTION_DECLINE = "de.ble1st.telefon.action.DECLINE"
        const val ACTION_HANGUP = "de.ble1st.telefon.action.HANGUP"
    }
}
