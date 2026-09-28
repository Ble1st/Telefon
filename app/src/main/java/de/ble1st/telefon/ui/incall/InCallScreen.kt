package de.ble1st.telefon.ui.incall

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.R
import de.ble1st.telefon.telecom.CallDirection
import de.ble1st.telefon.telecom.CallRepository
import de.ble1st.telefon.telecom.CallState
import de.ble1st.telefon.telecom.CallUi
import de.ble1st.telefon.telecom.NumberVerification
import kotlinx.coroutines.delay

private val AnswerGreen = Color(0xFF1E8E4E)

@Composable
fun InCallScreen(onNoCalls: () -> Unit) {
    val calls by CallRepository.calls.collectAsStateWithLifecycle()
    LaunchedEffect(calls.isEmpty()) {
        if (calls.isEmpty()) onNoCalls()
    }
    // Hauptanruf: klingelnd vor aktiv vor allem anderen. Mehrere Anrufe gleichzeitig: Phase 5.
    val primary = calls.firstOrNull { it.state == CallState.RINGING }
        ?: calls.firstOrNull { it.state == CallState.ACTIVE }
        ?: calls.firstOrNull()
        ?: return
    CallContent(primary, others = calls.size - 1)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallContent(call: CallUi, others: Int) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Box(
                Modifier.size(112.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                title(call),
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            if (call.name != null && call.number.isNotEmpty()) {
                Text(call.number, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Text(stateText(call), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            IdentityHints(call)
            if (others > 0) {
                Text(pluralStringResource(R.plurals.incall_more_calls, others, others), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.weight(1f))
            Controls(call)
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun title(call: CallUi): String = when {
    call.isVoicemail -> stringResource(R.string.incall_voicemail)
    call.name != null -> call.name
    call.number.isNotEmpty() -> call.number
    else -> stringResource(R.string.incall_unknown_caller)
}

@Composable
private fun IdentityHints(call: CallUi) {
    if (call.direction != CallDirection.INCOMING) return
    val (icon, text, color) = when {
        call.verification == NumberVerification.FAILED ->
            Triple(Icons.Filled.Warning, stringResource(R.string.incall_verification_failed), MaterialTheme.colorScheme.error)
        call.nameSuspicious ->
            Triple(Icons.Filled.Warning, stringResource(R.string.incall_name_suspicious), MaterialTheme.colorScheme.error)
        call.verification == NumberVerification.PASSED ->
            Triple(Icons.Filled.Verified, stringResource(R.string.incall_verification_passed), MaterialTheme.colorScheme.primary)
        else -> return
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(" $text", style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun stateText(call: CallUi): String {
    val elapsed by produceState(0L, call.state, call.connectTimeMillis) {
        while (call.state == CallState.ACTIVE && call.connectTimeMillis > 0) {
            value = (System.currentTimeMillis() - call.connectTimeMillis) / 1000
            delay(1000)
        }
    }
    return when (call.state) {
        CallState.RINGING, CallState.SIMULATED_RINGING -> stringResource(R.string.incall_state_ringing)
        CallState.DIALING, CallState.CONNECTING, CallState.NEW -> stringResource(R.string.incall_state_dialing)
        CallState.ACTIVE -> if (call.connectTimeMillis > 0) "%d:%02d".format(elapsed / 60, elapsed % 60) else stringResource(R.string.incall_state_active)
        CallState.HOLDING -> stringResource(R.string.incall_state_holding)
        CallState.DISCONNECTING, CallState.DISCONNECTED -> call.disconnectLabel ?: stringResource(R.string.incall_state_ended)
        CallState.SELECT_PHONE_ACCOUNT -> stringResource(R.string.incall_state_select_account)
        else -> call.state.name
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Controls(call: CallUi) {
    val ringingIncoming = call.state == CallState.RINGING && call.direction == CallDirection.INCOMING
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        if (ringingIncoming) {
            val declineLabel = stringResource(R.string.incall_decline)
            val answerLabel = stringResource(R.string.incall_answer)
            LargeFloatingActionButton(
                onClick = { CallRepository.reject(call.id) },
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier.semantics { contentDescription = declineLabel },
            ) { Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(36.dp)) }
            LargeFloatingActionButton(
                onClick = { CallRepository.answer(call.id) },
                containerColor = AnswerGreen,
                contentColor = Color.White,
                modifier = Modifier.semantics { contentDescription = answerLabel },
            ) { Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(36.dp)) }
        } else if (!call.state.isEnded) {
            val hangupLabel = stringResource(R.string.incall_hangup)
            LargeFloatingActionButton(
                onClick = { CallRepository.disconnect(call.id) },
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier.semantics { contentDescription = hangupLabel },
            ) { Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(36.dp)) }
        }
    }
}
