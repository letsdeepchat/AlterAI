package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.repository.ContactsLookup
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.telecom.OutgoingCalls
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class DialerViewModel @Inject constructor(
    private val contacts: ContactsLookup,
    private val outgoing: OutgoingCalls,
) : ViewModel() {

    private val _state = MutableStateFlow(DialerUiState())
    val state: StateFlow<DialerUiState> = _state.asStateFlow()

    /** One-shot request to the Activity to ask for CALL_PHONE. */
    val needsCallPermission = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            _state.map { it.query.ifBlank { it.input } }.distinctUntilChanged().debounce(150).collect { q ->
                // Results exist only in this ViewModel's memory; never persisted.
                val found = withContext(Dispatchers.IO) { contacts.search(q) }.map { ContactUi(it.id, it.name, it.number) }
                _state.update { it.copy(contacts = found, contactsPermission = contacts.hasPermission()) }
            }
        }
    }

    fun prefill(number: String) = setInput(number.filter { it.isDigit() || it in "+*#" })
    fun digit(d: String) = setInput(_state.value.input + d)
    fun longZero() = setInput(_state.value.input + "+")
    fun backspace() = setInput(_state.value.input.dropLast(1))
    fun query(q: String) = _state.update { it.copy(query = q) }
    fun pick(c: ContactUi) = setInput(c.number)

    fun call() {
        val n = _state.value.input
        if (n.isBlank()) return
        if (!outgoing.canPlace()) { needsCallPermission.value = true; return }
        outgoing.place(n)
    }

    private fun setInput(v: String) = _state.update { it.copy(input = v.take(32), isEmergency = v.length in 3..6 && outgoing.isEmergency(v)) }
}
