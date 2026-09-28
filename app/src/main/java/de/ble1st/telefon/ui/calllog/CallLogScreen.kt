package de.ble1st.telefon.ui.calllog

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.rememberCoroutineScope
import de.ble1st.telefon.blocked.BlockedNumbers
import de.ble1st.telefon.ui.blocking.addResultText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.provider.CallLog
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.automirrored.filled.PhoneForwarded
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.telefon.R
import de.ble1st.telefon.calllog.CallLogEntry
import de.ble1st.telefon.calllog.CallLogGroup
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.calllog.CallType
import de.ble1st.telefon.calllog.DayBucket
import de.ble1st.telefon.dial.DialRequest
import de.ble1st.telefon.dial.OutgoingCalls
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.ui.common.ContactAvatar
import de.ble1st.telefon.ui.common.ExternalActions
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import java.time.ZoneId

private const val TAG = "CallLogUi"

/**
 * Anrufliste (Start-Tab). [missedRequest] ≠ null schaltet einmalig auf „Verpasst“ (aus der
 * Benachrichtigung oder `ACTION_VIEW` mit Anruflisten-Typ).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CallLogScreen(
    missedRequest: Long?,
    onMissedRequestHandled: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDialpad: () -> Unit,
    onOpenSetup: () -> Unit,
    vm: CallLogViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmDelete by remember { mutableStateOf<CallLogGroup?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(missedRequest) {
        if (missedRequest != null) {
            vm.setMissedOnly(true)
            onMissedRequestHandled()
        }
    }
    // Angesehen = gelesen: verpasste Anrufe markieren und die Benachrichtigung entfernen.
    LifecycleResumeEffect(Unit) {
        vm.recheckPermission()
        vm.markMissedSeen()
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_calllog)) },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.action_settings)) }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more)) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.calllog_delete_all)) },
                            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                            enabled = state.groups.isNotEmpty(),
                            onClick = { menuOpen = false; confirmDeleteAll = true },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onOpenDialpad) {
                Icon(Icons.Filled.Dialpad, contentDescription = stringResource(R.string.nav_dialpad), modifier = Modifier.size(36.dp))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!state.canRead) {
                PermissionHint(onOpenSetup)
                return@Column
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = !filter.missedOnly, onClick = { vm.setMissedOnly(false) }, label = { Text(stringResource(R.string.calllog_filter_all)) })
                FilterChip(selected = filter.missedOnly, onClick = { vm.setMissedOnly(true) }, label = { Text(stringResource(R.string.calllog_filter_missed)) })
                if (accounts.size > 1) {
                    accounts.forEach { a ->
                        FilterChip(
                            selected = filter.account == a,
                            onClick = { vm.setAccount(if (filter.account == a) null else a) },
                            label = { Text(a.label) },
                        )
                    }
                }
            }
            if (state.loaded && state.groups.isEmpty()) {
                Text(
                    stringResource(if (filter.missedOnly) R.string.calllog_empty_missed else R.string.calllog_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                )
            }
            CallLogList(
                groups = state.groups,
                hasMore = state.hasMore,
                expanded = expanded,
                onToggle = { expanded = if (expanded == it) null else it },
                onLoadMore = vm::loadMore,
                onDelete = { confirmDelete = it },
                vm = vm,
            )
        }
    }

    confirmDelete?.let { group ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(pluralStringResource(R.plurals.calllog_delete_title, group.entries.size, group.entries.size)) },
            confirmButton = {
                TextButton(onClick = { vm.delete(group.ids); confirmDelete = null; expanded = null }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text(stringResource(R.string.calllog_delete_all_title)) },
            text = { Text(stringResource(R.string.calllog_delete_all_body)) },
            confirmButton = {
                TextButton(onClick = { vm.deleteAll(); confirmDeleteAll = false }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteAll = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun PermissionHint(onOpenSetup: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.calllog_no_permission), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        FilledTonalButton(onClick = onOpenSetup, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.settings_setup)) }
    }
}

@Composable
private fun CallLogList(
    groups: List<CallLogGroup>,
    hasMore: Boolean,
    expanded: Long?,
    onToggle: (Long) -> Unit,
    onLoadMore: () -> Unit,
    onDelete: (CallLogGroup) -> Unit,
    vm: CallLogViewModel,
) {
    val listState = rememberLazyListState()
    val zone = remember { ZoneId.systemDefault() }
    val now = remember(groups) { System.currentTimeMillis() }
    // Kurz vor dem Ende nachladen.
    LaunchedEffect(listState, hasMore) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to listState.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .filter { (last, total) -> hasMore && last != null && last >= total - 15 }
            .collect { onLoadMore() }
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        var lastBucket: DayBucket? = null
        groups.forEach { group ->
            val bucket = CallLogGrouping.bucket(group.first.date, now, zone)
            if (bucket != lastBucket) {
                lastBucket = bucket
                item(key = "h${group.key}", contentType = "header") { DayHeader(bucket) }
            }
            item(key = group.key, contentType = "row") {
                CallLogRow(group, expanded == group.key, { onToggle(group.key) }, { onDelete(group) }, vm)
            }
        }
    }
}

@Composable
private fun DayHeader(bucket: DayBucket) {
    val context = LocalContext.current
    val text = when (bucket) {
        DayBucket.Today -> stringResource(R.string.calllog_today)
        DayBucket.Yesterday -> stringResource(R.string.calllog_yesterday)
        is DayBucket.Earlier -> DateUtils.formatDateTime(
            context,
            bucket.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY,
        )
    }
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun CallLogRow(group: CallLogGroup, expanded: Boolean, onToggle: () -> Unit, onDelete: () -> Unit, vm: CallLogViewModel) {
    val expandedState = stringResource(if (expanded) R.string.a11y_expanded else R.string.a11y_collapsed)
    val context = LocalContext.current
    val e = group.first
    val missed = group.entries.any { it.type == CallType.MISSED }
    val unseen = group.entries.any { it.isNew && it.type == CallType.MISSED }
    val title = callLogTitle(e)
    val sim = vm.accountLabel(e)
    Column {
        ListItem(
            leadingContent = { ContactAvatar(e.name, e.photoUri, fallback = if (e.numberHidden) Icons.Outlined.PersonOff else Icons.Filled.Person) },
            supportingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    group.entries.take(3).forEach { TypeIcon(it.type) }
                    if (group.entries.size > 1) Text(" (${group.entries.size})", style = MaterialTheme.typography.bodySmall)
                    if (e.isBusiness) Icon(Icons.Filled.Business, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                    val meta = listOfNotNull(sim, DateUtils.formatDateTime(context, e.date, DateUtils.FORMAT_SHOW_TIME)).joinToString(" · ")
                    Text("  $meta", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            trailingContent = {
                if (!e.numberHidden) {
                    IconButton(onClick = {
                        TLog.i(TAG, "Rückruf aus der Anrufliste")
                        val result = OutgoingCalls.place(context, DialRequest(e.number), vm.callbackAccount(e))
                        if (result !is OutgoingCalls.Result.Placed) Toast.makeText(context, R.string.dial_failed, Toast.LENGTH_SHORT).show()
                    }) { Icon(Icons.Filled.Call, contentDescription = stringResource(R.string.calllog_call_back)) }
                }
            },
            // TalkBack: „Doppeltippen, um Aktionen anzuzeigen“ plus Zustand aufgeklappt/zugeklappt.
            modifier = Modifier
                .clickable(onClickLabel = stringResource(if (expanded) R.string.a11y_hide_actions else R.string.a11y_show_actions), onClick = onToggle)
                .semantics { stateDescription = expandedState },
        ) {
            Text(
                title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (missed) MaterialTheme.colorScheme.error else Color.Unspecified,
                fontWeight = if (unseen) FontWeight.Bold else null,
            )
        }
        AnimatedVisibility(expanded) { ExpandedActions(group, onDelete) }
    }
}

@Composable
private fun ExpandedActions(group: CallLogGroup, onDelete: () -> Unit) {
    val context = LocalContext.current
    val e = group.first
    var showHistory by rememberSaveable(group.key) { mutableStateOf(false) }
    // null = Sperren nicht möglich (nicht Standard-App) oder noch nicht geprüft
    var blocked by remember(e.number) { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(e.number) {
        if (e.numberHidden) return@LaunchedEffect
        blocked = withContext(Dispatchers.IO) {
            if (BlockedNumbers.canBlock(context)) BlockedNumbers.isBlocked(context, e.number) else null
        }
    }
    Column(Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp, bottom = 8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!e.numberHidden) {
                ActionButton(Icons.AutoMirrored.Filled.Message, stringResource(R.string.action_sms)) { ExternalActions.sms(context, e.number) }
                if (e.lookupUri != null) {
                    ActionButton(Icons.Filled.Person, stringResource(R.string.calllog_open_contact)) { ExternalActions.viewContact(context, e.lookupUri) }
                } else {
                    ActionButton(Icons.Filled.PersonAdd, stringResource(R.string.calllog_add_contact)) { ExternalActions.addToContacts(context, e.number) }
                }
                ActionButton(Icons.Filled.ContentCopy, stringResource(R.string.action_copy)) { ExternalActions.copy(context, e.number) }
                blocked?.let { isBlocked ->
                    ActionButton(Icons.Filled.Block, stringResource(if (isBlocked) R.string.blocked_unblock else R.string.blocked_block)) {
                        scope.launch {
                            val text = withContext(Dispatchers.IO) {
                                if (isBlocked) {
                                    if (BlockedNumbers.remove(context, e.number)) R.string.blocked_unblocked else R.string.blocked_failed
                                } else addResultText(BlockedNumbers.add(context, e.number))
                            }
                            blocked = withContext(Dispatchers.IO) { BlockedNumbers.isBlocked(context, e.number) }
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            ActionButton(Icons.Filled.History, stringResource(R.string.calllog_history)) { showHistory = !showHistory }
            ActionButton(Icons.Filled.Delete, stringResource(R.string.action_delete), onClick = onDelete)
        }
        if (showHistory) {
            group.entries.forEach { entry ->
                Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeIcon(entry.type)
                    val duration = if (entry.durationSec > 0) " · " + DateUtils.formatElapsedTime(entry.durationSec) else ""
                    Text(
                        " ${typeLabel(entry.type)} · ${DateUtils.formatDateTime(context, entry.date, DateUtils.FORMAT_SHOW_TIME)}$duration",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(" $label")
    }
}

@Composable
private fun TypeIcon(type: CallType) {
    val (icon, tint) = when (type) {
        CallType.INCOMING -> Icons.AutoMirrored.Filled.CallReceived to MaterialTheme.colorScheme.primary
        CallType.OUTGOING -> Icons.AutoMirrored.Filled.CallMade to MaterialTheme.colorScheme.primary
        CallType.MISSED -> Icons.AutoMirrored.Filled.CallMissed to MaterialTheme.colorScheme.error
        CallType.VOICEMAIL -> Icons.Filled.Voicemail to MaterialTheme.colorScheme.primary
        CallType.REJECTED -> Icons.Filled.CallEnd to MaterialTheme.colorScheme.error
        CallType.BLOCKED -> Icons.Filled.Block to MaterialTheme.colorScheme.error
        CallType.ANSWERED_EXTERNALLY -> Icons.AutoMirrored.Filled.PhoneForwarded to MaterialTheme.colorScheme.onSurfaceVariant
        CallType.UNKNOWN -> Icons.Filled.Call to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(icon, contentDescription = typeLabel(type), tint = tint, modifier = Modifier.size(16.dp))
}

@Composable
private fun typeLabel(type: CallType): String = stringResource(
    when (type) {
        CallType.INCOMING -> R.string.calltype_incoming
        CallType.OUTGOING -> R.string.calltype_outgoing
        CallType.MISSED -> R.string.calltype_missed
        CallType.VOICEMAIL -> R.string.calltype_voicemail
        CallType.REJECTED -> R.string.calltype_rejected
        CallType.BLOCKED -> R.string.calltype_blocked
        CallType.ANSWERED_EXTERNALLY -> R.string.calltype_elsewhere
        CallType.UNKNOWN -> R.string.calltype_unknown
    },
)

@Composable
fun callLogTitle(e: CallLogEntry): String = when {
    e.name != null -> e.name
    e.number.isNotEmpty() -> e.number
    e.presentation == CallLog.Calls.PRESENTATION_RESTRICTED -> stringResource(R.string.incall_presentation_restricted)
    e.presentation == CallLog.Calls.PRESENTATION_PAYPHONE -> stringResource(R.string.incall_presentation_payphone)
    e.presentation == CallLog.Calls.PRESENTATION_UNAVAILABLE -> stringResource(R.string.incall_presentation_unavailable)
    else -> stringResource(R.string.incall_unknown_caller)
}
