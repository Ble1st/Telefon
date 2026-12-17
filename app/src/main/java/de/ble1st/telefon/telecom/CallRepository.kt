package de.ble1st.telefon.telecom

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.VideoProfile
import androidx.annotation.RequiresApi
import de.ble1st.telefon.security.CallerTextSanitizer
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
    /** SMS-Länge; längere Texte würden auf mehrere SMS verteilt. */
    const val MAX_REJECT_MESSAGE = 160

    /** So lange bleibt ein beendeter Anruf mit seinem Grund („Besetzt“, „Beendet“) sichtbar. */
    const val ENDED_DISPLAY_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val telecomCalls = LinkedHashMap<String, Call>()
    private val callbacks = HashMap<String, Call.Callback>()
    private val lastDescription = HashMap<String, String>()
    private val postDialWaits = HashMap<String, String>()
    private val lastStates = HashMap<String, Int>()

    private val _calls = MutableStateFlow<List<CallUi>>(emptyList())
    val calls: StateFlow<List<CallUi>> = _calls.asStateFlow()

    /** Zuletzt beendeter Anruf, für [ENDED_DISPLAY_MS] nach onCallRemoved; danach null. */
    private val _ended = MutableStateFlow<CallUi?>(null)
    val ended: StateFlow<CallUi?> = _ended.asStateFlow()
    private val clearEnded = Runnable { _ended.value = null }

    private val _audio = MutableStateFlow(AudioState())
    val audio: StateFlow<AudioState> = _audio.asStateFlow()

    private val _canAddCall = MutableStateFlow(false)
    val canAddCall: StateFlow<Boolean> = _canAddCall.asStateFlow()

    /** Für Stummschalten und Audio-Ausgang. Schwach gehalten und bei onUnbind gelöscht – das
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
            telecomCalls.values.toList().forEach(::remove)
        }
        _audio.value = AudioState()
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
        val description = CallDescriber.details(call.details)
        lastDescription[id] = description
        TLog.i(TAG, "Anruf hinzugefügt: $description")
        lastStates[id] = call.details.state
        if (call.isRttActive) call.rttCall?.let { RttSessions.start(id, it) }
        publish()
    }

    fun remove(call: Call) {
        checkMain()
        val id = call.details.id
        callbacks.remove(id)?.let(call::unregisterCallback)
        telecomCalls.remove(id)
        lastDescription.remove(id)
        postDialWaits.remove(id)
        RttSessions.remove(id)
        lastStates.remove(id)
        val last = CallUi.from(CallDescriber.raw(call.details))
        TLog.i(TAG, "Anruf entfernt: id=$id, letzter Stand: ${CallDescriber.details(call.details)}; verbleibend=${telecomCalls.size}")
        if (telecomCalls.isEmpty()) {
            main.removeCallbacks(clearEnded)
            _ended.value = last
            main.postDelayed(clearEnded, ENDED_DISPLAY_MS)
        }
        publish()
    }

    fun onAudio(update: (AudioState) -> AudioState) {
        _audio.value = update(_audio.value)
    }

    fun onCanAddCall(canAdd: Boolean) {
        _canAddCall.value = canAdd
    }

    /** Für Ringer/Benachrichtigung: der Telecom-Anruf zu einer id (nur lesend verwenden). */
    internal fun telecomCall(id: String): Call? = telecomCalls[id]

    // --- Befehle aus der Oberfläche -------------------------------------------------------------

    fun answer(id: String) = command("answer", id) { it.answer(VideoProfile.STATE_AUDIO_ONLY) }

    fun reject(id: String) = command("reject", id) { it.reject(Call.REJECT_REASON_DECLINED) }

    /** Ablehnen und dem Anrufer [text] per SMS schicken (verschickt das System über die SIM des Anrufs). */
    fun rejectWithMessage(id: String, text: String) {
        val clean = text.replace(Regex("\\s+"), " ").trim().take(MAX_REJECT_MESSAGE)
        if (clean.isEmpty()) return reject(id)
        command("rejectWithMessage(${clean.length} Zeichen)", id) { it.reject(true, clean) }
    }

    /**
     * Antworten des Systems/Netzbetreibers für „Mit Nachricht ablehnen“. Telecom lädt sie erst nach
     * dem Klingeln nach – daher beim Öffnen der Auswahl lesen, nicht beim Anrufbeginn.
     */
    fun cannedResponses(id: String): List<String> {
        checkMain()
        val list = telecomCalls[id]?.cannedTextResponses.orEmpty()
            .map { CallerTextSanitizer.sanitizeName(it, maxGraphemes = MAX_REJECT_MESSAGE).text }
            .filter { it.isNotEmpty() }
            .distinct()
        TLog.d(TAG, "Vorgefertigte Antworten für id=$id: ${list.size}")
        return list
    }

    // --- RTT (Phase 7) ----------------------------------------------------------------------------

    fun requestRtt(id: String) = command("sendRttRequest", id) { it.sendRttRequest() }

    fun stopRtt(id: String) = command("stopRtt", id) { it.stopRtt() }

    fun respondToRttRequest(id: String, requestId: Int, accept: Boolean) {
        RttSessions.clearRequest(id)
        command("respondToRttRequest(accept=$accept)", id) { it.respondToRttRequest(requestId, accept) }
    }

    fun disconnect(id: String) = command("disconnect", id) { it.disconnect() }

    fun hold(id: String) = command("hold", id) { it.hold() }

    fun unhold(id: String) = command("unhold", id) { it.unhold() }

    // --- Mehrere Anrufe (Phase 5) ---------------------------------------------------------------

    /**
     * Anklopfen: aktiven Anruf beenden, dann den klingelnden annehmen. Nur Annehmen würde den
     * aktiven halten (das macht Telecom selbst).
     */
    fun endActiveAndAnswer(ringingId: String) {
        checkMain()
        val active = telecomCalls.filter { (id, c) -> id != ringingId && c.parent == null && c.details.state == Call.STATE_ACTIVE }
        TLog.i(TAG, "Beenden und annehmen: beende ${active.keys}, nehme $ringingId an")
        active.keys.forEach { disconnect(it) }
        answer(ringingId)
    }

    /**
     * Wechseln: Konferenz mit Netz-Tausch → `swapConference`; sonst den gehaltenen fortsetzen –
     * Telecom hält dabei den aktiven automatisch.
     */
    fun swap(activeId: String, heldId: String) {
        val active = telecomCalls[activeId]
        if (active != null && active.details.can(Call.Details.CAPABILITY_SWAP_CONFERENCE)) {
            command("swapConference", activeId) { it.swapConference() }
        } else {
            TLog.i(TAG, "Wechseln: $activeId → gehalten, $heldId → aktiv")
            unhold(heldId)
        }
    }

    /** Zusammenführen: bevorzugt `conference(other)`, sonst `mergeConference()` des Netzes. */
    fun merge(id: String, otherId: String?) {
        checkMain()
        val other = otherId?.let { telecomCalls[it] }
        val call = telecomCalls[id]
        if (call != null && other != null && other in call.conferenceableCalls) {
            command("conference(mit $otherId)", id) { it.conference(other) }
        } else {
            command("mergeConference", id) { it.mergeConference() }
        }
    }

    fun splitFromConference(id: String) = command("splitFromConference", id) { it.splitFromConference() }

    /** Blind weiterleiten an eine Nummer (API 37). Die Nummer wird nicht geloggt. */
    fun transfer(id: String, number: String) {
        if (Build.VERSION.SDK_INT < TRANSFER_API) {
            TLog.w(TAG, "Weiterleiten erst ab API $TRANSFER_API")
            return
        }
        command("transfer(blind)", id) { transferApi37(it, Uri.fromParts("tel", number, null)) }
    }

    /** Verbindet [id] mit dem anderen laufenden Anruf [toId] und steigt selbst aus (API 37). */
    fun transferTo(id: String, toId: String) {
        val target = telecomCalls[toId]
        if (Build.VERSION.SDK_INT < TRANSFER_API || target == null) {
            TLog.w(TAG, "Weiterleiten an $toId nicht möglich (API ${Build.VERSION.SDK_INT}, Ziel bekannt=${target != null})")
            return
        }
        command("transfer(an $toId)", id) { transferApi37(it, target) }
    }

    @RequiresApi(TRANSFER_API)
    private fun transferApi37(call: Call, target: Uri) = call.transfer(target, false)

    @RequiresApi(TRANSFER_API)
    private fun transferApi37(call: Call, target: Call) = call.transfer(target)

    /** DTMF: Ton läuft, bis [stopDtmf] kommt (Taste gedrückt halten = langer Ton). */
    fun playDtmf(id: String, digit: Char) {
        if (digit !in DTMF_CHARS) {
            TLog.w(TAG, "DTMF: ungültiges Zeichen verworfen")
            return
        }
        // Die Ziffer selbst wird nicht geloggt (PINs bei Hotlines/Mailbox).
        command("playDtmf", id) { it.playDtmfTone(digit) }
    }

    fun stopDtmf(id: String) = command("stopDtmf", id) { it.stopDtmfTone() }

    fun postDialContinue(id: String, proceed: Boolean) {
        postDialWaits.remove(id)
        command("postDialContinue($proceed)", id) { it.postDialContinue(proceed) }
        publish()
    }

    /** SIM-Auswahl für einen Anruf im Zustand SELECT_PHONE_ACCOUNT (Liste siehe [accountChoices]). */
    fun selectAccount(id: String, handle: PhoneAccountHandle, setDefault: Boolean) =
        command("phoneAccountSelected(setDefault=$setDefault)", id) { it.phoneAccountSelected(handle, setDefault) }

    fun accountChoices(context: Context, id: String): List<PhoneAccounts.Account> {
        checkMain()
        val call = telecomCalls[id] ?: return emptyList()
        return PhoneAccounts.choicesFor(context, call.details)
    }

    fun setMuted(muted: Boolean) {
        checkMain()
        val s = service?.get()
        if (s == null) {
            TLog.w(TAG, "setMuted($muted): kein InCallService angebunden")
            return
        }
        TLog.i(TAG, "Befehl setMuted($muted)")
        runCatching { s.setMuted(muted) }.onFailure { TLog.e(TAG, "setMuted fehlgeschlagen", it) }
    }

    // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
    @Suppress("TooGenericExceptionCaught")
    fun requestEndpoint(endpoint: CallEndpoint) {
        checkMain()
        val s = service?.get()
        if (s == null) {
            TLog.w(TAG, "requestEndpoint: kein InCallService angebunden")
            return
        }
        TLog.i(TAG, "Befehl requestCallEndpointChange → ${CallDescriber.endpoint(endpoint)}")
        try {
            s.requestCallEndpointChange(endpoint, s.mainExecutor, object : OutcomeReceiver<Void, CallEndpointException> {
                override fun onResult(result: Void?) = TLog.i(TAG, "Audio-Ausgang gewechselt → ${CallDescriber.endpoint(endpoint)}")
                override fun onError(error: CallEndpointException) =
                    TLog.w(TAG, "Audio-Ausgang-Wechsel abgelehnt: code=${error.code} ${error.message}")
            })
        } catch (t: Throwable) {
            TLog.e(TAG, "requestCallEndpointChange fehlgeschlagen", t)
        }
    }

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
        _calls.value = telecomCalls.map { (id, call) ->
            CallUi.from(CallDescriber.raw(call.details, call)).copy(postDialWait = postDialWaits[id])
        }
    }

    private fun checkMain() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            TLog.e(TAG, "Zugriff außerhalb des Main-Threads (${Thread.currentThread().name})", IllegalStateException())
        }
    }

    private val DTMF_CHARS = "0123456789*#ABCD".toSet()

    /** `Call.transfer` gibt es erst ab API 37 (Flagged API „explicit call transfer“). */
    private const val TRANSFER_API = 37

    /** Protokolliert jeden Callback; Details nur, wenn sich die Beschreibung geändert hat. */
    private class LoggingCallback(private val id: String) : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            TLog.i(TAG, "id=$id onStateChanged → ${CallState.fromTelecom(state)}" +
                (if (state == Call.STATE_DISCONNECTED) " cause=${call.details.disconnectCause?.let(CallDescriber::disconnect)}" else ""))
            val previous = lastStates.put(id, state)
            if (state == Call.STATE_ACTIVE && (previous == Call.STATE_DIALING || previous == Call.STATE_CONNECTING) &&
                call.details.callDirection == Call.Details.DIRECTION_OUTGOING
            ) {
                service?.get()?.let { ConnectFeedback.onOutgoingConnected(it, id) }
            }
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

        override fun onPostDialWait(call: Call, remainingPostDialSequence: String?) {
            // Inhalt nie loggen (typisch: PIN für Mailbox/Konferenz).
            TLog.i(TAG, "id=$id onPostDialWait (Rest: ${remainingPostDialSequence?.length ?: 0} Zeichen) → Rückfrage")
            postDialWaits[id] = remainingPostDialSequence.orEmpty()
            publish()
        }

        override fun onConnectionEvent(call: Call, event: String, extras: android.os.Bundle?) =
            TLog.i(TAG, "id=$id onConnectionEvent $event extras=${CallDescriber.keys(extras)}")

        override fun onChildrenChanged(call: Call, children: MutableList<Call>) {
            TLog.i(TAG, "id=$id onChildrenChanged → ${children.map { it.details.id }}")
            publish()
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            TLog.i(TAG, "id=$id onParentChanged → ${parent?.details?.id}")
            publish()
        }

        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) {
            TLog.d(TAG, "id=$id onConferenceableCallsChanged → ${conferenceableCalls.map { it.details.id }}")
            publish()
        }

        override fun onVideoCallChanged(call: Call, videoCall: InCallService.VideoCall?) =
            TLog.i(TAG, "id=$id onVideoCallChanged → ${videoCall != null}")

        override fun onCallDestroyed(call: Call) = TLog.d(TAG, "id=$id onCallDestroyed")

        override fun onRttStatusChanged(call: Call, enabled: Boolean, rttCall: Call.RttCall?) {
            TLog.i(TAG, "id=$id onRttStatusChanged enabled=$enabled")
            if (enabled && rttCall != null) RttSessions.start(id, rttCall) else RttSessions.stop(id)
            publish()
        }

        override fun onRttRequest(call: Call, id: Int) = RttSessions.request(this.id, id)

        override fun onRttInitiationFailure(call: Call, reason: Int) = RttSessions.failed(id, reason)

        override fun onRttModeChanged(call: Call, mode: Int) = TLog.i(TAG, "id=$id onRttModeChanged → $mode")
    }
}
