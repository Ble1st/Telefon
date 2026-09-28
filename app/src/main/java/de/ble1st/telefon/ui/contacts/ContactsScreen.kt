package de.ble1st.telefon.ui.contacts

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.telefon.R
import de.ble1st.telefon.contacts.ContactsRepository
import de.ble1st.telefon.ui.common.ContactAvatar
import de.ble1st.telefon.ui.common.ExternalActions
import java.text.Normalizer

/** Kontaktliste mit Suche (Name, Umlaut-unabhängig) und Buchstaben-Abschnitten. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContactsScreen(
    onOpenContact: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSetup: () -> Unit,
    vm: ContactsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    // Nach der Einrichtung (Berechtigung per Rolle) ohne Neustart nachladen.
    LifecycleResumeEffect(Unit) {
        vm.recheckPermission()
        onPauseOrDispose { }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(state.contacts, query) {
        val q = fold(query.trim())
        if (q.isEmpty()) state.contacts else state.contacts.filter { c -> fold(c.name).split(' ').any { it.startsWith(q) } || fold(c.name).contains(q) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_contacts)) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { ExternalActions.newContact(context) }) {
                Icon(Icons.Filled.PersonAdd, contentDescription = stringResource(R.string.contacts_new), modifier = Modifier.size(36.dp))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.canRead) {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.contacts_no_permission), textAlign = TextAlign.Center)
                    FilledTonalButton(onClick = onOpenSetup, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.settings_setup)) }
                }
                return@Column
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(64) },
                placeholder = { Text(stringResource(R.string.contacts_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear)) }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            if (state.loaded && filtered.isEmpty()) {
                Text(
                    stringResource(if (query.isEmpty()) R.string.contacts_empty else R.string.contacts_no_match),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                var lastLetter: Char? = null
                filtered.forEach { contact ->
                    val letter = sectionLetter(contact.name)
                    if (query.isEmpty() && letter != lastLetter) {
                        lastLetter = letter
                        item(key = "h$letter${contact.id}", contentType = "header") {
                            Text(
                                letter.toString(),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(start = 24.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                    }
                    item(key = contact.id, contentType = "row") { ContactRow(contact) { onOpenContact(contact.id) } }
                }
            }
        }
    }
}

@Composable
private fun ContactRow(contact: ContactsRepository.Contact, onClick: () -> Unit) {
    ListItem(
        leadingContent = { ContactAvatar(contact.name, contact.photoUri) },
        trailingContent = {
            if (contact.starred) Icon(Icons.Filled.Star, contentDescription = stringResource(R.string.nav_favorites), tint = MaterialTheme.colorScheme.primary)
        },
        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.a11y_open_contact), onClick = onClick),
    ) { Text(contact.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun sectionLetter(name: String): Char {
    val c = fold(name).firstOrNull() ?: return '#'
    return if (c.isLetter()) c.uppercaseChar() else '#'
}

/** Kleinschreibung ohne Akzente, ß → ss – „jurgen“ findet „Jürgen“. */
private fun fold(s: String): String =
    Normalizer.normalize(s.lowercase().replace("ß", "ss"), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

