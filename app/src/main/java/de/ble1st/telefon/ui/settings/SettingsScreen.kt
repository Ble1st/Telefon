package de.ble1st.telefon.ui.settings

import android.telecom.TelecomManager
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.data.TelefonStore
import de.ble1st.telefon.ui.common.ExternalActions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import de.ble1st.telefon.BuildConfig
import de.ble1st.telefon.R
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.telecom.TelecomStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenScreening: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenLizenzen: () -> Unit,
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<TelecomStatus?>(null) }
    // Nach Rückkehr aus den System-Einstellungen (Standard-Apps) neu lesen.
    LifecycleResumeEffect(Unit) {
        status = runCatching { TelecomStatus.read(context) }
            .onFailure { TLog.e("Settings", "TelecomStatus nicht lesbar", it) }
            .getOrNull()
        TLog.d("Settings", "Status gelesen: dialer=${status?.holdsDialerRole} screening=${status?.holdsScreeningRole} fsi=${status?.canUseFullScreenIntent}")
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionHeader(R.string.settings_section_status)
            StatusItem(R.string.settings_default_dialer, status?.holdsDialerRole)
            StatusItem(R.string.settings_screening, status?.holdsScreeningRole)
            StatusItem(R.string.settings_fsi, status?.canUseFullScreenIntent)
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_setup_summary)) },
                leadingContent = { Icon(Icons.Filled.Tune, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenSetup),
            ) { Text(stringResource(R.string.settings_setup)) }

            SectionHeader(R.string.settings_section_calls)
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_blocked_summary)) },
                leadingContent = { Icon(Icons.Filled.Block, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenBlocked),
            ) { Text(stringResource(R.string.blocked_title)) }
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_screening_rules_summary)) },
                leadingContent = { Icon(Icons.Filled.FilterAlt, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenScreening),
            ) { Text(stringResource(R.string.screening_title)) }
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_templates_summary)) },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenTemplates),
            ) { Text(stringResource(R.string.templates_title)) }

            SectionHeader(R.string.settings_section_incall)
            val prefs by TelefonStore.prefs.collectAsStateWithLifecycle()
            SwitchItem(R.string.settings_vibrate_connect, R.string.settings_vibrate_connect_summary, Icons.Filled.Vibration, prefs.vibrateOnConnect) {
                TelefonStore.setVibrateOnConnect(it)
            }
            SwitchItem(R.string.settings_proximity, R.string.settings_proximity_summary, Icons.Filled.Sensors, prefs.proximity) {
                TelefonStore.setProximity(it)
            }

            SectionHeader(R.string.settings_section_system)
            LinkItem(R.string.settings_system_calls, R.string.settings_system_calls_summary, Icons.Filled.Settings) {
                ExternalActions.telecomSettings(context, TelecomManager.ACTION_SHOW_CALL_SETTINGS)
            }
            LinkItem(R.string.settings_system_sim, R.string.settings_system_sim_summary, Icons.Filled.SimCard) {
                ExternalActions.telecomSettings(context, TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS)
            }
            LinkItem(R.string.settings_system_accessibility, R.string.settings_system_accessibility_summary, Icons.Filled.Accessibility) {
                ExternalActions.telecomSettings(context, TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS)
            }

            SectionHeader(R.string.settings_section_diagnosis)
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_logs_summary)) },
                leadingContent = { Icon(Icons.Filled.Terminal, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenLogs),
            ) { Text(stringResource(R.string.settings_logs)) }

            SectionHeader(R.string.settings_section_about)
            ListItem(
                supportingContent = { Text(stringResource(R.string.settings_license)) },
                leadingContent = { Icon(Icons.Filled.Info, contentDescription = null) },
            ) { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) }
            ListItem(
                leadingContent = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onOpenLizenzen),
            ) { Text(stringResource(R.string.lizenzen_title)) }
        }
    }
}

@Composable
private fun SectionHeader(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchItem(title: Int, summary: Int, icon: ImageVector, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        supportingContent = { Text(stringResource(summary)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    ) { Text(stringResource(title)) }
}

@Composable
private fun LinkItem(title: Int, summary: Int, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        supportingContent = { Text(stringResource(summary)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    ) { Text(stringResource(title)) }
}

@Composable
private fun StatusItem(title: Int, value: Boolean?) {
    val yes = value == true
    ListItem(
        supportingContent = { Text(stringResource(if (yes) R.string.status_yes else R.string.status_no)) },
        leadingContent = {
            Icon(
                if (yes) Icons.Filled.CheckCircle else Icons.Filled.RemoveCircleOutline,
                contentDescription = null,
                tint = if (yes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        },
    ) { Text(stringResource(title)) }
}
