package de.ble1st.telefon.ui.contacts

import androidx.lifecycle.compose.LifecycleResumeEffect
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.telefon.R
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.common.ContactAvatar

/**
 * Favoriten (im System markierte Kontakte) als Kacheln, darunter „Häufig“ aus der Anrufliste.
 * Kachel antippen → Kontakt (dort die Nummer wählen); Häufig antippen → direkt anrufen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FavoritesScreen(
    onOpenContact: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDialpad: () -> Unit,
    vm: ContactsViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    // Nach der Einrichtung (Berechtigung per Rolle) ohne Neustart nachladen.
    LifecycleResumeEffect(Unit) {
        vm.recheckPermission()
        onPauseOrDispose { }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_favorites)) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onOpenDialpad) {
                Icon(Icons.Filled.Dialpad, contentDescription = stringResource(R.string.nav_dialpad), modifier = Modifier.size(36.dp))
            }
        },
    ) { padding ->
        val starred = state.starred
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.loaded && starred.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.favorites_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                    )
                }
            }
            items(starred, key = { it.id }) { contact ->
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = stringResource(R.string.a11y_open_contact)) { onOpenContact(contact.id) }.padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ContactAvatar(contact.name, contact.photoUri, size = 72.dp)
                    Text(
                        contact.name, style = MaterialTheme.typography.labelLarge, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (state.frequent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.favorites_frequent),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp),
                    )
                }
                items(state.frequent, key = { "f${it.number}" }, span = { GridItemSpan(maxLineSpan) }) { f ->
                    ListItem(
                        leadingContent = { ContactAvatar(f.name, f.photoUri) },
                        supportingContent = if (f.name != null) ({ Text(f.number) }) else null,
                        trailingContent = { Icon(Icons.Filled.Call, contentDescription = stringResource(R.string.dial_call), tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.dial_call)) {
                            TLog.i("Favorites", "Anruf aus „Häufig“")
                            if (OutgoingCalls.place(context, DialRequest(f.number)) !is OutgoingCalls.Result.Placed) {
                                Toast.makeText(context, R.string.dial_failed, Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Text(f.name ?: f.number, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}
