package de.ble1st.telefon.ui.dial

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.ble1st.telefon.PendingDial
import de.ble1st.telefon.R
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.security.CallerTextSanitizer

/**
 * Minimale Nummerneingabe für den Rolle-/Bindungstest in Phase 1. Die echte Wähltastatur (Tasten,
 * T9, SIM-Auswahl, Sondercodes) kommt in Phase 3. Ein vorbefüllter Wähl-Intent wählt nie selbst.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DialScreen(prefill: PendingDial?, onBack: () -> Unit) {
    val context = LocalContext.current
    // Neu vorbefüllen, sobald ein neuer Wähl-Intent kommt (seq), sonst Eingabe behalten.
    var number by rememberSaveable(prefill?.seq) { mutableStateOf(prefill?.request?.number.orEmpty()) }
    val voicemail = prefill?.request?.voicemail == true && number.isEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_dialpad)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = number,
                onValueChange = { number = CallerTextSanitizer.sanitizeNumber(it) },
                label = { Text(stringResource(if (voicemail) R.string.dial_voicemail else R.string.dial_number)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineMedium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.dial_phase_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LargeFloatingActionButton(
                onClick = {
                    val result = OutgoingCalls.place(context, DialRequest(number, voicemail = voicemail))
                    val message = when (result) {
                        OutgoingCalls.Result.Placed -> null
                        OutgoingCalls.Result.Empty -> R.string.dial_empty
                        OutgoingCalls.Result.NoPermission -> R.string.dial_no_permission
                        is OutgoingCalls.Result.Failed -> R.string.dial_failed
                    }
                    if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                },
                containerColor = MaterialTheme.colorScheme.primary,
            ) { Icon(Icons.Filled.Call, contentDescription = stringResource(R.string.dial_call), modifier = Modifier.size(36.dp)) }
        }
    }
}
