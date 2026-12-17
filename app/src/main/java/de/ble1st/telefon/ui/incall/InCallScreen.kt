package de.ble1st.telefon.ui.incall

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.Dp
import de.ble1st.telefon.telecom.RttSessions
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import de.ble1st.telefon.data.TelefonStore
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.PhoneForwarded
import androidx.compose.material.icons.filled.AddIcCall
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import de.ble1st.telefon.MainActivity
import android.graphics.ImageDecoder
import android.telecom.CallEndpoint
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.ble1st.telefon.R
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.security.CallerTextSanitizer
import de.ble1st.telefon.telecom.CallDirection
import de.ble1st.telefon.telecom.CallRepository
import de.ble1st.telefon.telecom.CallState
import de.ble1st.telefon.telecom.CallUi
import de.ble1st.telefon.telecom.NumberPresentation
import de.ble1st.telefon.telecom.NumberVerification
import de.ble1st.telefon.telecom.PhoneAccounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TAG = "InCallScreen"
private val AnswerGreen = Color(0xFF1E8E4E)
private const val PHOTO_PX = 336

@Composable
fun InCallScreen(screenRecorded: Boolean, onFinished: () -> Unit) {
    val calls by CallRepository.calls.collectAsStateWithLifecycle()
    val ended by CallRepository.ended.collectAsStateWithLifecycle()
    val finished = calls.isEmpty() && ended == null
    LaunchedEffect(finished) {
        if (finished) onFinished()
    }
    // Konferenz-Teilnehmer erscheinen nur in der Konferenz-Verwaltung, nicht als eigene Anrufe.
    val topLevel = calls.filter { !it.isConferenceChild }
    // Hauptanruf: klingelnd vor aktiv vor wählend vor allem anderen.
    val primary = topLevel.firstOrNull { it.state == CallState.RINGING && it.direction == CallDirection.INCOMING }
        ?: topLevel.firstOrNull { it.state == CallState.ACTIVE }
        ?: topLevel.firstOrNull { it.state == CallState.DIALING || it.state == CallState.CONNECTING }
        ?: topLevel.firstOrNull()
    Box(Modifier.fillMaxSize()) {
        when {
            primary != null -> CallContent(primary, others = topLevel - primary, all = calls)
            // Letzter Anruf ist weg: Grund („Besetzt“, „Beendet“) noch kurz zeigen.
            ended != null -> CallContent(ended!!.copy(state = CallState.DISCONNECTED), others = emptyList(), all = emptyList())
        }
        if (screenRecorded) RecordingBanner(Modifier.align(Alignment.TopCenter))
    }
}

/** Hinweis: Eine App zeichnet den Bildschirm auf (im Release ist das Fenster per FLAG_SECURE schwarz). */
@Composable
private fun RecordingBanner(modifier: Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.safeDrawingPadding().padding(8.dp).semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  " + stringResource(R.string.incall_screen_recorded), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun CallContent(call: CallUi, others: List<CallUi>, all: List<CallUi>) {
    var keypadOpen by rememberSaveable(call.id) { mutableStateOf(false) }
    val showKeypad = keypadOpen && call.state == CallState.ACTIVE
    val sessions by RttSessions.sessions.collectAsStateWithLifecycle()
    val rtt = sessions[call.id]
    val showRtt = (call.isRtt || rtt?.active == true) && !call.state.isEnded
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // Querformat mit wenig Höhe (Telefon quer, Foldable halb geöffnet): zwei Spalten statt
            // abgeschnittener Knöpfe. Anrufer links, Steuerung rechts.
            val twoColumns = maxWidth > maxHeight && maxHeight < 560.dp
            if (twoColumns) {
                Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        OtherCallsBar(call, others)
                        CallHeader(call, showKeypad, showRtt, compact = true)
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        CallControls(call, others, all, showKeypad, rtt, onKeypad = { keypadOpen = !keypadOpen })
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    OtherCallsBar(call, others)
                    CallHeader(call, showKeypad, showRtt, compact = false)
                    CallControls(call, others, all, showKeypad, rtt, onKeypad = { keypadOpen = !keypadOpen })
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
    call.postDialWait?.let { PostDialDialog(call.id, it) }
    rtt?.pendingRequestId?.let { RttRequestDialog(call.id, it) }
}

/** Anrufer, Zustand und Hinweise – oder Tastatur bzw. RTT-Verlauf, die den Platz übernehmen. */
@Composable
private fun ColumnScope.CallHeader(call: CallUi, showKeypad: Boolean, showRtt: Boolean, compact: Boolean) {
    if (showKeypad || showRtt) {
        Text(title(call), style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(stateText(call), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        if (showKeypad) {
            Spacer(Modifier.weight(1f))
            DtmfKeypad(call.id)
        } else {
            RttPanel(call.id, Modifier.weight(1f))
        }
    } else {
        Spacer(Modifier.height(if (compact) 8.dp else 48.dp))
        Avatar(call, size = if (compact) 72.dp else 112.dp)
        Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
        Text(
            title(call),
            style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
            textAlign = TextAlign.Center, maxLines = 2,
        )
        if (call.name != null && call.number.isNotEmpty()) {
            Text(call.number, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Text(stateText(call), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        IdentityHints(call)
        if (call.isCrossSim) {
            Text(stringResource(R.string.incall_cross_sim), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun CallControls(
    call: CallUi,
    others: List<CallUi>,
    all: List<CallUi>,
    showKeypad: Boolean,
    rtt: RttSessions.Session?,
    onKeypad: () -> Unit,
) {
    if (call.state == CallState.SELECT_PHONE_ACCOUNT) {
        AccountPicker(call.id)
        Spacer(Modifier.height(24.dp))
    } else if (!call.state.isEnded && call.state != CallState.RINGING) {
        ControlGrid(call, keypadOpen = showKeypad, onKeypad = onKeypad)
        Spacer(Modifier.height(12.dp))
        MultiCallControls(call, others, all)
        RttControls(call, rtt)
        Spacer(Modifier.height(24.dp))
    }
    MainActions(call, others)
}

@Composable
// Absicht: ein Fehler aus Framework oder OEM-Providern darf das Telefon nie abbrechen.
@Suppress("TooGenericExceptionCaught")
private fun Avatar(call: CallUi, size: Dp = 112.dp) {
    val context = LocalContext.current
    // Kontaktfoto (API 34, nur mit READ_CONTACTS) auf IO dekodieren, verkleinert auf Anzeigegröße.
    val photo by produceState<ImageBitmap?>(null, call.photoUri) {
        val uri = call.photoUri ?: return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri.toUri())) { decoder, info, _ ->
                    val scale = PHOTO_PX.toFloat() / maxOf(info.size.width, info.size.height)
                    if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                }.asImageBitmap()
            } catch (t: Throwable) {
                // Kein URI im Log (enthält die Kontakt-ID).
                TLog.w(TAG, "Kontaktfoto nicht ladbar: ${t.javaClass.simpleName}")
                null
            }
        }
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = photo
        if (bitmap != null) {
            Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                if (call.businessVerified) Icons.Filled.Business else Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun title(call: CallUi): String = when {
    call.isConference -> stringResource(R.string.incall_conference, call.childIds.size)
    call.isVoicemail -> stringResource(R.string.incall_voicemail)
    call.name != null -> call.name
    call.number.isNotEmpty() -> call.number
    call.presentation == NumberPresentation.RESTRICTED -> stringResource(R.string.incall_presentation_restricted)
    call.presentation == NumberPresentation.PAYPHONE -> stringResource(R.string.incall_presentation_payphone)
    call.presentation == NumberPresentation.UNAVAILABLE -> stringResource(R.string.incall_presentation_unavailable)
    else -> stringResource(R.string.incall_unknown_caller)
}

@Composable
private fun IdentityHints(call: CallUi) {
    if (call.direction != CallDirection.INCOMING) return
    // Warnungen haben Vorrang vor Bestätigungen.
    val (icon, text, color) = when {
        call.verification == NumberVerification.FAILED ->
            Triple(Icons.Filled.Warning, stringResource(R.string.incall_verification_failed), MaterialTheme.colorScheme.error)
        call.nameSuspicious ->
            Triple(Icons.Filled.Warning, stringResource(R.string.incall_name_suspicious), MaterialTheme.colorScheme.error)
        call.businessVerified ->
            Triple(Icons.Filled.Verified, stringResource(R.string.incall_business_verified), MaterialTheme.colorScheme.primary)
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

// --- Annehmen / Ablehnen / Auflegen --------------------------------------------------------------

@Composable
private fun MainActions(call: CallUi, others: List<CallUi>) {
    val ringingIncoming = call.state == CallState.RINGING && call.direction == CallDirection.INCOMING
    // Anklopfen: es läuft schon ein Gespräch.
    val waiting = ringingIncoming && others.any { it.state == CallState.ACTIVE }
    when {
        ringingIncoming -> {
            val context = LocalContext.current
            val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
            var locked by remember { mutableStateOf(keyguard.isKeyguardLocked) }
            LifecycleResumeEffect(Unit) {
                locked = keyguard.isKeyguardLocked
                onPauseOrDispose { }
            }
            // Gesperrt (Hosentasche, fremde Hand): Wischen statt Tippen gegen versehentliches Annehmen.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (waiting) Text(stringResource(R.string.incall_waiting_hint), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp))
                if (locked) {
                    SwipeToAnswer(onAnswer = { CallRepository.answer(call.id) }, onDecline = { CallRepository.reject(call.id) })
                } else {
                    AnswerDeclineButtons(call.id)
                }
                if (waiting) {
                    TextButton(onClick = { CallRepository.endActiveAndAnswer(call.id) }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.incall_end_and_answer))
                    }
                }
                if (call.canRespondViaText) RejectWithMessage(call.id)
            }
        }
        !call.state.isEnded -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            BigRoundButton(
                Icons.Filled.CallEnd, stringResource(R.string.incall_hangup),
                MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError,
            ) { CallRepository.disconnect(call.id) }
        }
    }
}

@Composable
private fun AnswerDeclineButtons(id: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        BigRoundButton(
            Icons.Filled.CallEnd, stringResource(R.string.incall_decline),
            MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError,
        ) { CallRepository.reject(id) }
        BigRoundButton(Icons.Filled.Call, stringResource(R.string.incall_answer), AnswerGreen, Color.White) { CallRepository.answer(id) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BigRoundButton(icon: ImageVector, label: String, container: Color, content: Color, onClick: () -> Unit) {
    LargeFloatingActionButton(
        onClick = onClick,
        containerColor = container,
        contentColor = content,
        modifier = Modifier.semantics { contentDescription = label },
    ) { Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp)) }
}

/**
 * Schieberegler: nach rechts = annehmen, nach links = ablehnen. Erst ab 80 % des Weges ausgelöst.
 * Für TalkBack gibt es beide Aktionen als Custom Actions (Wischgesten sind dort nicht bedienbar).
 */
@Composable
private fun SwipeToAnswer(onAnswer: () -> Unit, onDecline: () -> Unit) {
    val answerLabel = stringResource(R.string.incall_answer)
    val declineLabel = stringResource(R.string.incall_decline)
    val hint = stringResource(R.string.incall_swipe_hint)
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics {
                contentDescription = hint
                customActions = listOf(
                    CustomAccessibilityAction(answerLabel) { onAnswer(); true },
                    CustomAccessibilityAction(declineLabel) { onDecline(); true },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val thumb = 72.dp
        val maxPx = with(LocalDensity.current) { ((maxWidth - thumb) / 2 - 8.dp).toPx() }.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CallEnd, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
                hint, Modifier.weight(1f).padding(horizontal = 48.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
            )
            Icon(Icons.Filled.Call, contentDescription = null, tint = AnswerGreen)
        }
        val fraction = offset.value / maxPx
        val thumbColor = when {
            fraction > 0.1f -> AnswerGreen
            fraction < -0.1f -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .size(thumb)
                .clip(CircleShape)
                .background(thumbColor)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        scope.launch { offset.snapTo((offset.value + delta).coerceIn(-maxPx, maxPx)) }
                    },
                    onDragStopped = {
                        val f = offset.value / maxPx
                        when {
                            f >= 0.8f -> { TLog.i(TAG, "Wischen → Annehmen"); onAnswer() }
                            f <= -0.8f -> { TLog.i(TAG, "Wischen → Ablehnen"); onDecline() }
                            abs(f) > 0.1f -> TLog.d(TAG, "Wischen abgebrochen bei ${(f * 100).roundToInt()} %")
                        }
                        offset.animateTo(0f)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Call, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
    }
}

// --- Steuerung im Gespräch -----------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ControlGrid(call: CallUi, keypadOpen: Boolean, onKeypad: () -> Unit) {
    val audio by CallRepository.audio.collectAsStateWithLifecycle()
    var sheetOpen by remember { mutableStateOf(false) }
    val talking = call.state == CallState.ACTIVE
    val currentType = audio.current?.endpointType
    // Mehr als Hörmuschel + Lautsprecher (Bluetooth, Headset, Streaming) → Auswahl statt Umschalter.
    val needsChooser = audio.available.any { it.endpointType != CallEndpoint.TYPE_EARPIECE && it.endpointType != CallEndpoint.TYPE_SPEAKER }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        ControlButton(
            Icons.Filled.MicOff, stringResource(R.string.incall_mute),
            checked = audio.muted, enabled = call.canMute,
        ) { CallRepository.setMuted(!audio.muted) }
        ControlButton(
            Icons.Filled.Dialpad, stringResource(R.string.incall_keypad),
            checked = keypadOpen, enabled = talking,
        ) { onKeypad() }
        ControlButton(
            endpointIcon(if (needsChooser) currentType else CallEndpoint.TYPE_SPEAKER),
            if (needsChooser) endpointLabel(audio.current) else stringResource(R.string.endpoint_speaker),
            checked = currentType == CallEndpoint.TYPE_SPEAKER || (needsChooser && currentType != CallEndpoint.TYPE_EARPIECE && currentType != null),
            enabled = audio.available.isNotEmpty(),
        ) {
            if (needsChooser) {
                sheetOpen = true
            } else {
                val target = if (currentType == CallEndpoint.TYPE_SPEAKER) CallEndpoint.TYPE_EARPIECE else CallEndpoint.TYPE_SPEAKER
                audio.available.firstOrNull { it.endpointType == target }?.let(CallRepository::requestEndpoint)
                    ?: TLog.w(TAG, "Audio-Umschalter: Ziel $target nicht verfügbar")
            }
        }
        ControlButton(
            Icons.Filled.Pause, stringResource(R.string.incall_hold),
            checked = call.state == CallState.HOLDING,
            enabled = call.canHold && (call.state == CallState.ACTIVE || call.state == CallState.HOLDING),
        ) { if (call.state == CallState.HOLDING) CallRepository.unhold(call.id) else CallRepository.hold(call.id) }
    }

    if (sheetOpen) {
        ModalBottomSheet(onDismissRequest = { sheetOpen = false }) {
            Text(
                stringResource(R.string.incall_audio_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            audio.available.forEach { endpoint ->
                val selected = endpoint.identifier == audio.current?.identifier
                ListItem(
                    leadingContent = { Icon(endpointIcon(endpoint.endpointType), contentDescription = null) },
                    trailingContent = { if (selected) Icon(Icons.Filled.Check, contentDescription = null) },
                    modifier = Modifier.clickable {
                        sheetOpen = false
                        if (!selected) CallRepository.requestEndpoint(endpoint)
                    },
                ) { Text(endpointLabel(endpoint)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconToggleButton(
            checked = checked,
            onCheckedChange = { onClick() },
            enabled = enabled,
            modifier = Modifier.size(64.dp),
        ) { Icon(icon, contentDescription = null) }
        Text(
            label, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp).semantics { role = Role.Switch },
        )
    }
}

private fun endpointIcon(type: Int?): ImageVector = when (type) {
    CallEndpoint.TYPE_SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
    CallEndpoint.TYPE_BLUETOOTH -> Icons.Filled.Bluetooth
    CallEndpoint.TYPE_WIRED_HEADSET -> Icons.Filled.Headset
    CallEndpoint.TYPE_STREAMING -> Icons.Filled.Cast
    else -> Icons.Filled.PhoneInTalk
}

@Composable
private fun endpointLabel(endpoint: CallEndpoint?): String = when (endpoint?.endpointType) {
    CallEndpoint.TYPE_EARPIECE -> stringResource(R.string.endpoint_earpiece)
    CallEndpoint.TYPE_SPEAKER -> stringResource(R.string.endpoint_speaker)
    CallEndpoint.TYPE_WIRED_HEADSET -> stringResource(R.string.endpoint_wired)
    CallEndpoint.TYPE_STREAMING -> stringResource(R.string.endpoint_streaming)
    // Bluetooth-Namen setzt das Fremdgerät – wie Anrufernamen bereinigen.
    CallEndpoint.TYPE_BLUETOOTH -> CallerTextSanitizer.sanitizeName(endpoint.endpointName.toString(), 32).text
        .ifEmpty { stringResource(R.string.endpoint_bluetooth) }
    else -> stringResource(R.string.endpoint_unknown)
}

// --- Mehrere Anrufe (Phase 5) --------------------------------------------------------------------

/** Die übrigen Anrufe oben als Leiste; Antippen eines gehaltenen Anrufs wechselt dorthin. */
@Composable
private fun OtherCallsBar(primary: CallUi, others: List<CallUi>) {
    others.forEach { other ->
        val canSwapTo = other.state == CallState.HOLDING && primary.state == CallState.ACTIVE
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                .clickable(enabled = canSwapTo) {
                    TLog.i(TAG, "Leiste: wechsle zu ${other.id}")
                    CallRepository.swap(primary.id, other.id)
                },
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (other.state == CallState.HOLDING) Icons.Filled.Pause else Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" ${title(other)}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(stateText(other), style = MaterialTheme.typography.labelLarge)
                if (canSwapTo) Icon(Icons.Filled.SwapCalls, contentDescription = stringResource(R.string.incall_swap), modifier = Modifier.padding(start = 8.dp).size(18.dp))
            }
        }
    }
}

/** Hinzufügen, Wechseln, Zusammenführen, Konferenz verwalten, Weiterleiten – je nach Fähigkeit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiCallControls(call: CallUi, others: List<CallUi>, all: List<CallUi>) {
    val context = LocalContext.current
    val canAdd by CallRepository.canAddCall.collectAsStateWithLifecycle()
    var conferenceOpen by remember { mutableStateOf(false) }
    var transferOpen by remember { mutableStateOf(false) }
    val held = others.firstOrNull { it.state == CallState.HOLDING }
    val mergeTarget = others.firstOrNull { it.id in call.conferenceableIds }
    val canMerge = mergeTarget != null || (call.canMerge && others.isNotEmpty())
    val canSwap = (held != null && call.state == CallState.ACTIVE) || call.canSwap
    val canTransfer = Build.VERSION.SDK_INT >= 37 && (call.canTransfer || call.canTransferConsultative)
    val talking = call.state == CallState.ACTIVE || call.state == CallState.HOLDING

    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ControlButton(Icons.Filled.AddIcCall, stringResource(R.string.incall_add_call), checked = false, enabled = canAdd && talking) {
            TLog.i(TAG, "Anruf hinzufügen → Wähltastatur")
            context.startActivity(Intent(Intent.ACTION_DIAL).setClass(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (others.isNotEmpty() || call.canSwap) {
            ControlButton(Icons.Filled.SwapCalls, stringResource(R.string.incall_swap), checked = false, enabled = canSwap) {
                CallRepository.swap(call.id, held?.id ?: call.id)
            }
            ControlButton(Icons.AutoMirrored.Filled.CallMerge, stringResource(R.string.incall_merge), checked = false, enabled = canMerge) {
                CallRepository.merge(call.id, mergeTarget?.id)
            }
        }
        if (call.isConference && call.childIds.isNotEmpty()) {
            ControlButton(Icons.Filled.Groups, stringResource(R.string.incall_manage_conference), checked = conferenceOpen, enabled = true) { conferenceOpen = true }
        }
        if (canTransfer) {
            ControlButton(Icons.AutoMirrored.Filled.PhoneForwarded, stringResource(R.string.incall_transfer), checked = transferOpen, enabled = talking) { transferOpen = true }
        }
    }

    if (conferenceOpen) {
        ModalBottomSheet(onDismissRequest = { conferenceOpen = false }) {
            Text(
                stringResource(R.string.incall_manage_conference), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            all.filter { it.id in call.childIds }.forEach { child ->
                ListItem(
                    trailingContent = {
                        Row {
                            if (child.canSeparate) {
                                TextButton(onClick = { conferenceOpen = false; CallRepository.splitFromConference(child.id) }) { Text(stringResource(R.string.incall_private)) }
                            }
                            if (child.canDisconnectFromConference) {
                                IconButton(onClick = { CallRepository.disconnect(child.id) }) {
                                    Icon(Icons.Filled.CallEnd, contentDescription = stringResource(R.string.incall_hangup), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    },
                ) { Text(title(child), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (transferOpen) {
        TransferDialog(call, others.firstOrNull { call.canTransferConsultative && it.state != CallState.RINGING }) { transferOpen = false }
    }
}

/** Weiterleiten (API 37): an eine Nummer (blind) oder an den anderen laufenden Anruf. */
@Composable
private fun TransferDialog(call: CallUi, consultTarget: CallUi?, onDismiss: () -> Unit) {
    var number by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.incall_transfer)) },
        text = {
            Column {
                if (call.canTransfer) {
                    OutlinedTextField(
                        value = number,
                        onValueChange = { number = CallerTextSanitizer.sanitizeNumber(it) },
                        label = { Text(stringResource(R.string.incall_transfer_number)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    )
                }
                if (consultTarget != null) {
                    TextButton(onClick = { CallRepository.transferTo(call.id, consultTarget.id); onDismiss() }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(R.string.incall_transfer_to_call, title(consultTarget)))
                    }
                }
            }
        },
        confirmButton = {
            if (call.canTransfer) {
                TextButton(enabled = number.isNotEmpty(), onClick = { CallRepository.transfer(call.id, number); onDismiss() }) {
                    Text(stringResource(R.string.incall_transfer_confirm))
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

// --- SIM-Auswahl (STATE_SELECT_PHONE_ACCOUNT) ----------------------------------------------------

/** Telecom fragt nach der SIM. Auflegen (unten) bricht den Anruf ab. */
@Composable
private fun AccountPicker(callId: String) {
    val context = LocalContext.current
    val choices = remember(callId) { CallRepository.accountChoices(context, callId) }
    var setDefault by rememberSaveable(callId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.incall_select_sim), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
        choices.forEach { account ->
            val suggestion = when (account.suggestion) {
                PhoneAccounts.Suggestion.FREQUENT -> stringResource(R.string.incall_sim_suggested_frequent)
                PhoneAccounts.Suggestion.INTRA_CARRIER -> stringResource(R.string.incall_sim_suggested_carrier)
                PhoneAccounts.Suggestion.OTHER -> stringResource(R.string.incall_sim_suggested)
                null -> null
            }
            ListItem(
                leadingContent = {
                    Icon(Icons.Filled.SimCard, contentDescription = null, tint = account.color?.let(::Color) ?: MaterialTheme.colorScheme.primary)
                },
                supportingContent = suggestion?.let { { Text(it) } },
                modifier = Modifier.clickable {
                    TLog.i(TAG, "SIM gewählt: #${choices.indexOf(account) + 1}, als Standard=$setDefault")
                    CallRepository.selectAccount(callId, account.handle, setDefault)
                },
            ) { Text(account.label) }
        }
        if (choices.isEmpty()) {
            Text(stringResource(R.string.incall_sim_none), color = MaterialTheme.colorScheme.error)
        }
        Row(
            Modifier.fillMaxWidth().clickable { setDefault = !setDefault }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = setDefault, onCheckedChange = { setDefault = it })
            Text(stringResource(R.string.incall_sim_remember))
        }
    }
}

// --- DTMF-Tastatur -------------------------------------------------------------------------------

private val KEYS = listOf("123", "456", "789", "*0#")

/** Taste gedrückt = Ton läuft (play/stop wie am Festnetz). Eingegebenes nur auf dem Bildschirm, nie im Log. */
@Composable
private fun DtmfKeypad(callId: String) {
    var typed by rememberSaveable(callId) { mutableStateOf("") }
    Text(
        typed.takeLast(24), style = MaterialTheme.typography.headlineMedium, maxLines = 1,
        modifier = Modifier.padding(bottom = 16.dp),
    )
    KEYS.forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            row.forEach { key ->
                Box(
                    Modifier
                        .padding(6.dp)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .semantics { contentDescription = key.toString(); role = Role.Button }
                        .pointerInput(callId, key) {
                            detectTapGestures(onPress = {
                                typed += key
                                CallRepository.playDtmf(callId, key)
                                try {
                                    tryAwaitRelease()
                                } finally {
                                    CallRepository.stopDtmf(callId)
                                }
                            })
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(key.toString(), style = MaterialTheme.typography.headlineMedium) }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}

/** Nummer mit `;` (Warten): erst nach Bestätigung werden die restlichen Ziffern gesendet. */
@Composable
private fun PostDialDialog(callId: String, remaining: String) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.incall_postdial_title)) },
        text = { Text(stringResource(R.string.incall_postdial_body, CallerTextSanitizer.sanitizeNumber(remaining))) },
        confirmButton = {
            TextButton(onClick = { CallRepository.postDialContinue(callId, true) }) { Text(stringResource(R.string.incall_postdial_send)) }
        },
        dismissButton = {
            TextButton(onClick = { CallRepository.postDialContinue(callId, false) }) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** „Mit Nachricht ablehnen“: eigene Vorlagen, Antworten des Systems und freier Text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RejectWithMessage(id: String) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.padding(top = 8.dp)) {
        Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null)
        Text("  " + stringResource(R.string.incall_reject_sms))
    }
    if (!open) return
    val templates by TelefonStore.templates.collectAsStateWithLifecycle()
    val canned = remember(id) { CallRepository.cannedResponses(id) }
    val choices = remember(templates, canned) { (templates.map { it.text } + canned).distinct() }
    var custom by remember { mutableStateOf("") }
    val send = { text: String ->
        open = false
        TLog.i(TAG, "Ablehnen mit Nachricht gewählt")
        CallRepository.rejectWithMessage(id, text)
    }
    ModalBottomSheet(onDismissRequest = { open = false }) {
        Text(
            stringResource(R.string.incall_reject_sms), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Column(Modifier.verticalScroll(rememberScrollState())) {
            choices.forEach { text ->
                ListItem(modifier = Modifier.clickable { send(text) }) { Text(text) }
            }
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it.take(CallRepository.MAX_REJECT_MESSAGE) },
                label = { Text(stringResource(R.string.incall_reject_sms_custom)) },
                trailingIcon = {
                    IconButton(onClick = { send(custom) }, enabled = custom.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.incall_reject_sms_send))
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

// --- RTT (Phase 7) -------------------------------------------------------------------------------

/** „RTT starten/beenden“ – nur im aktiven Gespräch und nur, wenn die Gegenseite RTT kann oder es schon läuft. */
@Composable
private fun RttControls(call: CallUi, rtt: RttSessions.Session?) {
    if (call.state != CallState.ACTIVE) return
    val running = call.isRtt || rtt?.active == true
    if (!running && !call.remoteSupportsRtt) return
    TextButton(onClick = {
        TLog.i(TAG, if (running) "RTT beenden angetippt" else "RTT anfordern angetippt")
        if (running) CallRepository.stopRtt(call.id) else CallRepository.requestRtt(call.id)
    }) {
        Icon(Icons.Filled.Keyboard, contentDescription = null)
        Text("  " + stringResource(if (running) R.string.incall_rtt_stop else R.string.incall_rtt_start))
    }
    if (rtt?.failed == true && !running) {
        Text(stringResource(R.string.incall_rtt_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Verlauf (eigene Zeilen rechts) und Eingabe; gesendet wird zeilenweise. */
@Composable
private fun RttPanel(id: String, modifier: Modifier) {
    val sessions by RttSessions.sessions.collectAsStateWithLifecycle()
    val lines = sessions[id]?.lines.orEmpty()
    var input by rememberSaveable(id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex) }
    Column(modifier.fillMaxWidth().padding(top = 12.dp)) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            state = listState,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(lines.size) { i ->
                val line = lines[i]
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.fromMe) Arrangement.End else Arrangement.Start) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (line.fromMe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) { Text(line.text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
                }
            }
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(RttSessions.MAX_SEND_CHARS) },
            label = { Text(stringResource(R.string.incall_rtt_input)) },
            trailingIcon = {
                IconButton(onClick = { RttSessions.send(id, input); input = "" }, enabled = input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.incall_rtt_send))
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun RttRequestDialog(id: String, requestId: Int) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(stringResource(R.string.incall_rtt_request_title)) },
        text = { Text(stringResource(R.string.incall_rtt_request_body)) },
        confirmButton = { TextButton(onClick = { CallRepository.respondToRttRequest(id, requestId, true) }) { Text(stringResource(R.string.incall_rtt_accept)) } },
        dismissButton = { TextButton(onClick = { CallRepository.respondToRttRequest(id, requestId, false) }) { Text(stringResource(R.string.incall_rtt_decline)) } },
    )
}
