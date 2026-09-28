package de.ble1st.telefon.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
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
