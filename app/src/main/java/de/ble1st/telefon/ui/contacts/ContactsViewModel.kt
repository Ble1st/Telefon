package de.ble1st.telefon.ui.contacts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.telefon.calllog.CallLogRepository
import de.ble1st.telefon.contacts.ContactLookup
import de.ble1st.telefon.contacts.ContactsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** Kontakte + Favoriten + Häufig; lädt bei jeder Änderung der Kontakte oder der Anrufliste neu. */
class ContactsViewModel(app: Application) : AndroidViewModel(app) {
    data class State(
        val contacts: List<ContactsRepository.Contact> = emptyList(),
        val frequent: List<ContactsRepository.Frequent> = emptyList(),
        val loaded: Boolean = false,
        val canRead: Boolean = true,
    ) {
        val starred: List<ContactsRepository.Contact> get() = contacts.filter { it.starred }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        combine(ContactsRepository.changes(app), CallLogRepository.changes(app)) { _, _ -> }
            .map {
                State(
                    contacts = ContactsRepository.list(app),
                    frequent = ContactsRepository.frequent(app),
                    loaded = true,
                    canRead = ContactLookup.canRead(app),
                )
            }
            .flowOn(Dispatchers.IO)
            .onEach { _state.value = it }
            .launchIn(viewModelScope)
    }
}
