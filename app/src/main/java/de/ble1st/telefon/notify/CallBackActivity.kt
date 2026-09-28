package de.ble1st.telefon.notify

import android.app.Activity
import android.os.Bundle
import de.ble1st.telefon.calllog.CallLogRepository
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * „Zurückrufen“ aus der Benachrichtigung verpasster Anrufe. Unsichtbar und **nicht exportiert**:
 * Nur der eigene, unveränderliche PendingIntent erreicht sie – ein Wähl-Intent von außen kann hier
 * nicht ohne Tippen anrufen. Activity statt Receiver, weil Android 12+ aus Benachrichtigungs-
 * Aktionen keine Activity-Starts über Umwege erlaubt und danach der Anruf-Bildschirm erscheint.
 */
class CallBackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val number = CallerTextSanitizer.sanitizeNumber(intent.getStringExtra(EXTRA_NUMBER))
        TLog.i(TAG, "Rückruf aus Benachrichtigung")
        MissedCallNotifier(this).cancel()
        Thread { CallLogRepository.markMissedRead(applicationContext) }.start()
        if (number.isNotEmpty()) OutgoingCalls.place(this, DialRequest(number))
        finish()
    }

    companion object {
        private const val TAG = "CallBack"
        const val EXTRA_NUMBER = "de.ble1st.telefon.extra.NUMBER"
    }
}
