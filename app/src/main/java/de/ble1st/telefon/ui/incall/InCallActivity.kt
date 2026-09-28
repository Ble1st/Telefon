package de.ble1st.telefon.ui.incall

import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.BuildConfig
import java.util.function.Consumer
import kotlinx.coroutines.flow.MutableStateFlow
import de.ble1st.telefon.data.TelefonStore
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.telecom.CallEndpoint
import android.telecom.TelecomManager
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.CallDirection
import de.ble1st.telefon.telecom.CallRepository
import de.ble1st.telefon.telecom.CallState
import de.ble1st.telefon.ui.theme.TelefonTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Anruf-Bildschirm. Liegt in einer eigenen Task (nicht in den Recents), zeigt sich über dem
 * Sperrbildschirm und beendet sich, wenn kein Anruf mehr existiert (nach kurzer Anzeige des Grundes).
 *
 * Härtung: Overlays anderer Apps werden ausgeblendet (`setHideOverlayWindows`) und Berührungen durch
 * ein verdeckendes Fenster verworfen (`filterTouchesWhenObscured`) – kein Tapjacking auf „Annehmen“.
 */
class InCallActivity : ComponentActivity() {
    private var proximityLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // Kein Vorschaubild mit Anrufer in der Übersicht der letzten Apps.
        setRecentsScreenshotEnabled(false)
        if (BuildConfig.SECURE_WINDOW) {
            // Suite-Muster: nur im Release – Anrufer und Nummer nicht in Screenshots/Aufnahmen.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        window.setHideOverlayWindows(true)
        window.decorView.filterTouchesWhenObscured = true
        TLog.i(TAG, "onCreate action=${intent?.action}")
        if (savedInstanceState == null) handleAction(intent)
        setContent {
            TelefonTheme {
                val recorded by screenRecorded.collectAsStateWithLifecycle()
                InCallScreen(screenRecorded = recorded, onFinished = {
                    TLog.i(TAG, "Keine Anrufe mehr – beende Anruf-Bildschirm")
                    finishAndRemoveTask()
                })
            }
        }
        watchProximity()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        TLog.i(TAG, "onNewIntent action=${intent.action}")
        handleAction(intent)
    }

    /** Android 15: meldet, ob dieses Fenster gerade aufgezeichnet wird (Hinweis im Anrufbildschirm). */
    private val screenRecorded = MutableStateFlow(false)
    private val recordingCallback = Consumer<Int> { state ->
        val visible = state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
        if (screenRecorded.value != visible) TLog.w(TAG, "Bildschirmaufnahme: ${if (visible) "läuft – Hinweis an" else "beendet"}")
        screenRecorded.value = visible
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            val initial = windowManager.addScreenRecordingCallback(mainExecutor, recordingCallback)
            recordingCallback.accept(initial)
        }.onFailure { TLog.w(TAG, "Aufnahme-Erkennung nicht verfügbar", it) }
    }

    override fun onStop() {
        runCatching { windowManager.removeScreenRecordingCallback(recordingCallback) }
        super.onStop()
    }

    override fun onDestroy() {
        releaseProximity("onDestroy")
        super.onDestroy()
    }

    /** Lautstärketasten während des Klingelns: nur stummschalten, nicht die Lautstärke ändern. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val ringing = CallRepository.calls.value.any { it.state == CallState.RINGING && it.direction == CallDirection.INCOMING }
        if (ringing && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            silenceRinger()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @SuppressLint("MissingPermission") // Standard-Dialer darf silenceRinger ohne MODIFY_PHONE_STATE
    private fun silenceRinger() {
        TLog.i(TAG, "Lautstärketaste beim Klingeln → silenceRinger")
        runCatching { getSystemService(TelecomManager::class.java).silenceRinger() }
            .onFailure { TLog.e(TAG, "silenceRinger fehlgeschlagen", it) }
    }

    private fun handleAction(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_CALL_ID)
        when (intent?.action) {
            ACTION_ANSWER -> {
                TLog.i(TAG, "Annehmen aus der Benachrichtigung, id=$id")
                if (id != null) CallRepository.answer(id)
            }
            else -> Unit
        }
    }

    /**
     * Näherungssensor: Bildschirm aus, solange telefoniert wird und der Ton über die Hörmuschel
     * läuft (Ohr am Display). Bei Lautsprecher/Headset/Bluetooth bleibt der Bildschirm an.
     */
    private fun watchProximity() {
        val power = getSystemService(PowerManager::class.java)
        if (!power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            TLog.w(TAG, "Näherungssensor-WakeLock wird nicht unterstützt")
            return
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(CallRepository.calls, CallRepository.audio, TelefonStore.prefs) { calls, audio, prefs ->
                    if (!prefs.proximity) return@combine false
                    val talking = calls.any { it.state in PROXIMITY_STATES }
                    val current = audio.current
                    val earpiece = current == null || current.endpointType == CallEndpoint.TYPE_EARPIECE
                    talking && earpiece
                }.collect { want ->
                    if (want) acquireProximity(power) else releaseProximity("kein Hörmuschel-Gespräch oder abgeschaltet")
                }
            }
            releaseProximity("Activity gestoppt")
        }
    }

    private fun acquireProximity(power: PowerManager) {
        if (proximityLock?.isHeld == true) return
        proximityLock = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "telefon:proximity").apply {
            setReferenceCounted(false)
            acquire(MAX_PROXIMITY_MS)
        }
        TLog.i(TAG, "Näherungssensor aktiv")
    }

    private fun releaseProximity(reason: String) {
        val lock = proximityLock ?: return
        if (lock.isHeld) {
            // Bildschirm erst wieder an, wenn das Ohr weg ist – nicht mitten im Satz aufleuchten.
            lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            TLog.i(TAG, "Näherungssensor frei ($reason)")
        }
        proximityLock = null
    }

    companion object {
        private const val TAG = "InCallActivity"
        const val ACTION_SHOW = "de.ble1st.telefon.action.SHOW_CALL"
        const val ACTION_ANSWER = "de.ble1st.telefon.action.ANSWER"
        const val EXTRA_CALL_ID = "de.ble1st.telefon.extra.CALL_ID"
        private const val MAX_PROXIMITY_MS = 4L * 60 * 60 * 1000
        private val PROXIMITY_STATES = setOf(CallState.DIALING, CallState.CONNECTING, CallState.ACTIVE)
    }
}
