package de.ble1st.telefon.telecom

import android.os.Bundle
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.Connection
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import de.ble1st.telefon.log.Redact

/**
 * Macht aus Telecom-Objekten Logzeilen – vollständig, aber geschwärzt. Nie `Call.toString()` oder
 * `Details.toString()` loggen: Die enthalten den Handle im Klartext (je nach Build) und die Extras.
 */
object CallDescriber {
    fun details(d: Call.Details): String = buildString {
        append("id=").append(d.id)
        append(" state=").append(CallState.fromTelecom(d.state))
        append(" dir=").append(direction(d.callDirection))
        append(" handle=").append(Redact.uri(d.handle?.toString()))
        append(" pres=").append(presentation(d.handlePresentation))
        append(" netName=").append(Redact.name(d.callerDisplayName)).append("/").append(presentation(d.callerDisplayNamePresentation))
        append(" contact=").append(Redact.name(d.contactDisplayName))
        append(" photo=").append(d.contactPhotoUri != null)
        d.extras?.let { x ->
            if (x.containsKey(Call.EXTRA_IS_BUSINESS_CALL)) append(" business=").append(x.getBoolean(Call.EXTRA_IS_BUSINESS_CALL))
            if (x.containsKey(Call.EXTRA_ASSERTED_DISPLAY_NAME)) append(" asserted=").append(Redact.name(x.getString(Call.EXTRA_ASSERTED_DISPLAY_NAME)))
            if (x.containsKey(Call.EXTRA_SILENT_RINGING_REQUESTED)) append(" silentRinging=").append(x.getBoolean(Call.EXTRA_SILENT_RINGING_REQUESTED))
            if (x.containsKey(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB)) append(" dndSuppressed=").append(x.getBoolean(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB))
        }
        append(" account=").append(account(d.accountHandle))
        append(" verif=").append(NumberVerification.fromTelecom(d.callerNumberVerificationStatus))
        append(" created=").append(d.creationTimeMillis)
        append(" connect=").append(d.connectTimeMillis)
        append(" video=").append(d.videoState)
        append(" ").append(Call.Details.capabilitiesToString(d.callCapabilities))
        append(" ").append(Call.Details.propertiesToString(d.callProperties))
        d.disconnectCause?.let { if (it.code != DisconnectCause.UNKNOWN || d.state == Call.STATE_DISCONNECTED) append(" disconnect=").append(disconnect(it)) }
        append(" extras=").append(keys(d.extras))
        append(" intentExtras=").append(keys(d.intentExtras))
    }

    /** Mit [call] zusätzlich Konferenz-Beziehungen (Eltern, Kinder, zusammenführbar). */
    fun raw(d: Call.Details, call: Call? = null): RawCall = RawCall(
        id = d.id,
        state = d.state,
        direction = d.callDirection,
        handleScheme = d.handle?.scheme,
        handleNumber = d.handle?.schemeSpecificPart,
        handlePresentation = d.handlePresentation,
        callerDisplayName = d.callerDisplayName,
        callerDisplayNamePresentation = d.callerDisplayNamePresentation,
        contactDisplayName = d.contactDisplayName,
        connectTimeMillis = d.connectTimeMillis,
        capabilities = d.callCapabilities,
        verificationStatus = d.callerNumberVerificationStatus,
        disconnectCode = d.disconnectCause?.code,
        disconnectLabel = d.disconnectCause?.label?.toString(),
        contactPhotoUri = d.contactPhotoUri?.toString(),
        assertedDisplayName = d.extras?.getString(Call.EXTRA_ASSERTED_DISPLAY_NAME),
        isBusinessCall = d.extras?.getBoolean(Call.EXTRA_IS_BUSINESS_CALL, false) == true,
        silentRingingRequested = d.extras?.getBoolean(Call.EXTRA_SILENT_RINGING_REQUESTED, false) == true,
        suppressedByDnd = d.extras?.takeIf { it.containsKey(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB) }
            ?.getBoolean(Call.EXTRA_IS_SUPPRESSED_BY_DO_NOT_DISTURB),
        properties = d.callProperties,
        parentId = call?.parent?.details?.id,
        childIds = call?.children?.map { it.details.id }.orEmpty(),
        conferenceableIds = call?.conferenceableCalls?.map { it.details.id }.orEmpty(),
    )

    /** Code + Grund (technisches Kürzel wie "REMOTE_HANGUP"); Label/Beschreibung laufen durch das Sicherheitsnetz. */
    fun disconnect(c: DisconnectCause): String =
        "${disconnectCode(c.code)}(reason=${c.reason}, label=\"${c.label}\", tone=${c.tone})"

    fun disconnectCode(code: Int): String = when (code) {
        DisconnectCause.UNKNOWN -> "UNKNOWN"
        DisconnectCause.ERROR -> "ERROR"
        DisconnectCause.LOCAL -> "LOCAL"
        DisconnectCause.REMOTE -> "REMOTE"
        DisconnectCause.CANCELED -> "CANCELED"
        DisconnectCause.MISSED -> "MISSED"
        DisconnectCause.REJECTED -> "REJECTED"
        DisconnectCause.BUSY -> "BUSY"
        DisconnectCause.RESTRICTED -> "RESTRICTED"
        DisconnectCause.OTHER -> "OTHER"
        DisconnectCause.CONNECTION_MANAGER_NOT_SUPPORTED -> "CONNECTION_MANAGER_NOT_SUPPORTED"
        DisconnectCause.ANSWERED_ELSEWHERE -> "ANSWERED_ELSEWHERE"
        DisconnectCause.CALL_PULLED -> "CALL_PULLED"
        else -> "CODE_$code"
    }

    fun account(handle: PhoneAccountHandle?): String =
        if (handle == null) "null" else "${handle.componentName.shortClassName}/${Redact.name(handle.id)}"

    fun endpoint(e: CallEndpoint?): String =
        if (e == null) "null" else "${endpointType(e.endpointType)}(\"${e.endpointName}\")"

    fun endpointType(type: Int): String = when (type) {
        CallEndpoint.TYPE_EARPIECE -> "EARPIECE"
        CallEndpoint.TYPE_BLUETOOTH -> "BLUETOOTH"
        CallEndpoint.TYPE_WIRED_HEADSET -> "WIRED_HEADSET"
        CallEndpoint.TYPE_SPEAKER -> "SPEAKER"
        CallEndpoint.TYPE_STREAMING -> "STREAMING"
        else -> "UNKNOWN($type)"
    }

    /** Nur die Schlüssel – Werte können Nummern, Namen oder Kennungen enthalten. */
    fun keys(b: Bundle?): String = if (b == null || b.isEmpty) "[]" else b.keySet().sorted().joinToString(prefix = "[", postfix = "]")

    fun direction(d: Int): String = when (d) {
        Call.Details.DIRECTION_INCOMING -> "IN"
        Call.Details.DIRECTION_OUTGOING -> "OUT"
        else -> "UNKNOWN"
    }

    fun presentation(p: Int): String = when (p) {
        TelecomManager.PRESENTATION_ALLOWED -> "ALLOWED"
        TelecomManager.PRESENTATION_RESTRICTED -> "RESTRICTED"
        TelecomManager.PRESENTATION_UNKNOWN -> "UNKNOWN"
        TelecomManager.PRESENTATION_PAYPHONE -> "PAYPHONE"
        TelecomManager.PRESENTATION_UNAVAILABLE -> "UNAVAILABLE"
        else -> "P$p"
    }

    fun verification(status: Int): String = when (status) {
        Connection.VERIFICATION_STATUS_PASSED -> "PASSED"
        Connection.VERIFICATION_STATUS_FAILED -> "FAILED"
        else -> "NOT_VERIFIED"
    }
}
