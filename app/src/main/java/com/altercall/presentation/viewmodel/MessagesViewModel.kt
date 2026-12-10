package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.ai.sms.SenderKind
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsThreadRow
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.SmsRepository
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
import kotlinx.coroutines.flow.combine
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
) : ViewModel() {

    private data class Ui(val filter: MessagesFilterUi = MessagesFilterUi.ALL, val query: String = "", val searching: Boolean = false, val busy: String? = null)
    private data class Role(val held: Boolean, val available: Boolean)

    private val ui = MutableStateFlow(Ui())
    private val role = MutableStateFlow(readRole())
    /** Display names resolved on the fly from Contacts and kept only in memory. */
    private val names = ConcurrentHashMap<String, String>()
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val rows = repo.observeThreads().map { list -> withContext(Dispatchers.IO) { list.map { it.toUi() } } }

    val state: StateFlow<MessagesUiState> = combine(rows, ui, role) { all, u, r ->
        val q = u.query.trim().lowercase()
        val searched = if (q.isEmpty()) all else all.filter { it.title.lowercase().contains(q) || it.snippet.lowercase().contains(q) || it.key.contains(q) }
        MessagesUiState(
            filter = u.filter, query = u.query, searching = u.searching,
            threads = searched.filter { t ->
                when (u.filter) {
                    MessagesFilterUi.ALL -> true
                    MessagesFilterUi.NON_SPAM -> t.label != SmsLabel.SPAM
                    MessagesFilterUi.SPAM -> t.label == SmsLabel.SPAM
                    MessagesFilterUi.SCHEDULED -> t.scheduled > 0
                }
            },
            roleHeld = r.held, roleAvailable = r.available,
            totalUnread = all.filter { it.label != SmsLabel.SPAM }.sumOf { it.unread },
            spamCount = all.count { it.label == SmsLabel.SPAM },
            scheduledCount = all.sumOf { it.scheduled },
            busy = u.busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagesUiState(roleHeld = role.value.held))

    fun refreshRole() { role.value = readRole() }
    fun setFilter(f: MessagesFilterUi) = ui.update { it.copy(filter = f) }
    fun setQuery(q: String) = ui.update { it.copy(query = q) }
    fun toggleSearch() = ui.update { it.copy(searching = !it.searching, query = "") }

    fun markAllRead() = viewModelScope.launch {
        val n = repo.markAllRead(); notifications.cancelAllThreads(); _events.send(if (n > 0) "Marked $n messages as read" else "Nothing unread")
    }

    fun deleteSpam() = viewModelScope.launch { val n = repo.deleteSpamThreads(); _events.send("Deleted $n spam messages") }

    fun importExisting() = viewModelScope.launch {
        if (!roles.isHeld(AppRole.SMS)) { _events.send("Set CallionAI as your SMS app first"); return@launch }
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
        _events.send(r.fold({ "Copied $it messages (those copies aren't encrypted by CallionAI)" }, { "Export failed: ${it.message}" }))
    }

    private fun readRole() = Role(roles.isHeld(AppRole.SMS), roles.isAvailable(AppRole.SMS))

    private fun SmsThreadRow.toUi(): ThreadItemUi {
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
        )
    }

    private inline fun MutableStateFlow<Ui>.update(f: (Ui) -> Ui) { value = f(value) }

    companion object {
        private val TIME = SimpleDateFormat("h:mm a", Locale.getDefault())
        private val DAY = SimpleDateFormat("EEE", Locale.getDefault())
        private val DATE = SimpleDateFormat("MMM d", Locale.getDefault())

        fun timeLabel(at: Long): String {
            val now = Calendar.getInstance()
            val then = Calendar.getInstance().apply { timeInMillis = at }
            val days = ((startOfDay(now) - startOfDay(then)) / 86_400_000L).toInt()
            return when {
                days < 0 -> DATE.format(Date(at)) + " " + TIME.format(Date(at)) // future (scheduled)
                days == 0 -> TIME.format(Date(at))
                days == 1 -> "Yesterday"
                days < 7 -> DAY.format(Date(at))
                else -> DATE.format(Date(at))
            }
        }

        private fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
