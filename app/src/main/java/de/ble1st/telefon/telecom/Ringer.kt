package de.ble1st.telefon.telecom

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.net.toUri
import de.ble1st.telefon.contacts.ContactLookup
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Eigener Klingelton (Manifest: IN_CALL_SERVICE_RINGING) – Telecom klingelt dann nicht mehr selbst.
 * Die Entscheidung „klingeln, nur vibrieren oder still“ steht vollständig im Log ([Decision.reason]).
 *
 * Reihenfolge der Prüfung:
 * 1. Anruf-Filter verlangt Stille (`EXTRA_SILENT_RINGING_REQUESTED`) → still.
 * 2. Bitte nicht stören: Telecoms Urteil (`EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB`, nur mit
 *    READ_CONTACTS vorhanden); sonst `matchesCallFilter` (Worker-Thread, Zeitlimit); ohne
 *    Kontakte-Berechtigung: bei aktivem DND vorsichtshalber still.
 * 3. Klingelmodus (lautlos/vibrieren/normal), Klingellautstärke, „Beim Klingeln vibrieren“.
 * 4. Klingelton: Kontakt-Klingelton → Standard-Klingelton.
 *
 * Klingelt ein zweiter Anruf, während schon telefoniert wird, gibt es statt des Klingeltons den
 * Anklopfton im Hörer.
 */
class Ringer(private val context: Context, private val scope: CoroutineScope) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val main = Handler(Looper.getMainLooper())

    private var ringingId: String? = null
    private var silencedId: String? = null
    private var decisionJob: Job? = null
    private var ringtone: Ringtone? = null
    private var vibrating = false
    private var waitingTone: ToneGenerator? = null
    private val waitingLoop = object : Runnable {
        override fun run() {
            waitingTone?.startTone(ToneGenerator.TONE_SUP_CALL_WAITING, 800)
            main.postDelayed(this, CALL_WAITING_INTERVAL_MS)
        }
    }

    data class Decision(val sound: Uri?, val vibrate: Boolean, val reason: String)

    /** Bei jeder Änderung der Anrufliste (Main-Thread). */
    fun onCalls(calls: List<CallUi>) {
        val ringing = calls.firstOrNull { it.state == CallState.RINGING && it.direction == CallDirection.INCOMING }
        if (ringing == null) {
            if (ringingId != null) stop("kein klingelnder Anruf mehr")
            silencedId = null
            return
        }
        if (ringing.id == ringingId || ringing.id == silencedId) return
        stop("neuer klingelnder Anruf")
        ringingId = ringing.id
        val busy = calls.any { it.id != ringing.id && (it.state == CallState.ACTIVE || it.state == CallState.HOLDING || it.state == CallState.DIALING) }
        if (busy) startCallWaiting(ringing) else startRinging(ringing)
    }

    /** Lautstärke-/Ein-Taste (onSilenceRinger) oder Stummschalten aus der Oberfläche. */
    fun silence(reason: String) {
        val id = ringingId ?: return
        stop("stummgeschaltet: $reason")
        silencedId = id
    }

    fun release() = stop("Ringer freigegeben")

    private fun startRinging(call: CallUi) {
        decisionJob = scope.launch {
            val decision = withContext(Dispatchers.IO) { decide(call) }
            if (ringingId != call.id) {
                TLog.d(TAG, "Entscheidung verworfen, Anruf klingelt nicht mehr (id=${call.id})")
                return@launch
            }
            TLog.i(TAG, "Klingel-Entscheidung id=${call.id}: Ton=${decision.sound != null} Vibration=${decision.vibrate} – ${decision.reason}")
            decision.sound?.let(::playRingtone)
            if (decision.vibrate) startVibration()
        }
    }

    private suspend fun decide(call: CallUi): Decision {
        if (call.silentRingingRequested) return Decision(null, false, "Anruf-Filter verlangt Stille")
        dndVerdict(call)?.let { return Decision(null, false, it) }

        val vibrateSetting = Settings.System.getInt(context.contentResolver, VIBRATE_WHEN_RINGING, 1) == 1
        return when (val mode = audio.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> Decision(null, false, "Klingelmodus lautlos")
            AudioManager.RINGER_MODE_VIBRATE -> Decision(null, true, "Klingelmodus vibrieren")
            else -> {
                val volume = audio.getStreamVolume(AudioManager.STREAM_RING)
                if (volume == 0) return Decision(null, vibrateSetting, "Klingellautstärke 0 (Modus $mode)")
                val uri = ContactLookup.customRingtone(context, call.number)
                    ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)
                val source = if (uri == null) "kein Klingelton eingestellt" else "Lautstärke $volume, Vibration=$vibrateSetting"
                Decision(uri, vibrateSetting, "Klingelmodus normal, $source")
            }
        }
    }

    /** null = klingeln erlaubt, sonst Begründung für Stille. */
    private suspend fun dndVerdict(call: CallUi): String? {
        when (call.suppressedByDnd) {
            true -> return "Bitte nicht stören (Urteil von Telecom)"
            false -> return null
            null -> Unit
        }
        val filter = notifications.currentInterruptionFilter
        if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) return null
        if (!ContactLookup.canRead(context)) {
            return "Bitte nicht stören aktiv (Filter $filter), ohne Kontakte-Berechtigung nicht auswertbar → still"
        }
        val uri = (call.handleUri ?: "tel:").toUri()
        val allowed = withTimeoutOrNull(DND_CHECK_TIMEOUT_MS) {
            scope.async(Dispatchers.IO) { notifications.matchesCallFilter(uri) }.await()
        }
        return when (allowed) {
            true -> null.also { TLog.i(TAG, "Bitte nicht stören aktiv, Anrufer ist ausgenommen (matchesCallFilter)") }
            false -> "Bitte nicht stören (matchesCallFilter)"
            null -> "Bitte nicht stören aktiv, matchesCallFilter nach ${DND_CHECK_TIMEOUT_MS} ms ohne Antwort → still"
        }
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    private fun playRingtone(uri: Uri) {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val tone = RingtoneManager.getRingtone(context, uri)
            ?: RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        if (tone == null) {
            TLog.w(TAG, "Kein Klingelton abspielbar (auch der Standard nicht)")
            return
        }
        try {
            tone.audioAttributes = attributes
            tone.isLooping = true
            tone.play()
            ringtone = tone
            TLog.i(TAG, "Klingelton läuft (${tone.getTitle(context)})")
        } catch (t: Throwable) {
            TLog.e(TAG, "Klingelton konnte nicht gestartet werden", t)
        }
    }

    private fun startVibration() {
        if (!vibrator.hasVibrator()) {
            TLog.d(TAG, "Gerät ohne Vibrationsmotor")
            return
        }
        vibrator.vibrate(
            VibrationEffect.createWaveform(VIBRATION_PATTERN, 0),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE),
        )
        vibrating = true
        TLog.d(TAG, "Vibration läuft")
    }

    private fun startCallWaiting(call: CallUi) {
        TLog.i(TAG, "Anklopfen id=${call.id}: Anklopfton statt Klingelton")
        try {
            waitingTone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 80)
            main.post(waitingLoop)
        } catch (t: Throwable) {
            TLog.e(TAG, "Anklopfton nicht verfügbar", t)
        }
    }

    private fun stop(reason: String) {
        decisionJob?.cancel()
        decisionJob = null
        val wasActive = ringtone != null || vibrating || waitingTone != null
        ringtone?.let { runCatching { it.stop() }.onFailure { e -> TLog.w(TAG, "Ringtone.stop", e) } }
        ringtone = null
        if (vibrating) vibrator.cancel()
        vibrating = false
        main.removeCallbacks(waitingLoop)
        waitingTone?.release()
        waitingTone = null
        if (ringingId != null || wasActive) TLog.i(TAG, "Klingeln beendet (id=$ringingId): $reason")
        ringingId = null
    }

    private companion object {
        const val TAG = "Ringer"
        const val DND_CHECK_TIMEOUT_MS = 1_500L
        const val CALL_WAITING_INTERVAL_MS = 4_000L
        /** Settings.System-Schlüssel „Beim Klingeln vibrieren“ (kein öffentliches SDK-Feld mehr). */
        const val VIBRATE_WHEN_RINGING = "vibrate_when_ringing"
        val VIBRATION_PATTERN = longArrayOf(0, 1000, 1000)
    }
}
