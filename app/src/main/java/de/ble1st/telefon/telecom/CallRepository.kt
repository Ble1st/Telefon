package de.ble1st.telefon.telecom

import android.os.Looper
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.telecom.VideoProfile
import de.ble1st.telefon.log.TLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Einzige Stelle, die `android.telecom.Call` anfasst. Der [TelefonInCallService] meldet Anrufe
 * hierher, die Oberfläche liest nur [calls] (bereinigte [CallUi]) und steuert über die Befehle.
 * Alles läuft auf dem Main-Thread (Telecom-Callbacks und UI-Klicks) – geprüft per [checkMain].
 */
object CallRepository {
    private const val TAG = "CallRepo"

    private val telecomCalls = LinkedHashMap<String, Call>()
    private val callbacks = HashMap<String, Call.Callback>()
    private val lastDescription = HashMap<String, String>()

    private val _calls = MutableStateFlow<List<CallUi>>(emptyList())
    val calls: StateFlow<List<CallUi>> = _calls.asStateFlow()

    private val _audio = MutableStateFlow(AudioState())
    val audio: StateFlow<AudioState> = _audio.asStateFlow()

    /** Nur für die Audio-Befehle (Phase 2). Schwach gehalten und bei onUnbind gelöscht – das
     * Singleton darf den Service nicht über seine Lebenszeit hinaus festhalten. */
    @Volatile
    private var service: WeakReference<InCallService>? = null

    data class AudioState(
        val muted: Boolean = false,
        val current: CallEndpoint? = null,
        val available: List<CallEndpoint> = emptyList(),
    )

    fun attach(s: InCallService) {
        service = WeakReference(s)
        TLog.d(TAG, "InCallService angebunden")
    }

    fun detach(s: InCallService) {
        if (service?.get() === s) service = null
        if (telecomCalls.isNotEmpty()) {
            // Telecom löst die Bindung eigentlich erst, wenn alle Anrufe weg sind.
            TLog.w(TAG, "InCallService gelöst, obwohl noch ${telecomCalls.size} Anruf(e) bekannt sind – räume auf")
            telecomCalls.keys.toList().forEach { id -> telecomCalls[id]?.let(::remove) }
        }
    }

    fun add(call: Call) {
        checkMain()
        val id = call.details.id
        if (telecomCalls.containsKey(id)) {
            TLog.w(TAG, "onCallAdded für bekannte id=$id – ersetze")
            telecomCalls[id]?.let { old -> callbacks.remove(id)?.let(old::unregisterCallback) }
        }
        telecomCalls[id] = call
        val cb = LoggingCallback(id)
        callbacks[id] = cb
        call.registerCallback(cb)
        TLog.i(TAG, "Anruf hinzugefügt: ${CallDescriber.details(call.details)}")
        lastDescription[id] = CallDescriber.details(call.details)
        publish()
    }

    fun remove(call: Call) {
        checkMain()
        val id = call.details.id
        callbacks.remove(id)?.let(call::unregisterCallback)
        telecomCalls.remove(id)
        lastDescription.remove(id)
        TLog.i(TAG, "Anruf entfernt: id=$id, letzter Stand: ${CallDescriber.details(call.details)}; verbleibend=${telecomCalls.size}")
        publish()
    }

    fun onAudio(update: (AudioState) -> AudioState) {
        _audio.value = update(_audio.value)
    }

    // --- Befehle aus der Oberfläche -------------------------------------------------------------

    fun answer(id: String) = command("answer", id) { it.answer(VideoProfile.STATE_AUDIO_ONLY) }

    fun reject(id: String) = command("reject", id) { it.reject(Call.REJECT_REASON_DECLINED) }

    fun disconnect(id: String) = command("disconnect", id) { it.disconnect() }

    private inline fun command(name: String, id: String, block: (Call) -> Unit) {
        checkMain()
        val call = telecomCalls[id]
        if (call == null) {
            TLog.w(TAG, "Befehl $name für unbekannte id=$id ignoriert (bekannt: ${telecomCalls.keys})")
            return
        }
        TLog.i(TAG, "Befehl $name → id=$id (state=${CallState.fromTelecom(call.details.state)})")
        try {
            block(call)
        } catch (t: Throwable) {
            TLog.e(TAG, "Befehl $name für id=$id fehlgeschlagen", t)
        }
    }

    private fun publish() {
        _calls.value = telecomCalls.values.map { CallUi.from(CallDescriber.raw(it.details)) }
    }

    private fun checkMain() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            TLog.e(TAG, "Zugriff außerhalb des Main-Threads (${Thread.currentThread().name})", IllegalStateException())
        }
    }

    /** Protokolliert jeden Callback; Details nur, wenn sich die Beschreibung geändert hat. */
    private class LoggingCallback(private val id: String) : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            TLog.i(TAG, "id=$id onStateChanged → ${CallState.fromTelecom(state)}" +
                (if (state == Call.STATE_DISCONNECTED) " cause=${call.details.disconnectCause?.let(CallDescriber::disconnect)}" else ""))
            publish()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            val now = CallDescriber.details(details)
            if (lastDescription[id] != now) {
                lastDescription[id] = now
                TLog.d(TAG, "id=$id onDetailsChanged: $now")
            }
            publish()
        }

        override fun onPostDialWait(call: Call, remainingPostDialSequence: String?) =
            TLog.i(TAG, "id=$id onPostDialWait (Rest: ${remainingPostDialSequence?.length ?: 0} Zeichen) – Rückfrage kommt in Phase 2")

        override fun onConnectionEvent(call: Call, event: String, extras: android.os.Bundle?) =
            TLog.i(TAG, "id=$id onConnectionEvent $event extras=${CallDescriber.keys(extras)}")

        override fun onChildrenChanged(call: Call, children: MutableList<Call>) =
            TLog.i(TAG, "id=$id onChildrenChanged → ${children.map { it.details.id }}")

        override fun onParentChanged(call: Call, parent: Call?) =
            TLog.i(TAG, "id=$id onParentChanged → ${parent?.details?.id}")

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) =
            TLog.d(TAG, "id=$id onConferenceableCallsChanged → ${conferenceableCalls.map { it.details.id }}")

        override fun onVideoCallChanged(call: Call, videoCall: InCallService.VideoCall?) =
            TLog.i(TAG, "id=$id onVideoCallChanged → ${videoCall != null}")

        override fun onCallDestroyed(call: Call) = TLog.d(TAG, "id=$id onCallDestroyed")

        override fun onRttStatusChanged(call: Call, enabled: Boolean, rttCall: Call.RttCall?) =
            TLog.i(TAG, "id=$id onRttStatusChanged enabled=$enabled")
    }
}
