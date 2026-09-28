package de.ble1st.telefon.ui.blocking

import android.app.role.RoleManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.R
import de.ble1st.telefon.data.TelefonStore
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.screening.RuleAction
import de.ble1st.telefon.screening.ScreeningConfig
import de.ble1st.telefon.screening.ScreeningPolicy
import de.ble1st.telefon.telecom.DialerRoles

/** Regeln des Anruf-Filters: unterdrückt / unbekannt / gefälscht und Vorwahl-Regeln. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreeningRulesScreen(onBack: () -> Unit, onOpenSetup: () -> Unit) {
    val context = LocalContext.current
    val config by TelefonStore.screening.collectAsStateWithLifecycle()
    var screeningRole by remember { mutableStateOf(true) }
    var showAdd by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        screeningRole = runCatching { DialerRoles.isHeld(context, RoleManager.ROLE_CALL_SCREENING) }.getOrDefault(false)
        onPauseOrDispose { }
    }
    val cfg = config ?: ScreeningConfig()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.screening_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (!screeningRole) {
                item {
                    ListItem(
                        supportingContent = { Text(stringResource(R.string.screening_role_missing)) },
                        modifier = Modifier.padding(horizontal = 0.dp),
                        trailingContent = { TextButton(onClick = onOpenSetup) { Text(stringResource(R.string.settings_setup)) } },
                    ) { Text(stringResource(R.string.screening_role_missing_title), color = MaterialTheme.colorScheme.error) }
                }
            }
            item {
                Text(
                    stringResource(R.string.screening_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            item { RuleRow(R.string.screening_rule_hidden, R.string.screening_rule_hidden_body, cfg.hidden) { TelefonStore.setRule(TelefonStore.Rule.HIDDEN, it) } }
            item { RuleRow(R.string.screening_rule_unknown, R.string.screening_rule_unknown_body, cfg.unknown) { TelefonStore.setRule(TelefonStore.Rule.UNKNOWN, it) } }
            item { RuleRow(R.string.screening_rule_spoofed, R.string.screening_rule_spoofed_body, cfg.spoofed) { TelefonStore.setRule(TelefonStore.Rule.SPOOFED, it) } }
            item {
                ListItem(
                    supportingContent = { Text(stringResource(R.string.screening_prefixes_body)) },
                    trailingContent = {
                        IconButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.screening_prefix_add)) }
                    },
                ) { Text(stringResource(R.string.screening_prefixes), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            }
            items(cfg.prefixes, key = { it.id }) { rule ->
                ListItem(
                    supportingContent = { Text(stringResource(actionLabel(rule.action))) },
                    trailingContent = {
                        IconButton(onClick = { TelefonStore.removePrefix(rule.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    },
                ) { Text(rule.prefix) }
            }
        }
    }

    if (showAdd) {
        AddPrefixDialog(
            onDismiss = { showAdd = false },
            onAdd = { prefix, action ->
                showAdd = false
                TLog.i("ScreeningUi", "Vorwahl-Regel hinzufügen (${prefix.length} Zeichen, $action)")
                TelefonStore.addPrefix(ScreeningPolicy.normalize(prefix), action)
            },
        )
    }
}

@Composable
private fun RuleRow(title: Int, body: Int, value: RuleAction, onChange: (RuleAction) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ActionChooser(value, onChange)
    }
}

@Composable
private fun ActionChooser(value: RuleAction, onChange: (RuleAction) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        RuleAction.entries.forEachIndexed { i, action ->
            SegmentedButton(
                selected = value == action,
                onClick = { if (value != action) onChange(action) },
                shape = SegmentedButtonDefaults.itemShape(i, RuleAction.entries.size),
            ) { Text(stringResource(actionLabel(action))) }
        }
    }
}

private fun actionLabel(action: RuleAction): Int = when (action) {
    RuleAction.ALLOW -> R.string.screening_action_allow
    RuleAction.SILENCE -> R.string.screening_action_silence
    RuleAction.REJECT -> R.string.screening_action_reject
}

@Composable
private fun AddPrefixDialog(onDismiss: () -> Unit, onAdd: (String, RuleAction) -> Unit) {
    var text by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(RuleAction.REJECT) }
    val valid = ScreeningPolicy.isValidPrefix(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.screening_prefix_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(24) },
                    label = { Text(stringResource(R.string.screening_prefix)) },
                    supportingText = { Text(stringResource(R.string.screening_prefix_hint)) },
                    isError = text.isNotEmpty() && !valid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                )
                // „Aus“ ergibt für eine neue Regel keinen Sinn – nur Stumm/Abweisen.
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val choices = listOf(RuleAction.SILENCE, RuleAction.REJECT)
                    choices.forEachIndexed { i, a ->
                        SegmentedButton(
                            selected = action == a,
                            onClick = { action = a },
                            shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                        ) { Text(stringResource(actionLabel(a))) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(text, action) }, enabled = valid) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
