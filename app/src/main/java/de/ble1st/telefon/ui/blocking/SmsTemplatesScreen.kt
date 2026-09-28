package de.ble1st.telefon.ui.blocking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.R
import de.ble1st.telefon.data.SmsTemplateEntity
import de.ble1st.telefon.data.TelefonStore

/** Eigene Antworten für „Mit Nachricht ablehnen“. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsTemplatesScreen(onBack: () -> Unit) {
    val templates by TelefonStore.templates.collectAsStateWithLifecycle()
    // null = geschlossen, id 0 = neue Vorlage
    var editing by remember { mutableStateOf<SmsTemplateEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.templates_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = SmsTemplateEntity(id = 0, text = "", position = templates.size) }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.templates_add))
            }
        },
    ) { padding ->
        if (templates.isEmpty()) {
            androidx.compose.foundation.layout.Box(Modifier.padding(padding)) { CenterHint(stringResource(R.string.templates_empty)) }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item {
                    Text(
                        stringResource(R.string.templates_explanation),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(templates, key = { it.id }) { t ->
                    ListItem(
                        modifier = Modifier.clickable { editing = t },
                        trailingContent = {
                            IconButton(onClick = { TelefonStore.deleteTemplate(t.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                            }
                        },
                    ) { Text(t.text) }
                }
            }
        }
    }

    editing?.let { t ->
        TemplateDialog(
            initial = t.text,
            onDismiss = { editing = null },
            onSave = { text ->
                editing = null
                if (t.id == 0L) TelefonStore.addTemplate(text) else TelefonStore.updateTemplate(t.id, text)
            },
        )
    }
}

@Composable
private fun TemplateDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val clean = text.replace(Regex("\\s+"), " ").trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.isEmpty()) R.string.templates_add else R.string.templates_edit)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(TelefonStore.MAX_TEMPLATE_LENGTH) },
                supportingText = { Text("${text.length}/${TelefonStore.MAX_TEMPLATE_LENGTH}") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(clean) }, enabled = clean.isNotEmpty()) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
