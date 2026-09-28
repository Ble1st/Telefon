package de.ble1st.telefon.ui.dial

import android.content.ClipboardManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.provider.Settings
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.ble1st.telefon.PendingDial
import de.ble1st.telefon.R
import de.ble1st.telefon.contacts.DialerSearch
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.EmergencyGuard
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.dial.SpecialCodeRunner
import de.ble1st.telefon.dial.SpecialCodes
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import de.ble1st.telefon.telecom.PhoneAccounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val TAG = "Dial"

private data class Key(val digit: Char, val letters: String, val longPress: Char? = null)

private val KEY_ROWS = listOf(
    listOf(Key('1', ""), Key('2', "ABC"), Key('3', "DEF")),
    listOf(Key('4', "GHI"), Key('5', "JKL"), Key('6', "MNO")),
    listOf(Key('7', "PQRS"), Key('8', "TUV"), Key('9', "WXYZ")),
    listOf(Key('*', ""), Key('0', "+", longPress = '+'), Key('#', "")),
)

private val DTMF_TONES = mapOf(
    '0' to ToneGenerator.TONE_DTMF_0, '1' to ToneGenerator.TONE_DTMF_1, '2' to ToneGenerator.TONE_DTMF_2,
    '3' to ToneGenerator.TONE_DTMF_3, '4' to ToneGenerator.TONE_DTMF_4, '5' to ToneGenerator.TONE_DTMF_5,
    '6' to ToneGenerator.TONE_DTMF_6, '7' to ToneGenerator.TONE_DTMF_7, '8' to ToneGenerator.TONE_DTMF_8,
    '9' to ToneGenerator.TONE_DTMF_9, '*' to ToneGenerator.TONE_DTMF_S, '#' to ToneGenerator.TONE_DTMF_P,
)

private val EmergencyRed = Color(0xFFC62828)

/**
 * Wähltastatur als Menü von unten (ModalBottomSheet) über dem aktuellen Tab – keine eigene Seite.
 * Ein vorbefüllter Wähl-Intent ([prefill]) wählt nie selbst – angerufen wird erst
 * nach Tippen auf den Anruf-Knopf. Notrufnummern werden erkannt und nur **gekennzeichnet**, nie
 * behindert (keine SIM-Vorauswahl, keine Sondercode-Auswertung).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DialSheet(prefill: PendingDial?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    // Neu vorbefüllen, sobald ein neuer Wähl-Intent kommt (seq), sonst Eingabe behalten.
    var number by rememberSaveable(prefill?.seq) { mutableStateOf(prefill?.request?.number.orEmpty()) }
    val voicemailRequested = prefill?.request?.voicemail == true && number.isEmpty()
    var imeiDialog by remember { mutableStateOf<SpecialCodeRunner.Outcome?>(null) }

    val entries by produceState(emptyList<DialerSearch.Entry>()) {
        value = withContext(Dispatchers.IO) { DialerSearch.load(context) }
    }
    val accounts by produceState(emptyList<PhoneAccounts.Account>()) {
        value = withContext(Dispatchers.IO) { PhoneAccounts.list(context) }
    }
    // -1 = Telecom entscheidet (Standard-SIM oder Rückfrage), sonst Index in [accounts].
    var accountIndex by rememberSaveable { mutableIntStateOf(-1) }

    val emergency = remember(number) { EmergencyGuard.isEmergency(context, number) }
    LaunchedEffect(emergency) {
        if (emergency) TLog.i(TAG, "Eingabe ist eine Notrufnummer → Kennzeichnung, keine SIM-Vorauswahl")
    }
    val hits = remember(number, entries) {
        if (number.all { it.isDigit() }) DialerSearch.search(entries, number) else emptyList()
    }

    val tones = rememberDialTones()
    fun append(c: Char) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        tones.play(c)
        number = CallerTextSanitizer.sanitizeNumber(number + c)
        if (!emergency) {
            SpecialCodes.onInput(number)?.let { code ->
                TLog.i(TAG, "Sondercode erkannt: ${code.javaClass.simpleName}")
                when (val outcome = SpecialCodeRunner.run(context, code)) {
                    SpecialCodeRunner.Outcome.Sent -> Toast.makeText(context, R.string.dial_special_sent, Toast.LENGTH_SHORT).show()
                    is SpecialCodeRunner.Outcome.Failed -> Toast.makeText(context, R.string.dial_special_failed, Toast.LENGTH_LONG).show()
                    else -> imeiDialog = outcome
                }
                number = ""
            }
        }
    }

    fun call(request: DialRequest) {
        val account = accounts.getOrNull(accountIndex)?.handle
        val message = when (OutgoingCalls.place(context, request, account)) {
            OutgoingCalls.Result.Placed -> null
            OutgoingCalls.Result.Empty -> R.string.dial_empty
            OutgoingCalls.Result.NoPermission -> R.string.dial_no_permission
            is OutgoingCalls.Result.Failed -> R.string.dial_failed
        }
        if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show() else onDismiss()
    }

    // Nur ganz offen oder zu – halb offen wären die unteren Tastenreihen verdeckt.
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = {
                    val pasted = pasteNumber(context)
                    if (pasted.isNullOrEmpty()) {
                        Toast.makeText(context, R.string.dial_paste_empty, Toast.LENGTH_SHORT).show()
                    } else {
                        TLog.i(TAG, "Nummer eingefügt (${pasted.length} Zeichen, bereinigt)")
                        number = pasted
                    }
                }) { Icon(Icons.Filled.ContentPaste, contentDescription = stringResource(R.string.dial_paste)) }
            }
            NumberDisplay(number, voicemailRequested, emergency)
            if (accounts.size > 1 && !emergency) {
                SimChooser(accounts, accountIndex) { accountIndex = it }
            }
            // Treffer (Kontakte/Anrufliste) begrenzt, damit die Tastatur im Menü ganz sichtbar bleibt.
            LazyColumn(Modifier.heightIn(max = 168.dp).fillMaxWidth()) {
                items(hits, key = { "${it.entry.name}|${it.entry.number}" }) { hit ->
                    SearchHit(hit) { number = hit.entry.number }
                }
            }
            Keypad(
                onKey = ::append,
                onLongKey = { key ->
                    when {
                        key.longPress != null -> {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            number = CallerTextSanitizer.sanitizeNumber(number + key.longPress)
                        }
                        key.digit == '1' && number.isEmpty() -> {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            TLog.i(TAG, "Taste 1 lang → Mailbox")
                            call(DialRequest("", voicemail = true))
                        }
                        else -> append(key.digit)
                    }
                },
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(56.dp))
                CallButton(emergency) { call(DialRequest(number, voicemail = voicemailRequested)) }
                BackspaceButton(
                    enabled = number.isNotEmpty(),
                    onClick = { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); number = number.dropLast(1) },
                    onLongClick = { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); number = "" },
                )
            }
        }
    }

    imeiDialog?.let { outcome ->
        AlertDialog(
            onDismissRequest = { imeiDialog = null },
            title = { Text("IMEI") },
            text = {
                Text(
                    if (outcome is SpecialCodeRunner.Outcome.Imei) outcome.values.joinToString("\n")
                    else stringResource(R.string.dial_imei_unavailable),
                )
            },
            confirmButton = { TextButton(onClick = { imeiDialog = null }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}

@Composable
private fun NumberDisplay(number: String, voicemail: Boolean, emergency: Boolean) {
    val context = LocalContext.current
    val iso = remember {
        val tm = context.getSystemService(TelephonyManager::class.java)
        (tm.networkCountryIso.ifEmpty { tm.simCountryIso }.ifEmpty { Locale.getDefault().country }).uppercase()
    }
    // Nur reine Nummern formatieren; Wartezeichen/MMI-Codes bleiben wie getippt.
    val shown = if (number.all { it.isDigit() || it == '+' }) PhoneNumberUtils.formatNumber(number, iso) ?: number else number
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            when {
                shown.isNotEmpty() -> shown
                voicemail -> stringResource(R.string.dial_voicemail)
                else -> " "
            },
            style = MaterialTheme.typography.displaySmall,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        val hint = when {
            emergency -> stringResource(R.string.dial_emergency)
            SpecialCodes.looksLikeMmi(number) -> stringResource(R.string.dial_mmi_hint)
            else -> null
        }
        Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hint != null) {
                val color = if (emergency) EmergencyRed else MaterialTheme.colorScheme.onSurfaceVariant
                if (emergency) Icon(Icons.Filled.Warning, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                Text(" $hint", style = MaterialTheme.typography.labelLarge, color = color)
            }
        }
    }
}

@Composable
private fun SimChooser(accounts: List<PhoneAccounts.Account>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val defaultLabel = accounts.firstOrNull { it.isDefault }?.let { stringResource(R.string.dial_sim_default, it.label) }
            ?: stringResource(R.string.dial_sim_ask)
        FilterChip(selected = selected < 0, onClick = { onSelect(-1) }, label = { Text(defaultLabel) })
        accounts.forEachIndexed { i, account ->
            FilterChip(
                selected = selected == i,
                onClick = {
                    TLog.i(TAG, "SIM vorgewählt: #${i + 1}")
                    onSelect(i)
                },
                label = { Text(account.label) },
                leadingIcon = {
                    Icon(Icons.Filled.SimCard, contentDescription = null, tint = account.color?.let(::Color) ?: MaterialTheme.colorScheme.primary)
                },
            )
        }
    }
}

@Composable
private fun SearchHit(hit: DialerSearch.Hit, onClick: () -> Unit) {
    val entry = hit.entry
    ListItem(
        supportingContent = if (entry.name != null) ({ Text(entry.number) }) else null,
        leadingContent = { Icon(if (entry.fromContacts) Icons.Filled.Person else Icons.Filled.History, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    ) { Text(entry.name ?: entry.number, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Keypad(onKey: (Char) -> Unit, onLongKey: (Key) -> Unit) {
    val voicemailLabel = stringResource(R.string.dial_voicemail)
    KEY_ROWS.forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            row.forEach { key ->
                val longLabel = when {
                    key.longPress != null -> key.longPress.toString()
                    key.digit == '1' -> voicemailLabel
                    else -> null
                }
                Box(
                    Modifier
                        .padding(4.dp)
                        .size(width = 88.dp, height = 56.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .combinedClickable(onClick = { onKey(key.digit) }, onLongClick = { onLongKey(key) })
                        .semantics {
                            contentDescription = key.digit.toString()
                            if (longLabel != null) onLongClick(label = longLabel) { onLongKey(key); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(key.digit.toString(), style = MaterialTheme.typography.headlineMedium)
                        if (key.digit == '1') {
                            Icon(Icons.Filled.Voicemail, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (key.letters.isNotEmpty()) {
                            Text(key.letters, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CallButton(emergency: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (emergency) R.string.dial_call_emergency else R.string.dial_call)
    FloatingActionButton(
        onClick = onClick,
        containerColor = if (emergency) EmergencyRed else MaterialTheme.colorScheme.primary,
        contentColor = if (emergency) Color.White else MaterialTheme.colorScheme.onPrimary,
        shape = CircleShape,
        modifier = Modifier.size(64.dp).semantics { contentDescription = label },
    ) { Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(28.dp)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BackspaceButton(enabled: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val label = stringResource(R.string.dial_backspace)
    val clearLabel = stringResource(R.string.dial_clear)
    Box(
        Modifier
            .size(56.dp)
            .clip(CircleShape)
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick)
            .semantics {
                contentDescription = label
                onLongClick(label = clearLabel) { onLongClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.Backspace, contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
    }
}

/** Zwischenablage → bereinigte Nummer (nur Ziffern, führendes +, `* # , ;`). */
private fun pasteNumber(context: android.content.Context): String? {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return CallerTextSanitizer.sanitizeNumber(clip.getItemAt(0).coerceToText(context)?.toString())
}

/** Lokale Tastentöne (nur wenn in den Systemeinstellungen „Wähltastentöne“ an ist). */
private class DialTones(private val generator: ToneGenerator?) {
    fun play(c: Char) {
        val tone = DTMF_TONES[c] ?: return
        generator?.startTone(tone, 120)
    }
}

@Composable
private fun rememberDialTones(): DialTones {
    val context = LocalContext.current
    val generator = remember {
        val enabled = Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 1
        if (!enabled) null else runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 80) }
            .onFailure { TLog.w(TAG, "ToneGenerator nicht verfügbar", it) }.getOrNull()
    }
    DisposableEffect(generator) { onDispose { generator?.release() } }
    return remember(generator) { DialTones(generator) }
}
