package de.ble1st.telefon.telecom

import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.Connection
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import de.ble1st.telefon.contacts.ContactNameCache
import de.ble1st.telefon.data.TelefonStore
import de.ble1st.telefon.dial.EmergencyGuard
import de.ble1st.telefon.log.Redact
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.screening.Decision
import de.ble1st.telefon.screening.RuleAction
import de.ble1st.telefon.screening.ScreeningInput
import de.ble1st.telefon.screening.ScreeningPolicy
import de.ble1st.telefon.security.CallerTextSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Anruf-Filter (ROLE_CALL_SCREENING) mit den Regeln aus [ScreeningPolicy].
 *
 * Grundsätze: Ausgehende Anrufe werden sofort durchgelassen. Notrufnummern und Anrufe kurz nach
 * einem eigenen Notruf werden nie gefiltert. Alles, was schiefgeht (Datenbank, Zeitlimit,
 * Ausnahme), endet in **Durchlassen** – ein verlorener Anruf wiegt schwerer als ein Spam-Anruf.
 * Gesperrte Nummern (Sperrliste des Systems) erledigt Telecom selbst, bevor dieser Dienst gefragt wird.
 */
class TelefonScreeningService : CallScreeningService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onScreenCall(callDetails: Call.Details) {
        val answered = AtomicBoolean(false)
        // Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
        @Suppress("TooGenericExceptionCaught")
        fun respond(decision: Decision) {
            if (!answered.compareAndSet(false, true)) return
            try {
                respondToCall(callDetails, response(decision.action))
                TLog.i(TAG, "Antwort id=${callDetails.id}: ${decision.action} – ${decision.reason}")
            } catch (t: Throwable) {
                TLog.e(TAG, "respondToCall fehlgeschlagen", t)
            }
        }
        try {
            TLog.i(TAG, "onScreenCall: ${CallDescriber.details(callDetails)}")
            if (callDetails.callDirection != Call.Details.DIRECTION_INCOMING) {
                respond(Decision(RuleAction.ALLOW, "ausgehend"))
                return
            }
        } catch (t: Throwable) {
            TLog.e(TAG, "Vorprüfung fehlgeschlagen", t)
            respond(Decision(RuleAction.ALLOW, "Fehler in der Vorprüfung"))
            return
        }
        scope.launch {
            val decision = try {
                withTimeoutOrNull(DECISION_TIMEOUT_MS) { decide(callDetails) }
                    ?: Decision(RuleAction.ALLOW, "Zeitlimit ${DECISION_TIMEOUT_MS} ms überschritten")
            } catch (t: Throwable) {
                TLog.e(TAG, "Entscheidung fehlgeschlagen – lasse durch", t)
                Decision(RuleAction.ALLOW, "Fehler: ${t.javaClass.simpleName}")
            }
            respond(decision)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun decide(details: Call.Details): Decision {
        val config = TelefonStore.screeningNow(this)
        val allowed = details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED
        val number = if (allowed) CallerTextSanitizer.sanitizeNumber(details.handle?.schemeSpecificPart) else ""
        // Notruf-Kontext zuerst und unabhängig davon, ob überhaupt Regeln aktiv sind.
        val emergency = (number.isNotEmpty() && EmergencyGuard.isEmergency(this, number)) || EmergencyGuard.recentEmergencyCall(this)
        if (!config.anyActive && !emergency) return Decision(RuleAction.ALLOW, "keine Regeln aktiv")
        val isContact = ContactNameCache.isContact(this, number)
        val input = ScreeningInput(
            number = number,
            numberHidden = number.isEmpty(),
            isContact = isContact,
            verificationFailed = details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED,
            emergencyContext = emergency,
        )
        TLog.d(TAG, "Prüfe ${Redact.number(number)}: Kontakt=$isContact gefälscht=${input.verificationFailed} Notruf-Kontext=$emergency")
        return ScreeningPolicy.decide(input, config, countryCode())
    }

    /** Ländervorwahl aus dem Netz bzw. der SIM, damit „0900“ auch „+49900…“ trifft. */
    private fun countryCode(): String? {
        val tm = getSystemService(TelephonyManager::class.java)
        val iso = tm.networkCountryIso.ifEmpty { tm.simCountryIso }.uppercase()
        return COUNTRY_CODES[iso]
    }

    private fun response(action: RuleAction): CallResponse = when (action) {
        RuleAction.ALLOW -> CallResponse.Builder().build()
        RuleAction.SILENCE -> CallResponse.Builder().setSilenceCall(true).build()
        // Abgewiesen: erscheint als „Blockiert“ in der Anrufliste, aber ohne Verpasst-Benachrichtigung.
        RuleAction.REJECT -> CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(true)
            .build()
    }

    private companion object {
        const val TAG = "Screening"
        /** Telecom wartet ca. 5 s auf die Antwort; darunter bleiben. */
        const val DECISION_TIMEOUT_MS = 3_000L

        /** Nur die Länder, für die nationale Vorwahl-Regeln (0…) sinnvoll sind; sonst gilt die Regel wörtlich. */
        val COUNTRY_CODES = mapOf(
            "DE" to "49", "AT" to "43", "CH" to "41", "NL" to "31", "BE" to "32", "FR" to "33",
            "IT" to "39", "ES" to "34", "PL" to "48", "CZ" to "420", "DK" to "45", "LU" to "352", "GB" to "44",
        )
    }
}
