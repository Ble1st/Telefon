package de.ble1st.telefon.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.telecom.Call
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.PhoneAccountSuggestion
import android.telecom.TelecomManager
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * Anrufkonten (SIMs). Bezeichnungen setzt der Netzbetreiber bzw. der Nutzer – sie werden wie
 * Anrufernamen bereinigt. Handle-IDs (je nach Hersteller Subscription-ID oder ICCID) kommen nie
 * ins Log, nur ihre Position in der Liste.
 */
object PhoneAccounts {
    private const val TAG = "Accounts"

    data class Account(
        val handle: PhoneAccountHandle,
        val label: String,
        /** Farbe der SIM in den Systemeinstellungen (ARGB) oder null. */
        val color: Int?,
        val isDefault: Boolean,
        /** Grund, warum Telecom diese SIM vorschlägt (nur bei STATE_SELECT_PHONE_ACCOUNT). */
        val suggestion: Suggestion? = null,
    )

    enum class Suggestion { FREQUENT, INTRA_CARRIER, OTHER }

    fun canRead(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    /** Alle SIMs, mit denen man anrufen kann; leer ohne READ_PHONE_STATE oder bei Fehler. */
    @SuppressLint("MissingPermission") // geprüft in canRead, SecurityException wird trotzdem gefangen
    fun list(context: Context): List<Account> {
        if (!canRead(context)) {
            TLog.w(TAG, "READ_PHONE_STATE fehlt – keine SIM-Liste")
            return emptyList()
        }
        val telecom = context.getSystemService(TelecomManager::class.java)
        return try {
            val default = telecom.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
            telecom.callCapablePhoneAccounts.mapIndexed { i, handle ->
                val account = telecom.getPhoneAccount(handle)
                Account(
                    handle = handle,
                    label = CallerTextSanitizer.sanitizeName(account?.label?.toString().orEmpty(), 24).text.ifEmpty { "SIM ${i + 1}" },
                    color = account?.highlightColor?.takeIf { it != PhoneAccount.NO_HIGHLIGHT_COLOR },
                    isDefault = handle == default,
                )
            }.also { list ->
                TLog.d(TAG, "${list.size} Anrufkonto/-konten, Standard=${list.indexOfFirst { it.isDefault }.takeIf { it >= 0 }?.let { "#${it + 1}" } ?: "fragen"}")
            }
        } catch (e: SecurityException) {
            TLog.w(TAG, "Anrufkonten nicht lesbar", e)
            emptyList()
        }
    }

    /**
     * Auswahl für einen Anruf im Zustand SELECT_PHONE_ACCOUNT. Telecom legt alle wählbaren Konten
     * als `Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS` in die Extras, jedes mit Grund (`REASON_NONE` = kein
     * Vorschlag) – je nach Version in `extras` oder `intentExtras`, daher beide lesen. Fehlt die
     * Liste, gilt die normale Konten-Liste.
     */
    fun choicesFor(context: Context, details: Call.Details): List<Account> {
        val all = list(context)
        val suggestions = listOfNotNull(details.extras, details.intentExtras).firstNotNullOfOrNull { it.suggestions() }.orEmpty()
        val base = if (suggestions.isEmpty()) all else suggestions.map { s ->
            (all.firstOrNull { it.handle == s.phoneAccountHandle } ?: Account(s.phoneAccountHandle, "SIM", null, false))
                .copy(suggestion = reason(s.reason))
        }
        TLog.i(TAG, "SIM-Auswahl: ${base.size} Konten (Telecom-Liste: ${if (suggestions.isEmpty()) "fehlt" else suggestions.size}), " +
            "Gründe ${base.mapIndexed { i, a -> "#${i + 1}=${a.suggestion ?: "keiner"}" }}")
        return base
    }

    private fun Bundle.suggestions(): List<PhoneAccountSuggestion>? =
        runCatching { getParcelableArrayList(Call.EXTRA_SUGGESTED_PHONE_ACCOUNTS, PhoneAccountSuggestion::class.java) }.getOrNull()

    private fun reason(r: Int): Suggestion? = when (r) {
        PhoneAccountSuggestion.REASON_NONE -> null
        PhoneAccountSuggestion.REASON_FREQUENT -> Suggestion.FREQUENT
        PhoneAccountSuggestion.REASON_INTRA_CARRIER -> Suggestion.INTRA_CARRIER
        else -> Suggestion.OTHER
    }
}
