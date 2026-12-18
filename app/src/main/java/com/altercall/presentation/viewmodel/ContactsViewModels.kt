package com.altercall.presentation.viewmodel

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.ContactAccount
import com.altercall.data.repository.ContactDetail
import com.altercall.data.repository.ContactSummary
import com.altercall.data.repository.ContactsDirectory
import com.altercall.domain.formatName
import com.altercall.domain.sortKey
import com.altercall.presentation.ui.model.AccountUi
import com.altercall.presentation.ui.model.ContactDetailUi
import com.altercall.presentation.ui.model.ContactKindFilter
import com.altercall.presentation.ui.model.ContactRowUi
import com.altercall.presentation.ui.model.ContactsUiState
import com.altercall.presentation.ui.model.LabeledValueUi
import com.altercall.presentation.ui.model.NewContactUi
import com.altercall.presentation.ui.model.filterContactRows
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Shared by the three contact screens: what the Activity must do next. */
sealed interface ContactEvent {
    data class Toast(val text: String) : ContactEvent
    /** Ask for WRITE_CONTACTS, then call the ViewModel's retry. */
    data object NeedWrite : ContactEvent
    data class Saved(val contactId: Long) : ContactEvent
    data object Done : ContactEvent
}

/**
 * Dialer › Contacts. The list is read from Android's contacts provider each time the screen is
 * shown and lives only in this ViewModel; Callion never stores it.
 */
@HiltViewModel
class ContactsViewModel @Inject constructor(
    private val directory: ContactsDirectory,
    settings: SettingsRepository,
    vault: com.altercall.data.repository.VaultRepository,
) : ViewModel() {
    /** Contacts with a number in the secret vault are shown only there (1.4.0). */
    private val privateNumbers = vault.privateNumbers()

    private val query = MutableStateFlow("")
    private val filters = MutableStateFlow(emptySet<ContactKindFilter>())
    private val all = MutableStateFlow<List<ContactSummary>?>(null)
    private val needsPermission = MutableStateFlow(false)
    private val _events = Channel<ContactEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private var pendingAdd: Pair<Long, String>? = null

    val state: StateFlow<ContactsUiState> = combine(
        query, filters, combine(all, privateNumbers) { list, private -> list?.filterNot { c -> c.phones.any(private::hides) } },
        needsPermission, settings.settings,
    ) { q, f, list, perm, s ->
        val rows = list.orEmpty()
            .sortedWith(compareBy<ContactSummary>({ sortKey(it.name, s.contactSort) }, { it.name.lowercase() }))
            .map { it.toRow(formatName(it.name, s.nameFormat)) }
        ContactsUiState(q, f, filterContactRows(rows, q, f), rows.size, loading = list == null && !perm, needsPermission = perm)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContactsUiState())

    fun load() = viewModelScope.launch {
        if (!directory.canRead()) { needsPermission.value = true; all.value = emptyList(); return@launch }
        needsPermission.value = false
        all.value = withContext(Dispatchers.IO) { directory.all() }
    }

    fun setQuery(q: String) { query.value = q }
    fun toggleFilter(f: ContactKindFilter) = filters.update { if (f in it) it - f else it + f }

    /** Keypad › Add to a contact. */
    fun addNumber(contactId: Long, number: String) = viewModelScope.launch {
        if (!directory.canWrite()) { pendingAdd = contactId to number; _events.send(ContactEvent.NeedWrite); return@launch }
        val name = all.value?.firstOrNull { it.id == contactId }?.name ?: "the contact"
        val ok = withContext(Dispatchers.IO) { directory.addNumber(contactId, number) }
        _events.send(ContactEvent.Toast(if (ok) "Added $number to $name" else "Couldn't add the number"))
        if (ok) _events.send(ContactEvent.Saved(contactId))
    }

    fun onWritePermission(granted: Boolean) {
        val p = pendingAdd ?: return
        pendingAdd = null
        if (granted) addNumber(p.first, p.second)
        else viewModelScope.launch { _events.send(ContactEvent.Toast("Callion needs permission to change contacts")) }
    }

    private fun ContactSummary.toRow(display: String) = ContactRowUi(id, display, phones.firstOrNull(), email, company, photoThumbUri, starred)
}

/** Contact screen: Call, Message, Share info, Add to favorites, View contact. */
@HiltViewModel
class ContactDetailViewModel @Inject constructor(
    private val directory: ContactsDirectory,
    private val rules: com.altercall.data.repository.RuleRepository,
    private val cc: com.altercall.data.repository.CountryCodeProvider,
    handle: SavedStateHandle,
) : ViewModel() {

    private val id: Long = handle.get<String>("id")?.toLongOrNull() ?: handle.get<Long>("id") ?: 0L
    private val _state = MutableStateFlow(ContactDetailUi(id = id))
    val state: StateFlow<ContactDetailUi> = _state.asStateFlow()
    private val _events = Channel<ContactEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private var detail: ContactDetail? = null
    private var pendingStar = false

    fun load() = viewModelScope.launch {
        val d = withContext(Dispatchers.IO) { directory.detail(id) }
        detail = d
        _state.value = d?.toUi() ?: ContactDetailUi(id = id, loading = false, missing = true)
    }

    fun toggleFavourite() = viewModelScope.launch {
        if (!directory.canWrite()) { pendingStar = true; _events.send(ContactEvent.NeedWrite); return@launch }
        val want = !_state.value.starred
        val ok = withContext(Dispatchers.IO) { directory.setStarred(id, want) }
        if (ok) {
            _state.update { it.copy(starred = want) }
            _events.send(ContactEvent.Toast(if (want) "Added to favorites" else "Removed from favorites"))
        } else _events.send(ContactEvent.Toast("Couldn't update favorites"))
    }

    fun onWritePermission(granted: Boolean) {
        if (!pendingStar) return
        pendingStar = false
        if (granted) toggleFavourite()
        else viewModelScope.launch { _events.send(ContactEvent.Toast("Callion needs permission to change contacts")) }
    }

    /** Block this number for calls and texts (same list as Block & filter). */
    fun block(number: String) = viewModelScope.launch {
        val e164 = cc.normalize(number) ?: run { _events.send(ContactEvent.Toast("That doesn't look like a phone number")); return@launch }
        rules.remove(com.altercall.domain.RuleType.ALLOW, e164)
        rules.add(com.altercall.domain.RuleType.BLOCK, e164, _state.value.name.takeIf { it.isNotBlank() })
        _events.send(ContactEvent.Toast("$number is blocked for calls and texts"))
    }

    /** Android's own contact card (View contact / Edit). */
    fun lookupUri(): Uri? = detail?.let { directory.lookupUri(it.id, it.lookupKey) }

    /** Share info: a plain-text card any app can receive. Nothing leaves the phone unless the user picks a target. */
    fun shareText(): String = shareText(_state.value)

    private fun ContactDetail.toUi() = ContactDetailUi(
        id, name, company, jobTitle, photoUri, starred,
        phones.map { LabeledValueUi(it.label, it.value) }, emails.map { LabeledValueUi(it.label, it.value) },
        savedIn, loading = false, missing = false,
    )

    companion object {
        fun shareText(c: ContactDetailUi): String = buildString {
            append(c.name)
            listOfNotNull(c.jobTitle, c.company).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { append('\n').append(it.joinToString(", ")) }
            c.phones.forEach { append('\n').append(it.label).append(": ").append(it.value) }
            c.emails.forEach { append('\n').append(it.label).append(": ").append(it.value) }
        }
    }
}

/** Create contact, with the account (Google, Exchange, SIM, this phone) it's saved to. */
@HiltViewModel
class NewContactViewModel @Inject constructor(
    private val directory: ContactsDirectory,
    handle: SavedStateHandle,
) : ViewModel() {

    private val _state = MutableStateFlow(NewContactUi(phone = handle.get<String>("number").orEmpty()))
    val state: StateFlow<NewContactUi> = _state.asStateFlow()
    private val _events = Channel<ContactEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private var accounts: Map<String, ContactAccount> = emptyMap()

    init { loadAccounts() }

    fun loadAccounts() = viewModelScope.launch {
        val list = withContext(Dispatchers.IO) { directory.accounts() }
        accounts = list.associateBy(::keyOf)
        val ui = list.map { AccountUi(keyOf(it), it.label) }
        _state.update { s ->
            // Default: the first Google account if there is one, else this phone.
            val default = s.accountKey?.takeIf { it in accounts } ?: list.firstOrNull { it.type == "com.google" }?.let(::keyOf) ?: ui.firstOrNull()?.key
            s.copy(accounts = ui, accountKey = default)
        }
    }

    fun change(v: NewContactUi) = _state.update { v.copy(accounts = it.accounts, accountKey = it.accountKey, saving = it.saving) }
    fun setAccount(key: String) = _state.update { it.copy(accountKey = key) }

    fun save() = viewModelScope.launch {
        val s = _state.value
        if (!s.canSave) return@launch
        if (!directory.canWrite()) { _events.send(ContactEvent.NeedWrite); return@launch }
        _state.update { it.copy(saving = true) }
        val account = accounts[s.accountKey] ?: ContactAccount(null, null)
        val id = withContext(Dispatchers.IO) { directory.create(s.first, s.last, s.phone, s.email, s.company, account) }
        _state.update { it.copy(saving = false) }
        if (id == null) _events.send(ContactEvent.Toast("Couldn't save the contact"))
        else { _events.send(ContactEvent.Toast("Contact saved to ${account.label}")); _events.send(ContactEvent.Saved(id)) }
    }

    fun onWritePermission(granted: Boolean) {
        if (granted) save()
        else viewModelScope.launch {
            _events.send(ContactEvent.Toast("Callion needs permission to save contacts"))
            if (accounts.isEmpty()) loadAccounts()
        }
    }

    private companion object {
        fun keyOf(a: ContactAccount) = if (a.type == null) "device" else "${a.type}|${a.name.orEmpty()}"
    }
}
