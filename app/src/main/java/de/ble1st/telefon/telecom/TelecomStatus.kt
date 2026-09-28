package de.ble1st.telefon.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import de.ble1st.telefon.log.Redact

/**
 * Momentaufnahme dessen, was für eine Standard-Telefon-App zählt – für den Log-Kopf und später die
 * Einstellungen. Liest nur, fordert nichts an; fehlende Berechtigungen werden als solche gemeldet.
 */
data class TelecomStatus(
    val holdsDialerRole: Boolean,
    val holdsScreeningRole: Boolean,
    val defaultDialerPackage: String?,
    val systemDialerPackage: String?,
    val voiceCapable: Boolean,
    val activeModemCount: Int,
    val phoneAccounts: List<String>?,
    val canUseFullScreenIntent: Boolean,
    val interruptionFilter: String,
    val permissions: Map<String, Boolean>,
) {
    fun missingPermissions(): List<String> = permissions.filterValues { !it }.keys.toList()

    fun describe(): String = buildString {
        appendLine("Rolle DIALER: $holdsDialerRole, Rolle CALL_SCREENING: $holdsScreeningRole")
        appendLine("Standard-Dialer laut Telecom: $defaultDialerPackage, System-Dialer: $systemDialerPackage")
        appendLine("Sprachtelefonie: $voiceCapable, aktive Modems: $activeModemCount")
        appendLine("PhoneAccounts: ${phoneAccounts?.joinToString(" · ")?.ifEmpty { "keine" } ?: "unbekannt (READ_PHONE_STATE fehlt)"}")
        appendLine("Full-Screen-Intent erlaubt: $canUseFullScreenIntent, Bitte nicht stören: $interruptionFilter")
        append("Berechtigungen: ${permissions.entries.joinToString { "${it.key.substringAfterLast('.')}=${if (it.value) "ja" else "nein"}" }}")
    }

    companion object {
        /** Was die App ab Phase 1 braucht – hier nur zum Protokollieren des Stands. */
        val RELEVANT_PERMISSIONS = listOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.POST_NOTIFICATIONS,
        )

        fun read(context: Context): TelecomStatus {
            val roles = context.getSystemService(RoleManager::class.java)
            val telecom = context.getSystemService(TelecomManager::class.java)
            val telephony = context.getSystemService(TelephonyManager::class.java)
            val notifications = context.getSystemService(NotificationManager::class.java)
            val hasPhoneState = context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

            // Berechtigung wird oben geprüft; SecurityException trotzdem gefangen (Rolle entzogen o. Ä.).
            @SuppressLint("MissingPermission")
            val accounts = if (!hasPhoneState) null else try {
                telecom.callCapablePhoneAccounts.map { handle ->
                    val account = telecom.getPhoneAccount(handle)
                    // Die Handle-ID ist bei SIM-Konten je nach Hersteller die Subscription-ID oder
                    // die ICCID – beides gehört nicht ins Log, daher nur als Sitzungs-Hash.
                    "${handle.componentName.shortClassName}/${Redact.name(handle.id)} \"${account?.label}\""
                }
            } catch (e: SecurityException) {
                null
            }

            return TelecomStatus(
                holdsDialerRole = roles.isRoleHeld(RoleManager.ROLE_DIALER),
                holdsScreeningRole = roles.isRoleHeld(RoleManager.ROLE_CALL_SCREENING),
                defaultDialerPackage = telecom.defaultDialerPackage,
                systemDialerPackage = telecom.systemDialerPackage,
                voiceCapable = telephony.isDeviceVoiceCapable,
                activeModemCount = telephony.activeModemCount,
                phoneAccounts = accounts,
                canUseFullScreenIntent = notifications.canUseFullScreenIntent(),
                interruptionFilter = interruptionFilterName(notifications.currentInterruptionFilter),
                permissions = RELEVANT_PERMISSIONS.associateWith {
                    context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                },
            )
        }

        private fun interruptionFilterName(filter: Int): String = when (filter) {
            NotificationManager.INTERRUPTION_FILTER_ALL -> "aus (ALL)"
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> "PRIORITY"
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> "ALARMS"
            NotificationManager.INTERRUPTION_FILTER_NONE -> "NONE"
            else -> "UNKNOWN($filter)"
        }
    }
}
