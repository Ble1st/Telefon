package de.ble1st.telefon.telecom

import de.ble1st.telefon.security.CallerTextSanitizer

/** Zustand eines Anrufs aus Sicht der Oberfläche (Abbild von `android.telecom.Call.STATE_*`). */
enum class CallState {
    NEW, DIALING, RINGING, HOLDING, ACTIVE, DISCONNECTED, SELECT_PHONE_ACCOUNT, CONNECTING,
    DISCONNECTING, PULLING_CALL, AUDIO_PROCESSING, SIMULATED_RINGING, UNKNOWN;

    val isEnded: Boolean get() = this == DISCONNECTED || this == DISCONNECTING

    companion object {
        /** Werte laut `android.telecom.Call` (STATE_NEW = 0 … STATE_SIMULATED_RINGING = 13). */
        fun fromTelecom(state: Int): CallState = when (state) {
            0 -> NEW
            1 -> DIALING
            2 -> RINGING
            3 -> HOLDING
            4 -> ACTIVE
            7 -> DISCONNECTED
            8 -> SELECT_PHONE_ACCOUNT
            9 -> CONNECTING
            10 -> DISCONNECTING
            11 -> PULLING_CALL
            12 -> AUDIO_PROCESSING
            13 -> SIMULATED_RINGING
            else -> UNKNOWN
        }
    }
}

enum class CallDirection { INCOMING, OUTGOING, UNKNOWN }

/** STIR/SHAKEN-Ergebnis des Netzes (`Connection.VERIFICATION_STATUS_*`). */
enum class NumberVerification {
    NOT_VERIFIED, PASSED, FAILED;

    companion object {
        fun fromTelecom(status: Int): NumberVerification = when (status) {
            1 -> PASSED
            2 -> FAILED
            else -> NOT_VERIFIED
        }
    }
}

/**
 * Rohdaten eines Anrufs, so wie sie aus `Call.Details` kommen – nur primitive Werte, damit das
 * Abbilden auf [CallUi] ohne Android-Laufzeit testbar ist.
 */
data class RawCall(
    val id: String,
    val state: Int,
    val direction: Int,
    val handleScheme: String?,
    val handleNumber: String?,
    val handlePresentation: Int,
    val callerDisplayName: String?,
    val callerDisplayNamePresentation: Int,
    val contactDisplayName: String?,
    val connectTimeMillis: Long,
    val capabilities: Int,
    val verificationStatus: Int,
    val disconnectCode: Int?,
    val disconnectLabel: String?,
)

/** Was die Oberfläche von einem Anruf anzeigt – alle Texte bereits bereinigt. */
data class CallUi(
    val id: String,
    val state: CallState,
    val direction: CallDirection,
    /** Bereinigte, wählbare Nummer oder "" (unterdrückt/unbekannt). */
    val number: String,
    val isVoicemail: Boolean,
    val numberHidden: Boolean,
    /** Bereinigter Name (Kontakt vor Netz-Name) oder null. */
    val name: String?,
    /** Name mischt Latein mit Kyrillisch/Griechisch – möglicher Homoglyphen-Trick. */
    val nameSuspicious: Boolean,
    val connectTimeMillis: Long,
    val canHold: Boolean,
    val canMute: Boolean,
    val verification: NumberVerification,
    val disconnectLabel: String?,
) {
    companion object {
        // android.telecom.TelecomManager.PRESENTATION_ALLOWED
        private const val PRESENTATION_ALLOWED = 1
        // android.telecom.Call.Details.DIRECTION_INCOMING / DIRECTION_OUTGOING
        private const val DIRECTION_INCOMING = 0
        private const val DIRECTION_OUTGOING = 1
        // android.telecom.Call.Details.CAPABILITY_HOLD / CAPABILITY_MUTE
        private const val CAPABILITY_HOLD = 0x1
        private const val CAPABILITY_MUTE = 0x40

        fun from(raw: RawCall): CallUi {
            val numberAllowed = raw.handlePresentation == PRESENTATION_ALLOWED
            val number = if (numberAllowed) CallerTextSanitizer.sanitizeNumber(raw.handleNumber) else ""
            // Kontaktname hat Vorrang (lokal gepflegt), sonst der vom Netz übermittelte Name – aber
            // nur, wenn das Netz ihn zur Anzeige freigibt.
            val candidate = raw.contactDisplayName?.takeIf { it.isNotBlank() }
                ?: raw.callerDisplayName?.takeIf { raw.callerDisplayNamePresentation == PRESENTATION_ALLOWED && it.isNotBlank() }
            val name = candidate?.let { CallerTextSanitizer.sanitizeName(it) }?.takeIf { it.text.isNotEmpty() }
            return CallUi(
                id = raw.id,
                state = CallState.fromTelecom(raw.state),
                direction = when (raw.direction) {
                    DIRECTION_INCOMING -> CallDirection.INCOMING
                    DIRECTION_OUTGOING -> CallDirection.OUTGOING
                    else -> CallDirection.UNKNOWN
                },
                number = number,
                isVoicemail = raw.handleScheme == "voicemail",
                numberHidden = number.isEmpty(),
                name = name?.text,
                nameSuspicious = name?.mixedConfusableScripts == true,
                connectTimeMillis = raw.connectTimeMillis,
                canHold = raw.capabilities and CAPABILITY_HOLD != 0,
                canMute = raw.capabilities and CAPABILITY_MUTE != 0,
                verification = NumberVerification.fromTelecom(raw.verificationStatus),
                disconnectLabel = raw.disconnectLabel?.let { CallerTextSanitizer.sanitizeName(it, 48).text }?.ifEmpty { null },
            )
        }
    }
}
