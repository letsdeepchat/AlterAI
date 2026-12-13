package com.altercall.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.ai.inbox.SmartReplies
import com.altercall.ai.sms.SmsSignals
import com.altercall.ai.guard.OtpGuard
import com.altercall.ai.guard.ReportMedium
import com.altercall.ai.guard.ReportTarget
import com.altercall.ai.guard.RiskExplainer
import com.altercall.ai.guard.RiskExplanation
import com.altercall.ai.guard.RiskLevel
import com.altercall.ai.guard.TacticDetector
import com.altercall.ai.guard.TacticHit
import com.altercall.ai.guard.TextSource
import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.repository.ContactsDirectory
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.model.ContactGroupUi
import com.altercall.presentation.ui.model.ContactPickerUi
import com.altercall.presentation.ui.model.PickerTab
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
    private val directory: ContactsDirectory,
) : ViewModel() {

    private val classifier = SmsSpamClassifier()

    private val key = MutableStateFlow<String?>(handle.get<String>("key")?.takeIf { it.isNotBlank() })
    private val draft = MutableStateFlow(handle.get<String>("body").orEmpty())
    private val recipient = MutableStateFlow(handle.get<String>("to").orEmpty())
    /** New message: recipients added as chips from suggestions, the + picker or a group. */
    private val recipients = MutableStateFlow<List<ContactUi>>(emptyList())
    private val roleHeld = MutableStateFlow(roles.isHeld(AppRole.SMS))
    private val _events = Channel<Event>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    sealed interface Event {
        data class Toast(val text: String) : Event
        data object Closed : Event
        /** A schedule option that needs the platform date/time picker. */
        data object PickCustomTime : Event
        /** Hand a one-tap report to the screen, which opens the composer, Sanchar Saathi or the dialer. */
        data class Report(val target: ReportTarget, val from: String, val atMs: Long, val body: String?, val tactics: List<TacticHit>) : Event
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
            .filter { c -> recipients.value.none { sameNumber(it.number, c.number) } }
    }
    private val header = key.flatMapLatest { k ->
        if (k == null) flowOf<Triple<String, String?, SenderKind>>(Triple("", null, SenderKind.UNKNOWN))
        else flow {
            val address = repo.latestInbound(k)?.address ?: repo.recent(k, 1).firstOrNull()?.address ?: k
            val name = withContext(Dispatchers.IO) { contacts.match(address)?.displayName }
            emit(Triple(address, name, SmsSpamClassifier.senderKind(address, name != null)))
        }
    }

    /** Guarded messages the user chose to show (1.0.9 OTP-on-call guard). */
    private val revealed = MutableStateFlow<Set<Long>>(emptySet())
    private val reportsMade = repo.observeReportCount()

    val state: StateFlow<ThreadUiState> = combine(
        combine(key, recipients, revealed) { k, rs, rv -> Triple(k, rs, rv) }, messages,
        combine(draft, recipient, suggestions) { d, r, s -> Triple(d, r, s) }, combine(roleHeld, reportsMade) { h, n -> h to n }, header,
    ) { (k, rs, rv), list, (d, r, s), (held, reports), (address, name, kind) ->
        val inbound = list.lastOrNull { it.box == SmsBox.INBOX || it.box == SmsBox.MMS_PLACEHOLDER }
        val known = VerifiedDirectory.senderFor(address)?.name
        val ui = list.toUi(rv)
        val personal = kind == SenderKind.PHONE_NUMBER || kind == SenderKind.CONTACT
        val last = list.lastOrNull()
        val replies = if (d.isEmpty() && held && personal && last != null && last.box == SmsBox.INBOX &&
            last.label == SmsLabel.CLEAN && ui.lastOrNull()?.guarded != true
        ) SmartReplies.suggest(last.body) else emptyList()
        ThreadUiState(
            key = k,
            title = name ?: address,
            subtitle = listOfNotNull(address.takeIf { name != null }, known?.let { "Known sender · $it" }, labelText(inbound?.label))
                .joinToString(" · ").ifBlank { null },
            messages = ui,
            label = inbound?.label, labelReason = inbound?.spamReason,
            roleHeld = held,
            isBusiness = kind == SenderKind.ALPHANUMERIC || kind == SenderKind.SHORT_CODE,
            canCall = kind == SenderKind.PHONE_NUMBER || kind == SenderKind.CONTACT,
            isNew = k == null, recipient = r, suggestions = s, draft = d, recipients = rs,
            risk = inbound?.let { riskFor(it, address, name != null, known) },
            knownSender = known, reportsMade = reports, quickReplies = replies,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThreadUiState(isNew = key.value == null, draft = draft.value, recipient = recipient.value))

    /**
     * Explainable Risk Index for the latest incoming text. The classifier is re-run for its full list of reasons (it is
     * deterministic and takes microseconds); a label the user set wins. Shown only when there's something to explain.
     */
    private fun riskFor(m: SmsMessageEntity, address: String, isContact: Boolean, known: String?): RiskExplanation? {
        if (m.box == SmsBox.MMS_PLACEHOLDER) return null
        var v = classifier.classify(SmsSignals(address, m.body, isContact))
        if (SmsRepository.isDecision(m.spamReason)) v = v.copy(label = m.label, score = m.spamScore, reasons = listOfNotNull(m.spamReason) + v.reasons)
        else v = v.copy(label = m.label)
        val r = RiskExplainer.forSms(v, m.body, trusted = isContact, reassurances = listOfNotNull(known?.let { "Registered sender ID of $it" }))
        val worth = m.label == SmsLabel.SPAM || m.label == SmsLabel.SUSPICIOUS || r.level >= RiskLevel.MEDIUM || (r.tactics.isNotEmpty() && !isContact)
        return r.takeIf { worth }
    }

    fun reveal(id: Long) = viewModelScope.launch {
        revealed.value = revealed.value + id
        repo.unguard(id)
    }

    /** The number or sender ID that a report from this conversation is about. */
    suspend fun reportSubject(): Pair<String, SmsMessageEntity?>? {
        val k = key.value ?: return null
        val m = repo.latestInbound(k)
        return (m?.address ?: k) to m
    }

    /** Prepares the report (latest text from them, its tactics) and logs it locally so Callion can show it was reported. */
    fun report(target: ReportTarget) = viewModelScope.launch {
        val (subject, m) = reportSubject() ?: return@launch
        val body = m?.body
        val tactics = body?.let { TacticDetector.detect(it, TextSource.SMS) }.orEmpty()
        _events.send(Event.Report(target, subject, m?.timestamp ?: System.currentTimeMillis(), body, tactics))
        repo.logReport(target.name, ReportMedium.SMS.name, subject)
    }

    fun onOpen() = viewModelScope.launch {
        roleHeld.value = roles.isHeld(AppRole.SMS)
        key.value?.let { repo.markThreadRead(it); notifications.cancelThread(it) }
    }

    fun setDraft(v: String) { draft.value = v }
    fun setRecipient(v: String) { recipient.value = v }

    /** A suggestion tapped under the To: field becomes a recipient chip. */
    fun pickRecipient(c: ContactUi) {
        chosen = c.number
        addRecipients(listOf(c))
        recipient.value = ""
        closePicker()
    }

    fun removeRecipient(c: ContactUi) { recipients.value = recipients.value.filterNot { sameNumber(it.number, c.number) } }

    /** Keyboard "Done" in the To: field: a typed number becomes a chip. */
    fun addRecipientText() {
        val t = recipient.value.trim()
        if (t.count(Char::isDigit) < 3) return
        addRecipients(listOf(ContactUi(0, t, t)))
        recipient.value = ""
    }

    private fun addRecipients(list: List<ContactUi>) {
        val cur = recipients.value.toMutableList()
        list.forEach { c -> if (cur.none { sameNumber(it.number, c.number) }) cur += c }
        recipients.value = cur.take(MAX_RECIPIENTS)
    }

    // ── + picker (Contacts / Groups tabs) ────────────────────────────────────────────────────
    // Contacts are read on demand into this ViewModel's memory only, never stored.
    private enum class PickerMode { RECIPIENTS, SHARE }
    private val pickerOpen = MutableStateFlow<PickerMode?>(null)
    private val pickerQuery = MutableStateFlow("")
    private val pickerTab = MutableStateFlow(PickerTab.CONTACTS)
    private val pickerSelected = MutableStateFlow<Set<String>>(emptySet())
    private val allContacts = MutableStateFlow<List<ContactUi>?>(null)
    private val deviceGroups = MutableStateFlow<List<ContactGroupUi>>(emptyList())
    private val appGroups = repo.observeGroups().map { list ->
        list.map { g -> ContactGroupUi("app:${g.id}", g.name, SmsRepository.decodeMembers(g.members).map { (n, name) -> ContactUi(0, name, n) }) }
    }

    /** Null while the sheet is closed. */
    val picker: StateFlow<ContactPickerUi?> = combine(
        combine(pickerOpen, pickerQuery, pickerTab) { o, q, t -> Triple(o, q, t) }, allContacts, pickerSelected, appGroups, deviceGroups,
    ) { (open, q, tab), all, sel, app, device ->
        when {
            open == null -> null
            !contacts.hasPermission() -> ContactPickerUi(query = q, loading = false, needsPermission = true)
            else -> ContactPickerUi(
                query = q, contacts = filterContacts(all.orEmpty(), q), total = all?.size ?: 0, loading = all == null,
                tab = if (open == PickerMode.SHARE) PickerTab.CONTACTS else tab, selected = sel, groups = app + device,
                multi = open == PickerMode.RECIPIENTS, title = if (open == PickerMode.SHARE) "Share a contact" else "Add recipients",
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun openPicker() = open(PickerMode.RECIPIENTS)
    fun openSharePicker() = open(PickerMode.SHARE)

    private fun open(mode: PickerMode) {
        pickerQuery.value = ""
        pickerTab.value = PickerTab.CONTACTS
        pickerSelected.value = if (mode == PickerMode.RECIPIENTS) recipients.value.map { it.number }.toSet() else emptySet()
        pickerOpen.value = mode
        loadContacts()
    }

    fun closePicker() { pickerOpen.value = null }
    fun setPickerQuery(q: String) { pickerQuery.value = q }
    fun setPickerTab(t: PickerTab) { pickerTab.value = t }

    fun togglePicked(c: ContactUi) {
        if (pickerOpen.value == PickerMode.SHARE) {
            // Share a contact: insert "Name: number" into the message being written.
            val card = "${c.name}: ${c.number}"
            draft.value = if (draft.value.isBlank()) card else draft.value.trimEnd() + "\n" + card
            closePicker(); return
        }
        val sel = pickerSelected.value
        pickerSelected.value = if (c.number in sel) sel - c.number else sel + c.number
    }

    /** Ticks every member of a group, or unticks them all if they already are. */
    fun toggleGroup(g: ContactGroupUi) {
        val numbers = g.members.map { it.number }.toSet()
        val sel = pickerSelected.value
        pickerSelected.value = if (sel.containsAll(numbers)) sel - numbers else sel + numbers
    }

    /** "Add N": the ticked people become recipient chips (and unticked ones are removed). */
    fun pickerDone() {
        val sel = pickerSelected.value
        val known = (allContacts.value.orEmpty() + deviceGroups.value.flatMap { it.members } + recipients.value)
        val keep = recipients.value.filter { it.number in sel }
        val added = sel.filter { n -> keep.none { it.number == n } }.map { n -> known.firstOrNull { it.number == n } ?: ContactUi(0, n, n) }
        recipients.value = emptyList()
        addRecipients(keep + added)
        closePicker()
    }

    fun createGroup(name: String) = viewModelScope.launch {
        val sel = pickerSelected.value
        if (name.isBlank() || sel.size < 2) return@launch
        val known = allContacts.value.orEmpty() + recipients.value
        repo.addGroup(name, sel.map { n -> n to (known.firstOrNull { it.number == n }?.name ?: n) })
        pickerTab.value = PickerTab.GROUPS
        _events.send(Event.Toast("Group \"${name.trim()}\" saved"))
    }

    fun deleteGroup(g: ContactGroupUi) = viewModelScope.launch {
        g.id.removePrefix("app:").toLongOrNull()?.takeIf { g.id.startsWith("app:") }?.let { repo.deleteGroup(it) }
    }

    /** After the READ_CONTACTS prompt: load (or show the permission state again). */
    fun onContactsPermission(granted: Boolean) {
        allContacts.value = null
        if (granted) loadContacts()
    }

    private fun loadContacts() {
        if (!contacts.hasPermission()) return
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) { directory.all() }
            val flat = all.flatMap { c -> c.phones.map { p -> ContactUi(c.id, c.name.ifBlank { p }, p, c.photoThumbUri) } }
            allContacts.value = flat
            deviceGroups.value = withContext(Dispatchers.IO) { directory.deviceGroups() }.map { g ->
                ContactGroupUi("device:${g.id}", g.title, flat.filter { it.id in g.contactIds }.distinctBy { it.id }, deviceLabel = true)
            }.filter { it.members.isNotEmpty() }
        }
    }

    /** One recipient: the conversation opens. Several (bulk): a separate SMS to each, then back to the list. */
    fun send() = viewModelScope.launch {
        val text = draft.value.trim().ifEmpty { return@launch }
        val to = targets() ?: return@launch
        draft.value = ""
        to.forEach { sender.send(it, text) }
        if (key.value == null) {
            if (to.size == 1) key.value = repo.threadKey(to.first())
            else { _events.send(Event.Toast("Sent to ${to.size} people")); _events.send(Event.Closed) }
        }
    }

    fun schedule(option: ScheduleOption) = viewModelScope.launch {
        if (option == ScheduleOption.CUSTOM) { _events.send(Event.PickCustomTime); return@launch }
        scheduleAt(timeFor(option))
    }

    fun scheduleAt(at: Long) = viewModelScope.launch {
        val text = draft.value.trim().ifEmpty { return@launch }
        val to = targets() ?: return@launch
        if (at <= System.currentTimeMillis() + 30_000) { _events.send(Event.Toast("Pick a time in the future")); return@launch }
        draft.value = ""
        to.forEach { sender.schedule(it, text, at) }
        _events.send(Event.Toast("Scheduled for " + WHEN.format(Date(at)) + if (to.size > 1) " to ${to.size} people" else ""))
        if (key.value == null) {
            if (to.size == 1) key.value = repo.threadKey(to.first()) else _events.send(Event.Closed)
        }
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
        repo.trashThread(k) // Messages › Recently deleted keeps it 30 days
        _events.send(Event.Toast("Moved to Recently deleted"))
        _events.send(Event.Closed)
    }

    private suspend fun targets(): List<String>? {
        key.value?.let { k -> return listOf(repo.latestInbound(k)?.address ?: k) }
        val typed = recipient.value.trim().takeIf { it.isNotEmpty() }
        val all = (recipients.value.map { it.number } + listOfNotNull(typed)).distinctBy { it.filter(Char::isDigit).takeLast(10).ifEmpty { it } }
        if (all.isEmpty()) { _events.send(Event.Toast("Add a recipient")); return null }
        recipient.value = ""
        return all
    }

    private fun sameNumber(a: String, b: String): Boolean {
        val da = a.filter(Char::isDigit); val db = b.filter(Char::isDigit)
        return if (da.length >= 7 && db.length >= 7) da.takeLast(10) == db.takeLast(10) else a.trim().equals(b.trim(), ignoreCase = true)
    }

    private fun List<SmsMessageEntity>.toUi(revealed: Set<Long> = emptySet()): List<MessageUi> {
        var lastDay = ""
        return map { m ->
            val day = DAY.format(Date(m.timestamp))
            val showDay = day != lastDay && m.box != SmsBox.SCHEDULED
            if (showDay) lastDay = day
            val hide = m.guarded && m.id !in revealed
            MessageUi(
                id = m.id, body = if (hide) OtpGuard.mask(m.body) else m.body, guarded = hide,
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
        private const val MAX_RECIPIENTS = 100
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
