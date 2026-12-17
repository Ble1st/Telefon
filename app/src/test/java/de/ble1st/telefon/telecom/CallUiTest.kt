package de.ble1st.telefon.telecom

import android.telecom.Call
import android.telecom.Connection
import android.telecom.TelecomManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Die SDK-Konstanten werden beim Kompilieren eingesetzt – diese Tests prüfen also die festen Werte
 * in [CallState]/[CallUi] gegen die echten Werte aus android.jar (API 37).
 */
class CallUiTest {
    private fun raw(
        state: Int = Call.STATE_RINGING,
        direction: Int = Call.Details.DIRECTION_INCOMING,
        number: String? = "+49 170 1234567",
        presentation: Int = TelecomManager.PRESENTATION_ALLOWED,
        netName: String? = null,
        netNamePresentation: Int = TelecomManager.PRESENTATION_ALLOWED,
        contact: String? = null,
        caps: Int = 0,
        verification: Int = Connection.VERIFICATION_STATUS_NOT_VERIFIED,
        scheme: String = "tel",
    ) = RawCall(
        id = "TC@1", state = state, direction = direction, handleScheme = scheme, handleNumber = number,
        handlePresentation = presentation, callerDisplayName = netName, callerDisplayNamePresentation = netNamePresentation,
        contactDisplayName = contact, connectTimeMillis = 0, capabilities = caps, verificationStatus = verification,
        disconnectCode = null, disconnectLabel = null,
    )

    @Test
    fun stateConstantsMatchSdk() {
        assertEquals(CallState.NEW, CallState.fromTelecom(Call.STATE_NEW))
        assertEquals(CallState.DIALING, CallState.fromTelecom(Call.STATE_DIALING))
        assertEquals(CallState.RINGING, CallState.fromTelecom(Call.STATE_RINGING))
        assertEquals(CallState.HOLDING, CallState.fromTelecom(Call.STATE_HOLDING))
        assertEquals(CallState.ACTIVE, CallState.fromTelecom(Call.STATE_ACTIVE))
        assertEquals(CallState.DISCONNECTED, CallState.fromTelecom(Call.STATE_DISCONNECTED))
        assertEquals(CallState.SELECT_PHONE_ACCOUNT, CallState.fromTelecom(Call.STATE_SELECT_PHONE_ACCOUNT))
        assertEquals(CallState.CONNECTING, CallState.fromTelecom(Call.STATE_CONNECTING))
        assertEquals(CallState.DISCONNECTING, CallState.fromTelecom(Call.STATE_DISCONNECTING))
        assertEquals(CallState.PULLING_CALL, CallState.fromTelecom(Call.STATE_PULLING_CALL))
        assertEquals(CallState.AUDIO_PROCESSING, CallState.fromTelecom(Call.STATE_AUDIO_PROCESSING))
        assertEquals(CallState.SIMULATED_RINGING, CallState.fromTelecom(Call.STATE_SIMULATED_RINGING))
        assertEquals(CallState.UNKNOWN, CallState.fromTelecom(99))
    }

    @Test
    fun verificationConstantsMatchSdk() {
        assertEquals(NumberVerification.PASSED, NumberVerification.fromTelecom(Connection.VERIFICATION_STATUS_PASSED))
        assertEquals(NumberVerification.FAILED, NumberVerification.fromTelecom(Connection.VERIFICATION_STATUS_FAILED))
        assertEquals(NumberVerification.NOT_VERIFIED, NumberVerification.fromTelecom(Connection.VERIFICATION_STATUS_NOT_VERIFIED))
    }

    @Test
    fun capabilityAndDirectionConstantsMatchSdk() {
        val ui = CallUi.from(raw(caps = Call.Details.CAPABILITY_HOLD or Call.Details.CAPABILITY_MUTE, direction = Call.Details.DIRECTION_OUTGOING))
        assertTrue(ui.canHold)
        assertTrue(ui.canMute)
        assertEquals(CallDirection.OUTGOING, ui.direction)
        assertFalse(CallUi.from(raw(caps = Call.Details.CAPABILITY_SUPPORT_HOLD)).canHold)
        assertEquals(CallDirection.INCOMING, CallUi.from(raw()).direction)
        assertEquals(CallDirection.UNKNOWN, CallUi.from(raw(direction = Call.Details.DIRECTION_UNKNOWN)).direction)
    }

    @Test
    fun numberIsSanitized() {
        assertEquals("+491701234567", CallUi.from(raw()).number)
    }

    @Test
    fun restrictedPresentationHidesNumber() {
        val ui = CallUi.from(raw(presentation = TelecomManager.PRESENTATION_RESTRICTED))
        assertEquals("", ui.number)
        assertTrue(ui.numberHidden)
    }

    @Test
    fun contactNameWinsOverNetworkName() {
        assertEquals("Erika", CallUi.from(raw(contact = "Erika", netName = "ACME Corp")).name)
        assertEquals("ACME Corp", CallUi.from(raw(netName = "ACME Corp")).name)
    }

    @Test
    fun networkNameOnlyWhenPresentationAllows() {
        assertNull(CallUi.from(raw(netName = "Geheim", netNamePresentation = TelecomManager.PRESENTATION_RESTRICTED)).name)
    }

    @Test
    fun spoofedNetworkNameIsCleanedAndFlagged() {
        val ui = CallUi.from(raw(netName = "Pаy\u202Epal"))
        assertEquals("Pаypal", ui.name)
        assertTrue(ui.nameSuspicious)
    }

    @Test
    fun blankNamesBecomeNull() {
        assertNull(CallUi.from(raw(contact = "  ", netName = "\u200B")).name)
    }

    @Test
    fun voicemailScheme() {
        assertTrue(CallUi.from(raw(scheme = "voicemail", number = "")).isVoicemail)
    }

    @Test
    fun presentationConstantsMatchSdk() {
        assertEquals(NumberPresentation.ALLOWED, NumberPresentation.fromTelecom(TelecomManager.PRESENTATION_ALLOWED))
        assertEquals(NumberPresentation.RESTRICTED, NumberPresentation.fromTelecom(TelecomManager.PRESENTATION_RESTRICTED))
        assertEquals(NumberPresentation.UNKNOWN, NumberPresentation.fromTelecom(TelecomManager.PRESENTATION_UNKNOWN))
        assertEquals(NumberPresentation.PAYPHONE, NumberPresentation.fromTelecom(TelecomManager.PRESENTATION_PAYPHONE))
        assertEquals(NumberPresentation.UNAVAILABLE, NumberPresentation.fromTelecom(TelecomManager.PRESENTATION_UNAVAILABLE))
        assertEquals(NumberPresentation.PAYPHONE, CallUi.from(raw(presentation = TelecomManager.PRESENTATION_PAYPHONE)).presentation)
    }

    @Test
    fun businessNameOnlyWhenVerifiedAndBelowContact() {
        val base = raw(netName = "Netzname")
        // Verifizierter Geschäftsanruf schlägt den Netz-Namen …
        val business = CallUi.from(base.copy(isBusinessCall = true, assertedDisplayName = "Stadtwerke"))
        assertEquals("Stadtwerke", business.name)
        assertTrue(business.businessVerified)
        // … aber nie den eigenen Kontakt.
        val contact = CallUi.from(base.copy(contactDisplayName = "Erika", isBusinessCall = true, assertedDisplayName = "Stadtwerke"))
        assertEquals("Erika", contact.name)
        assertFalse(contact.businessVerified)
        // Ohne Business-Flag wird der behauptete Name ignoriert.
        val unverified = CallUi.from(base.copy(assertedDisplayName = "Deine Bank"))
        assertEquals("Netzname", unverified.name)
        assertFalse(unverified.businessVerified)
    }

    @Test
    fun conferenceCapabilitiesMatchSdk() {
        val D = Call.Details::class.java
        fun cap(name: String) = D.getField(name).getInt(null)
        val all = listOf(
            "CAPABILITY_MERGE_CONFERENCE", "CAPABILITY_SWAP_CONFERENCE", "CAPABILITY_MANAGE_CONFERENCE",
            "CAPABILITY_SEPARATE_FROM_CONFERENCE", "CAPABILITY_DISCONNECT_FROM_CONFERENCE",
        ).fold(0) { acc, n -> acc or cap(n) }
        val ui = CallUi.from(raw(caps = all).copy(properties = Call.Details.PROPERTY_CONFERENCE or Call.Details.PROPERTY_CROSS_SIM))
        assertTrue(ui.canMerge && ui.canSwap && ui.canManageConference && ui.canSeparate && ui.canDisconnectFromConference)
        assertTrue(ui.isConference)
        assertTrue(ui.isCrossSim)
        // Weiterleiten ist ein anderes Bit (im SDK versteckt) und darf nicht mitgesetzt sein.
        assertFalse(ui.canTransfer || ui.canTransferConsultative)
        val none = CallUi.from(raw())
        assertFalse(none.canMerge || none.canSwap || none.isConference || none.isCrossSim)
    }

    @Test
    fun respondViaTextMatchesSdk() {
        assertTrue(CallUi.from(raw(caps = Call.Details.CAPABILITY_RESPOND_VIA_TEXT)).canRespondViaText)
        assertFalse(CallUi.from(raw(caps = Call.Details.CAPABILITY_MUTE or Call.Details.CAPABILITY_HOLD)).canRespondViaText)
    }

    @Test
    fun rttFlagsMatchSdk() {
        val ui = CallUi.from(raw(caps = Call.Details.CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT).copy(properties = Call.Details.PROPERTY_RTT))
        assertTrue(ui.isRtt && ui.remoteSupportsRtt)
        val none = CallUi.from(raw(caps = Call.Details.CAPABILITY_RESPOND_VIA_TEXT))
        assertFalse(none.isRtt || none.remoteSupportsRtt)
    }

    @Test
    fun conferenceRelationsArePassedThrough() {
        val child = CallUi.from(raw().copy(parentId = "TC@9"))
        assertTrue(child.isConferenceChild)
        val parent = CallUi.from(raw().copy(childIds = listOf("TC@2", "TC@3"), conferenceableIds = listOf("TC@4")))
        assertFalse(parent.isConferenceChild)
        assertEquals(listOf("TC@2", "TC@3"), parent.childIds)
        assertEquals(listOf("TC@4"), parent.conferenceableIds)
    }

    @Test
    fun handleUriOnlyForVisibleTelNumbers() {
        assertEquals("tel:+491701234567", CallUi.from(raw()).handleUri)
        assertNull(CallUi.from(raw(presentation = TelecomManager.PRESENTATION_RESTRICTED)).handleUri)
        assertNull(CallUi.from(raw(scheme = "sip", number = "alice@example.org")).handleUri)
    }
}
