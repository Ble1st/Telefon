package de.ble1st.telefon.ui.blocking

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.ble1st.telefon.R
import de.ble1st.telefon.blocked.BlockedNumbers
import de.ble1st.telefon.blocked.BlocklistFile
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.common.ExternalActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "BlockedUi"

/** Sperrliste des Systems: ansehen, hinzufügen, entfernen, als Textdatei importieren/exportieren. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedNumbersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var canBlock by remember { mutableStateOf<Boolean?>(null) }
    var entries by remember { mutableStateOf<List<BlockedNumbers.Entry>>(emptyList()) }
    var showAdd by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        BlockedNumbers.changes(context).collectLatest {
            val (can, list) = withContext(Dispatchers.IO) {
                val can = BlockedNumbers.canBlock(context)
                can to (if (can) BlockedNumbers.list(context) else emptyList())
            }
            canBlock = can
            entries = list
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { toast(context, importFrom(context, uri)) }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch { toast(context, exportTo(context, uri, entries.map { it.number })) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.blocked_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.blocked_import)) },
                                enabled = canBlock == true,
                                onClick = {
                                    menu = false
                                    importLauncher.launch(arrayOf("text/plain"))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.blocked_export)) },
                                enabled = entries.isNotEmpty(),
                                onClick = {
                                    menu = false
                                    exportLauncher.launch("sperrliste.txt")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.blocked_system_settings)) },
                                onClick = {
                                    menu = false
                                    ExternalActions.manageBlockedNumbers(context)
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (canBlock == true) {
                FloatingActionButton(onClick = { showAdd = true }) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.blocked_add)) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                canBlock == false -> CenterHint(stringResource(R.string.blocked_not_allowed))
                canBlock == true && entries.isEmpty() -> CenterHint(stringResource(R.string.blocked_empty))
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            stringResource(R.string.blocked_explanation),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(entries, key = { it.id }) { e ->
                        ListItem(
                            leadingContent = { Icon(Icons.Filled.Block, contentDescription = null) },
                            trailingContent = {
                                IconButton(onClick = {
                                    TLog.i(TAG, "Entsperren angetippt")
                                    scope.launch { withContext(Dispatchers.IO) { BlockedNumbers.remove(context, e.number) } }
                                }) { Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.blocked_remove)) }
                            },
                        ) { Text(e.number) }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddNumberDialog(
            onDismiss = { showAdd = false },
            onAdd = { number ->
                showAdd = false
                scope.launch {
                    val result = withContext(Dispatchers.IO) { BlockedNumbers.add(context, number) }
                    Toast.makeText(context, addResultText(result), Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

@Composable
private fun AddNumberDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blocked_add)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(40) },
                label = { Text(stringResource(R.string.blocked_number)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onAdd(text) }, enabled = BlocklistFile.isBlockable(text.filter { it.isDigit() || it == '+' })) { Text(stringResource(R.string.blocked_block)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun CenterHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun addResultText(result: BlockedNumbers.AddResult): Int = when (result) {
    BlockedNumbers.AddResult.ADDED -> R.string.blocked_added
    BlockedNumbers.AddResult.ALREADY -> R.string.blocked_already
    BlockedNumbers.AddResult.INVALID -> R.string.blocked_invalid
    BlockedNumbers.AddResult.EMERGENCY -> R.string.blocked_emergency
    BlockedNumbers.AddResult.FAILED -> R.string.blocked_failed
}

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** Datei lesen (höchstens [BlocklistFile.MAX_BYTES]), parsen, gültige Nummern sperren. */
// Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
@Suppress("TooGenericExceptionCaught")
private suspend fun importFrom(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(BlocklistFile.MAX_BYTES + 1) }
            ?: return@withContext context.getString(R.string.blocked_import_failed)
        if (bytes.size > BlocklistFile.MAX_BYTES) {
            TLog.w(TAG, "Import abgelehnt: Datei größer als ${BlocklistFile.MAX_BYTES} Bytes")
            return@withContext context.getString(R.string.blocked_import_too_large)
        }
        val parsed = BlocklistFile.parse(bytes.toString(Charsets.UTF_8))
        TLog.i(TAG, "Import gelesen: ${parsed.numbers.size} Nummern, ${parsed.invalidLines} ungültige Zeilen, gekürzt=${parsed.truncated}")
        val (added, skipped) = BlockedNumbers.addAll(context, parsed.numbers)
        context.getString(R.string.blocked_import_result, added, skipped + parsed.invalidLines)
    } catch (t: Throwable) {
        TLog.e(TAG, "Import fehlgeschlagen", t)
        context.getString(R.string.blocked_import_failed)
    }
}

private suspend fun exportTo(context: Context, uri: Uri, numbers: List<String>): String = withContext(Dispatchers.IO) {
    try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(BlocklistFile.format(numbers).toByteArray()) }
            ?: return@withContext context.getString(R.string.blocked_export_failed)
        TLog.i(TAG, "Export: ${numbers.size} Nummern geschrieben")
        context.resources.getQuantityString(R.plurals.blocked_export_done, numbers.size, numbers.size)
    } catch (t: Throwable) {
        TLog.e(TAG, "Export fehlgeschlagen", t)
        context.getString(R.string.blocked_export_failed)
    }
}
