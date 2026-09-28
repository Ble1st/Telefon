package de.ble1st.telefon.telecom

import android.content.Intent
import android.os.IBinder
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.InCallService
import de.ble1st.telefon.log.LogSystem
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.incall.InCallActivity

/**
 * Die Anruf-Oberfläche für Telecom. Telecom bindet diesen Service, sobald ein Anruf existiert, und
 * löst ihn, wenn der letzte endet.
 *
 * Grundregeln (PLAN.md, Entscheidung 2): [onBind] gibt immer den Binder der Oberklasse zurück –
 * scheitert das Binden, fällt Android auf die Telefon-App des Herstellers zurück. Kein Callback darf
 * eine Exception nach außen werfen, und nichts Schweres läuft hier auf dem Main-Thread.
 *
 * Phase 1: kein eigener Klingelton (Metadatum IN_CALL_SERVICE_RINGING fehlt noch, Telecom klingelt),
 * keine Benachrichtigung – die [InCallActivity] wird direkt gestartet. InCallService gehört zu den
 * vom System gebundenen Diensten, die Activities aus dem Hintergrund starten dürfen.
 */
class TelefonInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        TLog.i(TAG, "onCreate")
    }

    override fun onBind(intent: Intent?): IBinder? {
        val binder = super.onBind(intent)
        safe("onBind") {
            TLog.i(TAG, "onBind action=${intent?.action} binder=${binder != null}")
            CallRepository.attach(this)
        }
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        safe("onUnbind") {
            TLog.i(TAG, "onUnbind action=${intent?.action}, bekannte Anrufe=${calls.size}")
            CallRepository.detach(this)
            LogSystem.flush()
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        TLog.i(TAG, "onDestroy")
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        safe("onCallAdded") {
            CallRepository.add(call)
            showUi("onCallAdded")
        }
    }

    override fun onCallRemoved(call: Call) {
        safe("onCallRemoved") { CallRepository.remove(call) }
    }

    override fun onCanAddCallChanged(canAddCall: Boolean) {
        safe("onCanAddCallChanged") { TLog.d(TAG, "onCanAddCallChanged → $canAddCall") }
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        safe("onBringToForeground") {
            TLog.i(TAG, "onBringToForeground showDialpad=$showDialpad")
            showUi("onBringToForeground")
        }
    }

    override fun onSilenceRinger() {
        safe("onSilenceRinger") { TLog.i(TAG, "onSilenceRinger – in Phase 1 klingelt Telecom selbst und schaltet auch selbst stumm") }
    }

    override fun onConnectionEvent(call: Call, event: String, extras: android.os.Bundle?) {
        safe("onConnectionEvent") { TLog.i(TAG, "onConnectionEvent id=${call.details.id} $event extras=${CallDescriber.keys(extras)}") }
    }

    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        safe("onCallEndpointChanged") {
            TLog.i(TAG, "Audio-Ausgang → ${CallDescriber.endpoint(callEndpoint)}")
            CallRepository.onAudio { it.copy(current = callEndpoint) }
        }
    }

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        safe("onAvailableCallEndpointsChanged") {
            TLog.i(TAG, "Verfügbare Audio-Ausgänge: ${availableEndpoints.joinToString { CallDescriber.endpoint(it) }}")
            CallRepository.onAudio { it.copy(available = availableEndpoints.toList()) }
        }
    }

    override fun onMuteStateChanged(isMuted: Boolean) {
        safe("onMuteStateChanged") {
            TLog.i(TAG, "Stummschaltung → $isMuted")
            CallRepository.onAudio { it.copy(muted = isMuted) }
        }
    }

    private fun showUi(reason: String) {
        try {
            startActivity(
                Intent(this, InCallActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            TLog.d(TAG, "InCallActivity gestartet ($reason)")
        } catch (t: Throwable) {
            TLog.e(TAG, "InCallActivity konnte nicht gestartet werden ($reason)", t)
        }
    }

    private inline fun safe(what: String, block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            TLog.e(TAG, "Fehler in $what – wird geschluckt, damit Telecom nicht auf die System-App zurückfällt", t)
        }
    }

    private companion object {
        const val TAG = "InCall"
    }
}
