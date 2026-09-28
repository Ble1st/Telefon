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

/** Wie das Netz die Nummer freigibt (`TelecomManager.PRESENTATION_*`). */
enum class NumberPresentation {
    ALLOWED, RESTRICTED, UNKNOWN, PAYPHONE, UNAVAILABLE;

    companion object {
        fun fromTelecom(p: Int): NumberPresentation = when (p) {
            1 -> ALLOWED
            2 -> RESTRICTED
            4 -> PAYPHONE
            5 -> UNAVAILABLE
            else -> UNKNOWN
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
    val contactPhotoUri: String? = null,
    /** `Call.EXTRA_ASSERTED_DISPLAY_NAME` (API 35, IMS). */
    val assertedDisplayName: String? = null,
    /** `Call.EXTRA_IS_BUSINESS_CALL` (API 35): vom Netz verifizierter Geschäftsanruf. */
    val isBusinessCall: Boolean = false,
    /** `Call.EXTRA_SILENT_RINGING_REQUESTED`: Anruf-Filter will keinen Klingelton. */
    val silentRingingRequested: Boolean = false,
    /** `Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB`; null = Extra fehlt (z. B. ohne READ_CONTACTS). */
    val suppressedByDnd: Boolean? = null,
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
    val presentation: NumberPresentation = NumberPresentation.ALLOWED,
    val photoUri: String? = null,
    /** Name stammt aus einer vom Netz verifizierten Geschäfts-Kennung. */
    val businessVerified: Boolean = false,
    val silentRingingRequested: Boolean = false,
    val suppressedByDnd: Boolean? = null,
    /** Rufnummer als `tel:`-URI für DND-Prüfung/Kontaktsuche; null bei unterdrückter Nummer. */
    val handleUri: String? = null,
    /** Offene Wählfolge nach `;` (z. B. PIN), wartet auf Bestätigung – nie loggen. */
    val postDialWait: String? = null,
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
            // Reihenfolge: Kontaktname (lokal gepflegt) → verifizierter Geschäftsname (API 35) →
            // vom Netz übermittelter Name, dieser nur bei Freigabe zur Anzeige.
            val contact = raw.contactDisplayName.clean()
            val business = if (raw.isBusinessCall) raw.assertedDisplayName.clean() else null
            val network = if (raw.callerDisplayNamePresentation == PRESENTATION_ALLOWED) raw.callerDisplayName.clean() else null
            val name = contact ?: business ?: network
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
                presentation = NumberPresentation.fromTelecom(raw.handlePresentation),
                photoUri = raw.contactPhotoUri,
                businessVerified = contact == null && business != null,
                silentRingingRequested = raw.silentRingingRequested,
                suppressedByDnd = raw.suppressedByDnd,
                handleUri = if (number.isNotEmpty() && raw.handleScheme == "tel") "tel:$number" else null,
            )
        }

        private fun String?.clean(): CallerTextSanitizer.Result? =
            this?.let { CallerTextSanitizer.sanitizeName(it) }?.takeIf { it.text.isNotEmpty() }
    }
}
