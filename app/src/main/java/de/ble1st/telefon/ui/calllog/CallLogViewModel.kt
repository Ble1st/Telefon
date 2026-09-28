package de.ble1st.telefon.ui.calllog

import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.withContext
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.telefon.calllog.CallLogEntry
import de.ble1st.telefon.calllog.CallLogGroup
import de.ble1st.telefon.calllog.CallLogGrouping
import de.ble1st.telefon.calllog.CallLogRepository
import de.ble1st.telefon.calllog.CallType
import de.ble1st.telefon.log.TLog
import de.ble1st.telefon.notify.MissedCallNotifier
import de.ble1st.telefon.telecom.PhoneAccounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * Anrufliste: lädt seitenweise ([PAGE] Einträge mehr bei jedem Nachladen), lädt bei jeder Änderung
 * der System-Anrufliste neu, gruppiert und filtert (verpasst, SIM).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CallLogViewModel(app: Application) : AndroidViewModel(app) {
    data class Filter(val missedOnly: Boolean = false, val account: PhoneAccounts.Account? = null)

    data class State(
        val groups: List<CallLogGroup> = emptyList(),
        val loaded: Boolean = false,
        val hasMore: Boolean = false,
        val canRead: Boolean = true,
    )

    private val _filter = MutableStateFlow(Filter())
    val filter: StateFlow<Filter> = _filter.asStateFlow()

    private val limit = MutableStateFlow(PAGE)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _accounts = MutableStateFlow<List<PhoneAccounts.Account>>(emptyList())
    val accounts: StateFlow<List<PhoneAccounts.Account>> = _accounts.asStateFlow()

    /**
     * Berechtigungsstand. Ohne READ_CALL_LOG scheitert die Anmeldung des ContentObservers, und eine
     * später erteilte Berechtigung (z. B. per Rolle in der Einrichtung) meldet keine Änderung –
     * deshalb bei jedem onResume prüfen und bei Wechsel Observer und Daten neu holen.
     */
    private val permission = MutableStateFlow(CallLogRepository.canRead(app) to PhoneAccounts.canRead(app))

    fun recheckPermission() {
        val now = CallLogRepository.canRead(getApplication()) to PhoneAccounts.canRead(getApplication())
        if (now != permission.value) {
            TLog.i(TAG, "Berechtigung geändert: Anrufliste=${now.first} Telefonstatus=${now.second} → neu laden")
            permission.value = now
        }
    }

    init {
        permission.onEach { _accounts.value = withContext(Dispatchers.IO) { PhoneAccounts.list(app) } }.launchIn(viewModelScope)
        combine(permission.flatMapLatest { CallLogRepository.changes(app) }, _filter, limit) { _, f, l -> f to l }
            .mapLatest { (f, l) ->
                val entries = CallLogRepository.load(app, l, if (f.missedOnly) CallType.MISSED else null)
                val filtered = f.account?.let { a -> entries.filter { it.accountId == a.handle.id && it.accountComponent == a.handle.componentName.flattenToString() } } ?: entries
                State(
                    groups = CallLogGrouping.group(filtered, ZoneId.systemDefault()),
                    loaded = true,
                    hasMore = entries.size >= l,
                    canRead = CallLogRepository.canRead(app),
                )
            }
            .flowOn(Dispatchers.IO)
            .onEach { _state.value = it }
            .launchIn(viewModelScope)
    }

    fun setMissedOnly(on: Boolean) {
        TLog.d(TAG, "Filter verpasst=$on")
        _filter.value = _filter.value.copy(missedOnly = on)
    }

    fun setAccount(account: PhoneAccounts.Account?) {
        TLog.d(TAG, "Filter SIM=${account?.let { a -> "#${_accounts.value.indexOf(a) + 1}" } ?: "alle"}")
        _filter.value = _filter.value.copy(account = account)
    }

    fun loadMore() {
        if (!_state.value.hasMore) return
        limit.value += PAGE
        TLog.d(TAG, "Nachladen → Limit ${limit.value}")
    }

    fun delete(ids: List<Long>) = viewModelScope.launch(Dispatchers.IO) { CallLogRepository.delete(getApplication(), ids) }

    fun deleteAll() = viewModelScope.launch(Dispatchers.IO) { CallLogRepository.deleteAll(getApplication()) }

    /** Beim Anzeigen der Anrufliste: verpasste Anrufe gelten als gesehen, Benachrichtigung weg. */
    fun markMissedSeen() = viewModelScope.launch(Dispatchers.IO) {
        CallLogRepository.markMissedRead(getApplication())
        MissedCallNotifier(getApplication()).cancel()
    }

    /** Handle für den Rückruf über dieselbe SIM – nur, wenn es die SIM noch gibt. */
    fun callbackAccount(entry: CallLogEntry) =
        CallLogRepository.accountHandle(entry)?.takeIf { h -> _accounts.value.any { it.handle == h } }

    fun accountLabel(entry: CallLogEntry): String? {
        if (_accounts.value.size < 2) return null
        return _accounts.value.firstOrNull { it.handle.id == entry.accountId }?.label
    }

    private companion object {
        const val TAG = "CallLogVM"
        const val PAGE = 200
    }
}
