package de.ble1st.telefon.telecom

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent

/**
 * Rollen über [RoleManager] – die einzige verlässliche Quelle (TelecomManager.getDefaultDialerPackage
 * wird nur zusätzlich protokolliert; Nachrichten hat bei Samsung gesehen, dass ältere Wege hinterherhinken).
 */
object DialerRoles {
    fun roleManager(context: Context): RoleManager = context.getSystemService(RoleManager::class.java)

    fun isAvailable(context: Context, role: String): Boolean = roleManager(context).isRoleAvailable(role)

    fun isHeld(context: Context, role: String): Boolean = roleManager(context).isRoleHeld(role)

    fun requestIntent(context: Context, role: String): Intent = roleManager(context).createRequestRoleIntent(role)

    fun name(role: String): String = when (role) {
        RoleManager.ROLE_DIALER -> "DIALER"
        RoleManager.ROLE_CALL_SCREENING -> "CALL_SCREENING"
        else -> role
    }
}
