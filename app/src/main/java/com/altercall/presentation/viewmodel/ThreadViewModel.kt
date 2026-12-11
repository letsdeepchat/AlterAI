package com.altercall.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.model.ContactPickerUi
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.filterContacts
import com.altercall.presentation.ui.model.MessageStatusUi
import com.altercall.presentation.ui.model.MessageUi
import com.altercall.presentation.ui.model.ScheduleOption
import com.altercall.presentation.ui.model.ThreadUiState
import com.altercall.sms.SmsNotifications
import com.altercall.sms.SmsSender
import com.altercall.telecom.AppRole
import com.altercall.telecom.OutgoingCalls
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** One conversation (route "thread?key=…&to=…&body=…"; no key = new message). */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class ThreadViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val repo: SmsRepository,
    private val sender: SmsSender,
    private val contacts: ContactsLookup,
    private val cc: CountryCodeProvider,
    private val rules: RuleRepository,
    private val roles: RoleHelper,
    private val outgoing: OutgoingCalls,
    private val notifications: SmsNotifications,
) : ViewModel() {

    private val key = MutableStateFlow<String?>(handle.get<String>("key")?.takeIf { it.isNotBlank() })
    private val draft = MutableStateFlow(handle.get<String>("body").orEmpty())
    private val recipient = MutableStateFlow(handle.get<String>("to").orEmpty())
    private val roleHeld = MutableStateFlow(roles.isHeld(AppRole.SMS))
    private val _events = Channel<Event>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    sealed interface Event {
        data class Toast(val text: String) : Event
        data object Closed : Event
        /** A schedule option that needs the platform date/time picker. */
        data object PickCustomTime : Event
    }

    init {
        // A ?to= prefill (SENDTO from another app) that already has a conversation opens that conversation.
        val to = recipient.value
        if (key.value == null && to.isNotBlank()) viewModelScope.launch {
            val k = repo.threadKey(to)
            if (repo.recent(k, 1).isNotEmpty()) key.value = k
        }
    }

    private val messages = key.flatMapLatest { k -> if (k == null) flowOf(emptyList()) else repo.observeThread(k) }
    /** The number last chosen from a suggestion or the contacts picker: no need to suggest it again. */
    @Volatile private var chosen: String? = null
    private val suggestions = recipient.debounce(150).map { q ->
        if (key.value != null || q.length < 2 || q == chosen) emptyList()
        else withContext(Dispatchers.IO) { contacts.search(q, 8) }.map { ContactUi(it.id, it.name, it.number) }
    }
    private val header = key.flatMapLatest { k ->
        if (k == null) flowOf<Triple<String, String?, SenderKind>>(Triple("", null, SenderKind.UNKNOWN))
        else flow {
            val address = repo.latestInbound(k)?.address ?: repo.recent(k, 1).firstOrNull()?.address ?: k
            val name = withContext(Dispatchers.IO) { contacts.match(address)?.displayName }
            emit(Triple(address, name, SmsSpamClassifier.senderKind(address, name != null)))
        }
    }

    val state: StateFlow<ThreadUiState> = combine(
        key, messages, combine(draft, recipient, suggestions) { d, r, s -> Triple(d, r, s) }, roleHeld, header,
    ) { k, list, (d, r, s), held, (address, name, kind) ->
        val inbound = list.lastOrNull { it.box == SmsBox.INBOX || it.box == SmsBox.MMS_PLACEHOLDER }
        ThreadUiState(
            key = k,
            title = name ?: address,
            subtitle = listOfNotNull(address.takeIf { name != null }, labelText(inbound?.label)).joinToString(" · ").ifBlank { null },
            messages = list.toUi(),
            label = inbound?.label, labelReason = inbound?.spamReason,
            roleHeld = held,
            isBusiness = kind == SenderKind.ALPHANUMERIC || kind == SenderKind.SHORT_CODE,
            canCall = kind == SenderKind.PHONE_NUMBER || kind == SenderKind.CONTACT,
            isNew = k == null, recipient = r, suggestions = s, draft = d,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThreadUiState(isNew = key.value == null, draft = draft.value, recipient = recipient.value))

    fun onOpen() = viewModelScope.launch {
        roleHeld.value = roles.isHeld(AppRole.SMS)
        key.value?.let { repo.markThreadRead(it); notifications.cancelThread(it) }
    }

    fun setDraft(v: String) { draft.value = v }
    fun setRecipient(v: String) { recipient.value = v }
    fun pickRecipient(c: ContactUi) { chosen = c.number; recipient.value = c.number; closePicker() }

    // ── Contacts picker (To: field › contacts button) ────────────────────────────────────────
    // Contacts are read on demand into this ViewModel's memory only, never stored.
    private val pickerOpen = MutableStateFlow(false)
    private val pickerQuery = MutableStateFlow("")
    private val allContacts = MutableStateFlow<List<ContactUi>?>(null)

    /** Null while the sheet is closed. */
    val picker: StateFlow<ContactPickerUi?> = combine(pickerOpen, pickerQuery, allContacts) { open, q, all ->
        if (!open) null
        else if (!contacts.hasPermission()) ContactPickerUi(query = q, loading = false, needsPermission = true)
        else ContactPickerUi(query = q, contacts = filterContacts(all.orEmpty(), q), total = all?.size ?: 0, loading = all == null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun openPicker() {
        pickerQuery.value = ""
        pickerOpen.value = true
        loadContacts()
    }

    fun closePicker() { pickerOpen.value = false }
    fun setPickerQuery(q: String) { pickerQuery.value = q }

    /** After the READ_CONTACTS prompt: load (or show the permission state again). */
    fun onContactsPermission(granted: Boolean) {
        allContacts.value = null
        if (granted) loadContacts()
    }

    private fun loadContacts() {
        if (!contacts.hasPermission()) return
        viewModelScope.launch {
            allContacts.value = withContext(Dispatchers.IO) { contacts.search("", PICKER_LIMIT) }
                .filter { it.number.isNotBlank() }
                .map { ContactUi(it.id, it.name.ifBlank { it.number }, it.number) }
        }
    }

    fun send() = viewModelScope.launch {
        val text = draft.value.trim().ifEmpty { return@launch }
        val to = targetAddress() ?: return@launch
        draft.value = ""
        sender.send(to, text)
        if (key.value == null) key.value = repo.threadKey(to)
    }

    fun schedule(option: ScheduleOption) = viewModelScope.launch {
        if (option == ScheduleOption.CUSTOM) { _events.send(Event.PickCustomTime); return@launch }
        scheduleAt(timeFor(option))
    }

    fun scheduleAt(at: Long) = viewModelScope.launch {
        val text = draft.value.trim().ifEmpty { return@launch }
        val to = targetAddress() ?: return@launch
        if (at <= System.currentTimeMillis() + 30_000) { _events.send(Event.Toast("Pick a time in the future")); return@launch }
        draft.value = ""
        sender.schedule(to, text, at)
        if (key.value == null) key.value = repo.threadKey(to)
        _events.send(Event.Toast("Scheduled for " + WHEN.format(Date(at))))
    }

    fun retry(id: Long) = viewModelScope.launch { sender.sendNow(id) }
    fun sendNow(id: Long) = viewModelScope.launch { sender.sendNow(id) }
    fun cancelScheduled(id: Long) = viewModelScope.launch { sender.cancelScheduled(id); _events.send(Event.Toast("Scheduled message cancelled")) }

    fun call() { val k = key.value ?: return; viewModelScope.launch { outgoing.place(repo.latestInbound(k)?.address ?: k) } }

    fun markSpam() = viewModelScope.launch {
        val k = key.value ?: return@launch
        repo.relabelThread(k, SmsLabel.SPAM, SmsRepository.USER_SPAM)
        cc.normalize(k)?.let { rules.remove(RuleType.ALLOW, it); rules.add(RuleType.BLOCK, it, "Blocked from Messages") }
        _events.send(Event.Toast("Marked as spam. Future texts and calls from this sender are blocked."))
    }

    fun notSpam() = viewModelScope.launch {
        val k = key.value ?: return@launch
        repo.relabelThread(k, SmsLabel.CLEAN, SmsRepository.USER_NOT_SPAM)
        cc.normalize(k)?.let { rules.remove(RuleType.BLOCK, it); rules.add(RuleType.ALLOW, it, "Allowed from Messages") }
        _events.send(Event.Toast("Moved out of Spam"))
    }

    fun delete() = viewModelScope.launch {
        val k = key.value ?: return@launch
        repo.scheduled().filter { it.threadKey == k }.forEach { sender.cancelScheduled(it.id) }
        repo.deleteThread(k)
        _events.send(Event.Closed)
    }

    private suspend fun targetAddress(): String? {
        key.value?.let { k -> return repo.latestInbound(k)?.address ?: k }
        val r = recipient.value.trim()
        if (r.isEmpty()) { _events.send(Event.Toast("Add a recipient")); return null }
        return r
    }

    private fun List<SmsMessageEntity>.toUi(): List<MessageUi> {
        var lastDay = ""
        return map { m ->
            val day = DAY.format(Date(m.timestamp))
            val showDay = day != lastDay && m.box != SmsBox.SCHEDULED
            if (showDay) lastDay = day
            MessageUi(
                id = m.id, body = m.body,
                timeLabel = if (m.box == SmsBox.SCHEDULED) WHEN.format(Date(m.timestamp)) else TIME.format(Date(m.timestamp)),
                outgoing = m.box != SmsBox.INBOX && m.box != SmsBox.MMS_PLACEHOLDER,
                status = when (m.box) {
                    SmsBox.INBOX -> MessageStatusUi.RECEIVED
                    SmsBox.MMS_PLACEHOLDER -> MessageStatusUi.MMS
                    SmsBox.OUTBOX -> MessageStatusUi.SENDING
                    SmsBox.SENT -> if (m.deliveredAt != null) MessageStatusUi.DELIVERED else MessageStatusUi.SENT
                    SmsBox.FAILED -> MessageStatusUi.FAILED
                    SmsBox.SCHEDULED -> MessageStatusUi.SCHEDULED
                },
                dayLabel = if (showDay) day else null,
            )
        }
    }

    private fun labelText(l: SmsLabel?) = when (l) {
        SmsLabel.SPAM -> "Spam"
        SmsLabel.SUSPICIOUS -> "Suspicious"
        SmsLabel.TRANSACTIONAL -> "Bank / OTP"
        else -> null
    }

    companion object {
        private const val PICKER_LIMIT = 5_000
        private val TIME = SimpleDateFormat("h:mm a", Locale.getDefault())
        private val DAY = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        private val WHEN = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())

        fun timeFor(o: ScheduleOption, now: Calendar = Calendar.getInstance()): Long {
            val c = now.clone() as Calendar
            when (o) {
                ScheduleOption.IN_1_HOUR -> c.add(Calendar.HOUR_OF_DAY, 1)
                ScheduleOption.TONIGHT -> {
                    c.set(Calendar.HOUR_OF_DAY, 20); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0)
                    if (c.timeInMillis <= now.timeInMillis) c.add(Calendar.DAY_OF_YEAR, 1)
                }
                ScheduleOption.TOMORROW_MORNING -> {
                    c.add(Calendar.DAY_OF_YEAR, 1); c.set(Calendar.HOUR_OF_DAY, 9); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0)
                }
                ScheduleOption.CUSTOM -> Unit
            }
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
    }
}
