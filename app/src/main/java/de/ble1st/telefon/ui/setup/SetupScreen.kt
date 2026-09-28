package de.ble1st.telefon.ui.setup

import android.app.role.RoleManager
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.ble1st.telefon.R
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.DialerRoles
import de.ble1st.telefon.telecom.TelecomStatus

private const val TAG = "Setup"

/**
 * Einrichtung: 1. Standard-Telefon-App, 2. Anruf-Filter, 3. fehlende Berechtigungen, 4. Vollbild bei
 * Anrufen. Jeder Schritt zeigt seinen Stand, der nach jeder Rückkehr neu gelesen wird – die Rolle
 * kann auch außerhalb der App (Einstellungen → Standard-Apps) wechseln.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<TelecomStatus?>(null) }
    fun refresh(reason: String) {
        status = runCatching { TelecomStatus.read(context) }
            .onFailure { TLog.e(TAG, "Status nicht lesbar", it) }
            .getOrNull()
        TLog.i(TAG, "Status ($reason): dialer=${status?.holdsDialerRole} screening=${status?.holdsScreeningRole} " +
            "fsi=${status?.canUseFullScreenIntent} fehlend=${status?.missingPermissions()}")
    }
    LifecycleResumeEffect(Unit) {
        refresh("resume")
        onPauseOrDispose { }
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        TLog.i(TAG, "Rollen-Dialog beendet, resultCode=${result.resultCode}")
        refresh("nach Rollen-Dialog")
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        TLog.i(TAG, "Berechtigungs-Dialog: ${granted.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" }}")
        refresh("nach Berechtigungen")
    }

    fun requestRole(role: String) {
        if (!DialerRoles.isAvailable(context, role)) {
            TLog.w(TAG, "Rolle ${DialerRoles.name(role)} auf diesem Gerät nicht verfügbar")
            return
        }
        TLog.i(TAG, "Fordere Rolle ${DialerRoles.name(role)} an")
        roleLauncher.launch(DialerRoles.requestIntent(context, role))
    }

    // Zurück-Geste zählt wie „Später“ – sonst käme die Einrichtung bei jedem Fortsetzen wieder.
    BackHandler {
        TLog.i(TAG, "Einrichtung per Zurück verlassen (dialer=${status?.holdsDialerRole})")
        onDone()
    }

    val s = status
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.setup_title)) }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.setup_intro), style = MaterialTheme.typography.bodyLarge)

            Step(
                number = 1,
                title = stringResource(R.string.setup_dialer_title),
                body = stringResource(R.string.setup_dialer_body),
                done = s?.holdsDialerRole == true,
                action = stringResource(R.string.setup_dialer_action),
                onAction = { requestRole(RoleManager.ROLE_DIALER) },
            )
            Step(
                number = 2,
                title = stringResource(R.string.setup_screening_title),
                body = stringResource(R.string.setup_screening_body),
                done = s?.holdsScreeningRole == true,
                action = stringResource(R.string.setup_screening_action),
                onAction = { requestRole(RoleManager.ROLE_CALL_SCREENING) },
            )
            val missing = s?.missingPermissions().orEmpty()
            Step(
                number = 3,
                title = stringResource(R.string.setup_permissions_title),
                body = stringResource(R.string.setup_permissions_body),
                done = s != null && missing.isEmpty(),
                action = stringResource(R.string.setup_permissions_action),
                onAction = {
                    TLog.i(TAG, "Fordere Berechtigungen an: ${missing.map { it.substringAfterLast('.') }}")
                    permissionLauncher.launch(missing.toTypedArray())
                },
            )
            Step(
                number = 4,
                title = stringResource(R.string.setup_fsi_title),
                body = stringResource(R.string.setup_fsi_body),
                done = s?.canUseFullScreenIntent == true,
                action = stringResource(R.string.setup_fsi_action),
                onAction = {
                    TLog.i(TAG, "Öffne Einstellung für Vollbild-Benachrichtigungen")
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri()),
                        )
                    }.onFailure { TLog.e(TAG, "Einstellung nicht zu öffnen", it) }
                },
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    TLog.i(TAG, "Einrichtung verlassen (dialer=${s?.holdsDialerRole})")
                    onDone()
                }) {
                    Text(stringResource(if (s?.holdsDialerRole == true) R.string.setup_done else R.string.setup_later))
                }
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, body: String, done: Boolean, action: String, onAction: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = stringResource(if (done) R.string.status_yes else R.string.status_no),
                    tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text("$number. $title", style = MaterialTheme.typography.titleMedium)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            if (!done) {
                Button(onClick = onAction, modifier = Modifier.padding(top = 12.dp).align(Alignment.End)) { Text(action) }
            }
        }
    }
}
