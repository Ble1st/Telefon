package de.ble1st.telefon.ui.contacts

import android.provider.ContactsContract.CommonDataKinds.Phone
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.ble1st.telefon.R
import de.ble1st.telefon.contacts.ContactsRepository
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.common.ContactAvatar
import de.ble1st.telefon.ui.common.ExternalActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Kontakt mit allen Nummern; Anrufen/SMS pro Nummer, Bearbeiten im System-Editor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactDetailScreen(contactId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    // Nach Rückkehr aus dem Editor neu laden (Kontaktänderung löst den Observer aus).
    val detail by produceState<ContactsRepository.Detail?>(null, contactId) {
        ContactsRepository.changes(context).collect {
            value = withContext(Dispatchers.IO) { ContactsRepository.detail(context, contactId) }
        }
    }
    val loaded = detail
    LaunchedEffect(loaded) { if (loaded != null) TLog.d("ContactDetail", "Kontakt $contactId angezeigt") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
                actions = {
                    if (loaded != null) {
                        IconButton(onClick = { ExternalActions.editContact(context, loaded.contact.lookupUri) }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.contacts_edit))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loaded == null) return@Column
            Spacer(Modifier.height(16.dp))
            ContactAvatar(loaded.contact.name, loaded.largePhotoUri ?: loaded.contact.photoUri, size = 112.dp)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(loaded.contact.name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                if (loaded.contact.starred) {
                    Icon(Icons.Filled.Star, contentDescription = stringResource(R.string.nav_favorites), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 8.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            if (loaded.numbers.isEmpty()) {
                Text(stringResource(R.string.contacts_no_numbers), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            loaded.numbers.forEach { n ->
                val typeLabel = Phone.getTypeLabel(resources, n.type, n.label).toString()
                ListItem(
                    supportingContent = { Text(if (n.isPrimary) "$typeLabel · ${stringResource(R.string.contacts_primary)}" else typeLabel) },
                    leadingContent = { Icon(Icons.Filled.Call, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { ExternalActions.copy(context, n.number) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.action_copy))
                            }
                            IconButton(onClick = { ExternalActions.sms(context, n.number) }) {
                                Icon(Icons.AutoMirrored.Filled.Message, contentDescription = stringResource(R.string.action_sms))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().clickable {
                        TLog.i("ContactDetail", "Anruf aus Kontakt $contactId")
                        if (OutgoingCalls.place(context, DialRequest(n.number)) !is OutgoingCalls.Result.Placed) {
                            Toast.makeText(context, R.string.dial_failed, Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text(n.number, style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}
