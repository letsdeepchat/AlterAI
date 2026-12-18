package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.inbox.AutoReplyPolicy
import com.altercall.ai.inbox.InboxCategory
import com.altercall.ai.inbox.NudgeKind
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.ai.sms.SenderKind
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsThreadRow
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.inbox.SmartInbox
import com.altercall.presentation.ui.model.NudgeUi
import com.altercall.presentation.ui.model.MessagesFilterUi
import com.altercall.presentation.ui.model.MessagesUiState
import com.altercall.presentation.ui.model.ThreadItemUi
import com.altercall.sms.SmsNotifications
import com.altercall.sms.SmsProviderBridge
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
    private val roles: RoleHelper,
    private val bridge: SmsProviderBridge,
    private val notifications: SmsNotifications,
    private val sender: com.altercall.sms.SmsSender,
    private val smart: SmartInbox,
    private val settings: SettingsRepository,
    vault: com.altercall.data.repository.VaultRepository,
) : ViewModel() {

    private data class Ui(
        val filter: MessagesFilterUi = MessagesFilterUi.ALL, val query: String = "", val searching: Boolean = false, val busy: String? = null,
        val selecting: Boolean = false, val selected: Set<String> = emptySet(),
    )
    private data class Role(val held: Boolean, val available: Boolean)

    private val ui = MutableStateFlow(Ui())
    private val role = MutableStateFlow(readRole())
    /** Display names resolved on the fly from Contacts and kept only in memory. */
    private val names = ConcurrentHashMap<String, String>()
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val favourites = repo.observeFavourites().map { list -> list.filter { it.favourite }.map { it.threadKey }.toSet() }
    /** Conversations with the secret vault's private contacts are shown only inside the vault (1.4.0). */
    private val privateNumbers = vault.privateNumbers()
    private val threadRows = combine(repo.observeThreads(), privateNumbers) { list, private -> list.filterNot { private.hides(it.threadKey) } }
    private val rows = combine(threadRows, favourites) { list, fav -> withContext(Dispatchers.IO) { list.map { it.toUi(it.threadKey in fav) } } }

    /** Ticks once a minute so "auto-reply is on" appears and disappears on time. */
    private val minute = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }

    /** 1.1.0 "Needs you": bills due soon and personal texts waiting for a reply (off with Reminders). */
    private val nudges = combine(
        threadRows,
        combine(repo.observeInboundSince(System.currentTimeMillis() - SmartInbox.DUE_LOOKBACK_MS), privateNumbers) { list, private ->
            list.filterNot { private.hides(it.threadKey) }
        },
        settings.settings, minute.map { it / 3_600_000L }.distinctUntilChanged(),
    ) { threads, inbound, st, _ ->
        if (!st.reminders) emptyList()
        else withContext(Dispatchers.Default) {
            smart.nudgesFrom(threads, inbound, System.currentTimeMillis(), limit = 8)
                .filter { it.key !in st.dismissedNudges }.take(3)
                .map { NudgeUi(it.key, it.kind == NudgeKind.BILL_DUE, it.title, it.detail, it.threadKey) }
        }
    }

    private val autoReplyNow = combine(repo.observeAutoReplies(), minute) { rules, now ->
        AutoReplyPolicy.activeRule(rules, now)?.let { r ->
            if (r.startMinute == r.endMinute) "\"${r.name}\" auto-reply is on all day" else "\"${r.name}\" auto-reply is on until ${AutoReplyPolicy.clock(r.endMinute)}"
        }
    }

    private val extras = combine(nudges, autoReplyNow) { n, a -> n to a }

    val state: StateFlow<MessagesUiState> = combine(rows, ui, role, extras) { all, u, r, (nudgeList, autoNow) ->
        val q = u.query.trim().lowercase()
        val searched = if (q.isEmpty()) all else all.filter { it.title.lowercase().contains(q) || it.snippet.lowercase().contains(q) || it.key.contains(q) }
        val folders = MessagesFilterUi.entries.filter { it.category != null }
        MessagesUiState(
            filter = u.filter, query = u.query, searching = u.searching,
            threads = searched.filter { t ->
                when (u.filter) {
                    MessagesFilterUi.ALL -> true
                    MessagesFilterUi.SCHEDULED -> t.scheduled > 0
                    MessagesFilterUi.FAVOURITES -> t.favourite
                    else -> t.category == u.filter.category
                }
            },
            roleHeld = r.held, roleAvailable = r.available,
            totalUnread = all.filter { it.label != SmsLabel.SPAM }.sumOf { it.unread },
            spamCount = all.count { it.category == InboxCategory.SPAM },
            scheduledCount = all.sumOf { it.scheduled },
            busy = u.busy,
            favouriteCount = all.count { it.favourite },
            selecting = u.selecting,
            selected = u.selected.filterTo(HashSet()) { k -> all.any { it.key == k } },
            nudges = nudgeList,
            folderCounts = folders.associateWith { f -> all.count { it.category == f.category } },
            folderUnread = folders.associateWith { f -> if (f == MessagesFilterUi.SPAM) 0 else all.filter { it.category == f.category }.sumOf { it.unread } },
            autoReplyNow = autoNow,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagesUiState(roleHeld = role.value.held))

    fun dismissNudge(key: String) = viewModelScope.launch { settings.dismissNudge(key) }

    fun refreshRole() { role.value = readRole() }
    fun setFilter(f: MessagesFilterUi) = ui.update { it.copy(filter = f) }
    fun setQuery(q: String) = ui.update { it.copy(query = q) }
    fun toggleSearch() = ui.update { it.copy(searching = !it.searching, query = "") }

    // ── Edit / Manage ──
    fun startSelection(first: String? = null) = ui.update { it.copy(selecting = true, searching = false, selected = setOfNotNull(first)) }
    fun exitSelection() = ui.update { it.copy(selecting = false, selected = emptySet()) }
    fun toggleSelected(key: String) = ui.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }
    fun selectAll() = ui.update { u ->
        val visible = state.value.threads.map { it.key }.toSet()
        u.copy(selected = if (u.selected.containsAll(visible)) emptySet() else visible)
    }

    private fun selectedKeys() = ui.value.selected.toList()

    /** Moves the ticked conversations to Recently deleted (restorable for 30 days). */
    fun deleteSelected() = viewModelScope.launch {
        val keys = selectedKeys().ifEmpty { return@launch }
        keys.forEach { k ->
            repo.scheduled().filter { it.threadKey == k }.forEach { sender.cancelScheduled(it.id) }
            repo.trashThread(k); notifications.cancelThread(k)
        }
        exitSelection()
        _events.send(if (keys.size == 1) "Conversation moved to Recently deleted" else "${keys.size} conversations moved to Recently deleted")
    }

    fun markSelectedRead() = viewModelScope.launch {
        selectedKeys().forEach { repo.markThreadRead(it); notifications.cancelThread(it) }
        exitSelection()
    }

    fun markSelectedUnread() = viewModelScope.launch {
        val n = selectedKeys().sumOf { repo.markThreadUnread(it) }
        exitSelection()
        if (n == 0) _events.send("Only conversations with received messages can be marked unread")
    }

    /** Adds the ticked conversations to Favourites, or removes them if they all already are. */
    fun favouriteSelected() = viewModelScope.launch {
        val keys = selectedKeys().ifEmpty { return@launch }
        val favs = state.value.threads.filter { it.favourite }.map { it.key }.toSet()
        val add = !favs.containsAll(keys)
        keys.forEach { repo.setFavourite(it, add) }
        exitSelection()
        _events.send(if (add) "Added to Favourites" else "Removed from Favourites")
    }

    fun markAllRead() = viewModelScope.launch {
        val n = repo.markAllRead(); notifications.cancelAllThreads(); _events.send(if (n > 0) "Marked $n messages as read" else "Nothing unread")
    }

    fun deleteSpam() = viewModelScope.launch { val n = repo.deleteSpamThreads(); _events.send("Deleted $n spam messages") }

    fun importExisting() = viewModelScope.launch {
        if (!roles.isHeld(AppRole.SMS)) { _events.send("Set Callion as your SMS app first"); return@launch }
        ui.update { it.copy(busy = "Importing from Android's SMS store…") }
        val r = runCatching { withContext(Dispatchers.IO) { bridge.importAll() } }
        ui.update { it.copy(busy = null) }
        _events.send(r.fold({ "Imported $it messages into the encrypted store" }, { "Import failed: ${it.message}" }))
    }

    fun exportToSystem() = viewModelScope.launch {
        if (!roles.isHeld(AppRole.SMS)) { _events.send("Only the default SMS app can write to Android's SMS store"); return@launch }
        ui.update { it.copy(busy = "Copying to Android's SMS store…") }
        val r = runCatching { withContext(Dispatchers.IO) { bridge.exportAll() } }
        ui.update { it.copy(busy = null) }
        _events.send(r.fold({ "Copied $it messages (those copies aren't encrypted by Callion)" }, { "Export failed: ${it.message}" }))
    }

    private fun readRole() = Role(roles.isHeld(AppRole.SMS), roles.isAvailable(AppRole.SMS))

    private fun SmsThreadRow.toUi(favourite: Boolean): ThreadItemUi {
        val kind = SmsSpamClassifier.senderKind(address, false)
        val name = names[threadKey] ?: contacts.match(address)?.displayName?.also { names[threadKey] = it }
        return ThreadItemUi(
            key = threadKey,
            title = name ?: address,
            subtitle = if (name != null) address else null,
            snippet = when (lastBox) {
                SmsBox.SCHEDULED -> "Scheduled: $snippet"
                SmsBox.FAILED -> "Not sent: $snippet"
                SmsBox.MMS_PLACEHOLDER -> "📎 Picture / group message (MMS)"
                else -> snippet
            }.replace('\n', ' '),
            timeLabel = timeLabel(lastAt),
            unread = unread,
            label = inboundLabel,
            scheduled = scheduled,
            isBusiness = name == null && (kind == SenderKind.ALPHANUMERIC || kind == SenderKind.SHORT_CODE),
            outgoingLast = lastBox == SmsBox.SENT || lastBox == SmsBox.OUTBOX || lastBox == SmsBox.FAILED,
            favourite = favourite,
            category = if (inboundLabel == SmsLabel.SPAM && SmsRepository.isDecision(inboundReason)) InboxCategory.SPAM else smart.category(this, name),
        )
    }

    private inline fun MutableStateFlow<Ui>.update(f: (Ui) -> Ui) { value = f(value) }

    companion object {
        /** Formatters follow the phone's current time zone and language (they change when you travel). */
        private val formats = ConcurrentHashMap<String, SimpleDateFormat>()
        private fun format(pattern: String, at: Long): String {
            val key = pattern + "|" + java.util.TimeZone.getDefault().id + "|" + Locale.getDefault()
            return formats.getOrPut(key) { SimpleDateFormat(pattern, Locale.getDefault()) }.let { f -> synchronized(f) { f.format(Date(at)) } }
        }

        fun timeLabel(at: Long): String {
            val now = Calendar.getInstance()
            val then = Calendar.getInstance().apply { timeInMillis = at }
            val days = ((startOfDay(now) - startOfDay(then)) / 86_400_000L).toInt()
            return when {
                days < 0 -> format("MMM d", at) + " " + format("h:mm a", at) // future (scheduled)
                days == 0 -> format("h:mm a", at)
                days == 1 -> "Yesterday"
                days < 7 -> format("EEE", at)
                else -> format("MMM d", at)
            }
        }

        private fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
