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
    /** `Call.Details.getCallProperties()`. */
    val properties: Int = 0,
    /** Konferenz: id des Konferenz-Anrufs, zu dem dieser gehört. */
    val parentId: String? = null,
    val childIds: List<String> = emptyList(),
    /** Anrufe, mit denen dieser per `conference()` zusammengeführt werden kann. */
    val conferenceableIds: List<String> = emptyList(),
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
    val isConference: Boolean = false,
    val parentId: String? = null,
    val childIds: List<String> = emptyList(),
    val conferenceableIds: List<String> = emptyList(),
    /** Netz kann diese Anrufe (Konferenz) selbst zusammenführen – `mergeConference()`. */
    val canMerge: Boolean = false,
    /** Netz tauscht aktiven und gehaltenen Teil der Konferenz – `swapConference()`. */
    val canSwap: Boolean = false,
    val canManageConference: Boolean = false,
    /** Teilnehmer kann aus der Konferenz gelöst werden (privat weiter) – `splitFromConference()`. */
    val canSeparate: Boolean = false,
    /** Teilnehmer kann einzeln aufgelegt werden. */
    val canDisconnectFromConference: Boolean = false,
    /** Blindes/bestätigtes Weiterleiten (API 37, Fähigkeit im SDK versteckt). */
    val canTransfer: Boolean = false,
    val canTransferConsultative: Boolean = false,
    /** Anruf läuft über die andere SIM (Dual-SIM-Querverbindung). */
    val isCrossSim: Boolean = false,
    /** Ablehnen mit SMS möglich – `Call.reject(true, text)`, die SMS verschickt das System. */
    val canRespondViaText: Boolean = false,
    /** RTT-Sitzung läuft (`PROPERTY_RTT`). */
    val isRtt: Boolean = false,
    /** Gegenseite kann RTT (`CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT`) – dann bieten wir „RTT“ an. */
    val remoteSupportsRtt: Boolean = false,
) {
    /** Gehört zu einer Konferenz – wird nicht als eigener Anruf angezeigt. */
    val isConferenceChild: Boolean get() = parentId != null

    companion object {
        // android.telecom.TelecomManager.PRESENTATION_ALLOWED
        private const val PRESENTATION_ALLOWED = 1
        // android.telecom.Call.Details.DIRECTION_INCOMING / DIRECTION_OUTGOING
        private const val DIRECTION_INCOMING = 0
        private const val DIRECTION_OUTGOING = 1
        // android.telecom.Call.Details.CAPABILITY_HOLD / CAPABILITY_MUTE
        private const val CAPABILITY_HOLD = 0x1
        private const val CAPABILITY_MUTE = 0x40
        // Call.Details.CAPABILITY_RESPOND_VIA_TEXT
        private const val CAPABILITY_RESPOND_VIA_TEXT = 0x20
        // Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT / PROPERTY_RTT
        private const val CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT = 0x10000000
        private const val PROPERTY_RTT = 0x400
        // Call.Details.CAPABILITY_MERGE_CONFERENCE / SWAP_CONFERENCE / MANAGE_CONFERENCE /
        // SEPARATE_FROM_CONFERENCE / DISCONNECT_FROM_CONFERENCE
        private const val CAPABILITY_MERGE_CONFERENCE = 0x4
        private const val CAPABILITY_SWAP_CONFERENCE = 0x8
        private const val CAPABILITY_MANAGE_CONFERENCE = 0x80
        private const val CAPABILITY_SEPARATE_FROM_CONFERENCE = 0x1000
        private const val CAPABILITY_DISCONNECT_FROM_CONFERENCE = 0x2000
        // Call.Details.CAPABILITY_TRANSFER / _CONSULTATIVE – im SDK @hide, Werte aus Call.java (API 37)
        const val CAPABILITY_TRANSFER = 0x04000000
        const val CAPABILITY_TRANSFER_CONSULTATIVE = 0x08000000
        // Call.Details.PROPERTY_CONFERENCE / PROPERTY_CROSS_SIM
        private const val PROPERTY_CONFERENCE = 0x1
        private const val PROPERTY_CROSS_SIM = 0x4000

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
                isConference = raw.properties and PROPERTY_CONFERENCE != 0,
                parentId = raw.parentId,
                childIds = raw.childIds,
                conferenceableIds = raw.conferenceableIds,
                canMerge = raw.capabilities and CAPABILITY_MERGE_CONFERENCE != 0,
                canSwap = raw.capabilities and CAPABILITY_SWAP_CONFERENCE != 0,
                canManageConference = raw.capabilities and CAPABILITY_MANAGE_CONFERENCE != 0,
                canSeparate = raw.capabilities and CAPABILITY_SEPARATE_FROM_CONFERENCE != 0,
                canDisconnectFromConference = raw.capabilities and CAPABILITY_DISCONNECT_FROM_CONFERENCE != 0,
                canTransfer = raw.capabilities and CAPABILITY_TRANSFER != 0,
                canTransferConsultative = raw.capabilities and CAPABILITY_TRANSFER_CONSULTATIVE != 0,
                isCrossSim = raw.properties and PROPERTY_CROSS_SIM != 0,
                canRespondViaText = raw.capabilities and CAPABILITY_RESPOND_VIA_TEXT != 0,
                isRtt = raw.properties and PROPERTY_RTT != 0,
                remoteSupportsRtt = raw.capabilities and CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT != 0,
            )
        }

        private fun String?.clean(): CallerTextSanitizer.Result? =
            this?.let { CallerTextSanitizer.sanitizeName(it) }?.takeIf { it.text.isNotEmpty() }
    }
}
