package com.altercall.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.R
import com.altercall.ai.guard.Guardian
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.ai.guard.GuardianPicker
import com.altercall.ai.guard.PhoneRow
import com.altercall.ai.guard.PickableContact
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.FamilyMember
import com.altercall.data.repository.FamilyRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.PhoneKey
import com.altercall.presentation.ui.model.ContactsAccess
import com.altercall.presentation.ui.model.GuardianPickerUi
import com.altercall.presentation.ui.model.PickKind
import com.altercall.presentation.ui.model.PickedGuardianUi
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Shield › Family safety › Choose guardians (1.4.0) and Choose family (1.5.0), told apart by the route's [KIND]. Reads the address book off the main thread only once contacts
 * access is granted, keeps it in memory while the screen is open, and saves everyone ticked in one transaction.
 */
@HiltViewModel
class GuardianPickerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
    private val cc: CountryCodeProvider,
    private val family: FamilyRepository,
    saved: SavedStateHandle,
) : ViewModel() {

    private val kind = PickKind.entries.firstOrNull { it.name == saved.get<String>(KIND) } ?: PickKind.GUARDIAN
    private val forFamily get() = kind == PickKind.FAMILY
    private val max get() = if (forFamily) FamilyRepository.MAX else GuardianAlerts.MAX_GUARDIANS

    sealed interface Event {
        data class Message(val text: String) : Event
        /** Saved: show [text] and close the picker. */
        data class Done(val text: String) : Event
    }

    private val _events = Channel<Event>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val access = MutableStateFlow(ContactsAccess.UNKNOWN)
    private val rows = MutableStateFlow<List<PhoneRow>?>(null)
    private val query = MutableStateFlow("")
    private val selected = MutableStateFlow<List<PickedGuardianUi>>(emptyList())
    private val saving = MutableStateFlow(false)
    private val countryCode by lazy { cc.callingCode() }

    /** Every contact with its numbers (null while loading); "Already added" follows the saved list live. */
    private data class Built(val all: List<PickableContact>?, val existing: Int)
    // Guardians already count as family, so they show as added there too but don't use up its room.
    private val existing: Flow<Pair<List<String>, Int>> =
        if (forFamily) combine(family.observeAll(), family.observeMembers()) { all, picked -> all.map { it.number } to picked.size }
        else repo.observeGuardians().map { g -> g.map(Guardian::number) to g.size }
    private val built: StateFlow<Built> = combine(rows, existing) { r, (numbers, count) ->
        Built(r?.let { GuardianPicker.build(it, numbers, countryCode, usable = ::usable) }, count)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, Built(null, 0))

    val state: StateFlow<GuardianPickerUi> = combine(access, built, query, selected, saving) { a, b, q, sel, busy ->
        val list = b.all.orEmpty()
        GuardianPickerUi(
            kind = kind,
            max = max,
            access = a,
            loading = a == ContactsAccess.GRANTED && b.all == null,
            query = q,
            contacts = GuardianPicker.filter(list, q),
            totalContacts = list.size,
            selected = sel,
            remaining = GuardianPicker.remaining(b.existing, max),
            saving = busy,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GuardianPickerUi(kind = kind, max = max))

    /** Called by the screen whenever it learns the permission state (entry, after the dialog, on return from settings). */
    fun onAccess(a: ContactsAccess) {
        access.value = a
        if (a == ContactsAccess.GRANTED && rows.value == null) load()
    }

    private fun load() = viewModelScope.launch {
        rows.value = withContext(Dispatchers.IO) { contacts.phoneRows() }
    }

    fun setQuery(q: String) { query.value = q.take(40) }

    fun toggle(key: String) {
        if (selected.value.any { it.key == key }) {
            selected.update { list -> list.filterNot { it.key == key } }
            return
        }
        val b = built.value
        if (selected.value.size >= GuardianPicker.remaining(b.existing, max)) {
            viewModelScope.launch { _events.send(Event.Message(tooMany())) }
            return
        }
        // The full list, not the search results: a number ticked under one search can be removed under another.
        val found = b.all.orEmpty().firstNotNullOfOrNull { c -> c.numbers.firstOrNull { it.key == key }?.let { c to it } } ?: return
        val (contact, number) = found
        if (!number.selectable) return
        selected.update { it + PickedGuardianUi(key, contact.name, number.number) }
    }

    private fun usable(number: String) = if (forFamily) GuardianPicker.canCall(number) else GuardianAlerts.validNumber(number)

    /** How many were added, -1 past the limit. All of them or none: the limit is checked in the same transaction. */
    private suspend fun save(people: List<Guardian>): Int =
        if (forFamily) family.add(people.map { FamilyMember(it.number, it.name) }) else repo.addGuardians(people)

    /** Saves every ticked number at once. */
    fun add() = viewModelScope.launch {
        val picked = selected.value
        if (picked.isEmpty() || saving.value) return@launch
        saving.value = true
        val guardians = picked.map { Guardian(it.number, it.name) }
        val n = runCatching { save(guardians) }.getOrElse { Int.MIN_VALUE }
        saving.value = false
        when {
            n == Int.MIN_VALUE -> _events.send(Event.Message(context.getString(saveFailed)))
            n < 0 -> _events.send(Event.Message(tooMany()))
            else -> {
                selected.value = emptyList()
                _events.send(Event.Done(context.resources.getQuantityString(if (forFamily) R.plurals.family_added else R.plurals.guardians_added, n.coerceAtLeast(1), n.coerceAtLeast(1))))
            }
        }
    }

    /** "Add number manually": checked like a picked number, then saved the same way. */
    fun addManual(name: String, number: String) = viewModelScope.launch {
        val who = name.ifBlank { number }
        when {
            !usable(number) -> _events.send(Event.Message(context.getString(if (forFamily) R.string.family_manual_invalid else R.string.guardian_manual_invalid)))
            existing.first().first.any { PhoneKey.same(it, number, countryCode) } ->
                _events.send(Event.Message(context.getString(if (forFamily) R.string.family_err_duplicate else R.string.guardian_err_duplicate, who)))
            else -> when (runCatching { save(listOf(Guardian(number, name))) }.getOrElse { Int.MIN_VALUE }) {
                Int.MIN_VALUE -> _events.send(Event.Message(context.getString(saveFailed)))
                -1 -> _events.send(Event.Message(tooMany()))
                else -> _events.send(Event.Done(context.getString(if (forFamily) R.string.family_added_named else R.string.guardian_added_named, who)))
            }
        }
    }

    private val saveFailed get() = if (forFamily) R.string.family_err_save else R.string.guardian_err_save

    private fun tooMany() = context.resources.getQuantityString(if (forFamily) R.plurals.family_err_too_many else R.plurals.guardian_err_too_many, max, max)

    companion object { const val KIND = "kind" }
}
