package de.ble1st.telefon.debug

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Anruf-Simulator (nur Debug): ein eigenes Anrufkonto „Telefon-Simulator“, über das per adb
 * EINGEHENDE Test-Anrufe entstehen. Sie laufen durch Telecom, Anruf-Filter und unseren
 * InCallService wie echte Anrufe – ohne SIM und ohne Netz.
 *
 * Sicherheit: kein SIM-Konto, keine `CAPABILITY_PLACE_EMERGENCY_CALLS`; ausgehende Anrufe über
 * dieses Konto scheitern sofort. Notrufnummern werden schon beim Auslösen abgewiesen.
 */
class SimConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        // Telecom reicht EXTRA_INCOMING_CALL_EXTRAS je nach Version direkt oder verschachtelt durch.
        val extras = request.extras?.let { it.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS) ?: it }
        val number = extras?.getString(EXTRA_NUMBER) ?: request.address?.schemeSpecificPart.orEmpty()
        val connection = SimConnection().apply {
            val presentation = extras?.getInt(EXTRA_PRESENTATION, TelecomManager.PRESENTATION_ALLOWED) ?: TelecomManager.PRESENTATION_ALLOWED
            setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), presentation)
            extras?.getString(EXTRA_NAME)?.let { setCallerDisplayName(it, TelecomManager.PRESENTATION_ALLOWED) }
            setCallerNumberVerificationStatus(extras?.getInt(EXTRA_VERSTAT, Connection.VERIFICATION_STATUS_NOT_VERIFIED) ?: Connection.VERIFICATION_STATUS_NOT_VERIFIED)
            connectionCapabilities = Connection.CAPABILITY_HOLD or Connection.CAPABILITY_SUPPORT_HOLD or
                Connection.CAPABILITY_MUTE or Connection.CAPABILITY_RESPOND_VIA_TEXT
            audioModeIsVoip = true
            setRinging()
        }
        active += connection
        TLog.i(TAG, "Simulierter eingehender Anruf ${Redact.number(number)} (aktiv: ${active.size})")
        return connection
    }

    override fun onCreateIncomingConnectionFailed(account: PhoneAccountHandle?, request: ConnectionRequest?) {
        TLog.w(TAG, "Telecom hat den simulierten Anruf abgelehnt (Konto nicht freigeschaltet oder Anruf gesperrt/gefiltert?)")
    }

    /** Nie ins Netz: ausgehend über den Simulator gibt es nicht. */
    override fun onCreateOutgoingConnection(account: PhoneAccountHandle?, request: ConnectionRequest?): Connection {
        TLog.w(TAG, "Ausgehender Anruf über den Simulator abgelehnt")
        return Connection.createFailedConnection(DisconnectCause(DisconnectCause.ERROR, "Simulator: nur eingehend"))
    }

    private class SimConnection : Connection() {
        override fun onAnswer() = activate("onAnswer")
        override fun onAnswer(videoState: Int) = activate("onAnswer($videoState)")
        override fun onReject() = end(DisconnectCause.REJECTED, "onReject")
        // Call.reject(REJECT_REASON_*) landet hier; die Basisimplementierung tut nichts.
        override fun onReject(rejectReason: Int) = end(DisconnectCause.REJECTED, "onReject(Grund $rejectReason)")
        override fun onReject(replyMessage: String?) =
            end(DisconnectCause.REJECTED, "onReject mit Nachricht (${replyMessage?.length ?: 0} Zeichen)")
        override fun onDisconnect() = end(DisconnectCause.LOCAL, "onDisconnect")
        override fun onAbort() = end(DisconnectCause.CANCELED, "onAbort")
        override fun onHold() {
            TLog.i(TAG, "Simulator: onHold")
            setOnHold()
        }
        override fun onUnhold() = activate("onUnhold")
        override fun onSilence() = TLog.i(TAG, "Simulator: onSilence")
        override fun onPlayDtmfTone(c: Char) = TLog.d(TAG, "Simulator: DTMF")

        private fun activate(what: String) {
            TLog.i(TAG, "Simulator: $what → aktiv")
            setActive()
        }

        fun end(cause: Int, what: String) {
            TLog.i(TAG, "Simulator: $what → beendet (Grund $cause)")
            setDisconnected(DisconnectCause(cause))
            destroy()
            active -= this
        }
    }

    companion object {
        private const val TAG = "SimCall"
        const val ACCOUNT_ID = "sim"
        const val EXTRA_NUMBER = "de.ble1st.telefon.debug.NUMBER"
        const val EXTRA_NAME = "de.ble1st.telefon.debug.NAME"
        const val EXTRA_PRESENTATION = "de.ble1st.telefon.debug.PRESENTATION"
        const val EXTRA_VERSTAT = "de.ble1st.telefon.debug.VERSTAT"

        private val active = CopyOnWriteArrayList<SimConnection>()

        fun handle(context: Context) = PhoneAccountHandle(ComponentName(context, SimConnectionService::class.java), ACCOUNT_ID)

        /** Konto anmelden. Freischalten muss danach die Shell: `telecom set-phone-account-enabled …`. */
        fun register(context: Context) {
            val account = PhoneAccount.builder(handle(context), "Telefon-Simulator")
                .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
                .setShortDescription("Nur Debug: simulierte eingehende Anrufe")
                .build()
            context.getSystemService(TelecomManager::class.java).registerPhoneAccount(account)
            TLog.i(TAG, "Simulator-Konto angemeldet")
        }

        /** Gegenseite legt auf: klingelnd → verpasst, aktiv → beendet. */
        fun remoteHangupAll() {
            TLog.i(TAG, "Gegenseite legt auf (${active.size} Anruf(e))")
            // Wie Telephony: klingelnd beendet = verpasst, sonst normales Auflegen der Gegenseite.
            active.forEach { it.end(if (it.state == Connection.STATE_RINGING) DisconnectCause.MISSED else DisconnectCause.REMOTE, "Gegenseite legt auf") }
        }
    }
}
