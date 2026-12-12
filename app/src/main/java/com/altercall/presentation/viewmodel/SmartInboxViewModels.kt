package com.altercall.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.inbox.AutoReplyPolicy
import com.altercall.ai.inbox.AutoReplyPresets
import com.altercall.ai.inbox.MoneyDirection
import com.altercall.ai.inbox.MoneyParser
import com.altercall.ai.inbox.NudgeEngine
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.data.work.ReminderWorker
import com.altercall.inbox.MoneyItem
import com.altercall.inbox.SmartInbox
import com.altercall.presentation.ui.model.AutoRepliesUiState
import com.altercall.presentation.ui.model.AutoReplyDraft
import com.altercall.presentation.ui.model.AutoReplyUi
import com.altercall.presentation.ui.model.MoneyTxnUi
import com.altercall.presentation.ui.model.MoneyUiState
import com.altercall.presentation.ui.model.PayeeUi
import com.altercall.presentation.ui.screens.toDraft
import com.altercall.presentation.ui.screens.toRule
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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
import javax.inject.Inject

/** Messages › Money: the last three months of bank, card, UPI and wallet texts, read on the phone. */
@HiltViewModel
class MoneyViewModel @Inject constructor(
    repo: SmsRepository,
    private val smart: SmartInbox,
) : ViewModel() {

    private val month = MutableStateFlow(0)
    // Per instance (not static) so a language change applies; each is used from one flow only.
    private val MONTH = SimpleDateFormat("MMM yyyy", Locale.getDefault())
    private val DAY = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault())
    private val since = Calendar.getInstance().apply {
        add(Calendar.MONTH, -(MONTHS - 1)); set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private data class Parsed(val scanned: Int, val byMonth: List<Pair<String, List<MoneyItem>>>)

    private val parsed = repo.observeInboundSince(since).map { inbound ->
        withContext(Dispatchers.Default) {
            val items = smart.moneyFrom(inbound)
            val groups = items.groupBy { monthKey(it.at) }.toSortedMap(compareByDescending { it })
            Parsed(inbound.size, groups.map { (k, v) -> MONTH.format(Date(monthStart(k))) to v })
        }
    }

    val state: StateFlow<MoneyUiState> = combine(parsed, month) { p, m ->
        if (p.byMonth.isEmpty()) return@combine MoneyUiState(loading = false, scanned = p.scanned)
        val i = m.coerceIn(0, p.byMonth.lastIndex)
        val items = p.byMonth[i].second
        val debits = items.filter { it.txn.direction == MoneyDirection.DEBIT }
        val credits = items.filter { it.txn.direction == MoneyDirection.CREDIT }
        val payees = debits.groupBy { payee(it) }.map { (name, list) -> Triple(name, list.sumOf { it.txn.amount }, list.size) }
            .sortedByDescending { it.second }.take(5)
        val top = payees.firstOrNull()?.second ?: 1.0
        MoneyUiState(
            loading = false,
            months = p.byMonth.map { it.first }, month = i,
            spent = NudgeEngine.rupees(debits.sumOf { it.txn.amount }), received = NudgeEngine.rupees(credits.sumOf { it.txn.amount }),
            spentCount = debits.size, receivedCount = credits.size,
            payees = payees.map { (name, total, n) -> PayeeUi(name, NudgeEngine.rupees(total), (total / top).toFloat(), n) },
            txns = items.map { it.toUi() },
            scanned = p.scanned,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MoneyUiState())

    fun setMonth(i: Int) { month.value = i }

    private fun MoneyItem.toUi(): MoneyTxnUi {
        val inst = txn.institution ?: SmartInbox.senderName(sender, "")
        val title = txn.counterparty?.let(MoneyParser::displayName) ?: inst
        // When a UPI ID was turned into a name, keep the ID itself in the details line.
        val upiId = txn.counterparty?.takeIf { '@' in it && it != title }
        val sub = listOfNotNull(inst.takeIf { it != title }, upiId, txn.mode.label, txn.account?.let { "••$it" }, txn.balance?.let { "Bal " + NudgeEngine.rupees(it) })
        return MoneyTxnUi(
            id = messageId, threadKey = threadKey, title = title, subtitle = sub.joinToString(" · "),
            amount = (if (txn.direction == MoneyDirection.CREDIT) "+" else "−") + NudgeEngine.rupees(txn.amount),
            credit = txn.direction == MoneyDirection.CREDIT, dateLabel = DAY.format(Date(at)),
        )
    }

    companion object {
        const val MONTHS = 3

        private fun monthKey(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }
        private fun monthStart(key: Int) = Calendar.getInstance().apply { clear(); set(key / 12, key % 12, 1) }.timeInMillis

        /** Who the money went to; card spends without a merchant fall back to the bank. */
        fun payee(m: MoneyItem): String = m.txn.counterparty?.let(MoneyParser::displayName) ?: m.txn.institution ?: SmartInbox.senderName(m.sender, "")
    }
}

/** Messages › Auto-replies & reminders. */
@HiltViewModel
class AutoRepliesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SmsRepository,
    private val settings: SettingsRepository,
    private val roles: RoleHelper,
) : ViewModel() {

    private val minute = flow { while (true) { emit(System.currentTimeMillis()); delay(60_000) } }
    private val _draft = MutableStateFlow<AutoReplyDraft?>(null)
    val draft: StateFlow<AutoReplyDraft?> = _draft
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val state: StateFlow<AutoRepliesUiState> = combine(
        repo.observeAutoReplies(), settings.settings, repo.observeAutoRepliesSince(startOfToday()), minute,
    ) { rules, st, today, now ->
        AutoRepliesUiState(
            rules = rules.map { r ->
                AutoReplyUi(
                    id = r.id, name = r.name, message = r.message, schedule = AutoReplyPolicy.describe(r),
                    triggers = listOfNotNull("Missed calls".takeIf { r.missedCalls }, "texts".takeIf { r.texts }).joinToString(" and ")
                        .replaceFirstChar { it.uppercase() } + if (r.contactsOnly) " · contacts only" else " · anyone except spam",
                    enabled = r.enabled, activeNow = AutoReplyPolicy.isActive(r, now),
                )
            },
            presets = AutoReplyPresets.ALL.map { it.name }.filter { p -> rules.none { it.name.equals(p, ignoreCase = true) } },
            reminders = st.reminders, repliesToday = today, canSend = roles.isHeld(AppRole.SMS),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoRepliesUiState())

    fun newRule() { _draft.value = AutoReplyDraft(name = "", message = "") }
    fun preset(name: String) { AutoReplyPresets.ALL.firstOrNull { it.name == name }?.let { _draft.value = it.toDraft() } }
    fun edit(id: Long) = viewModelScope.launch {
        repo.observeAutoReplies().first().firstOrNull { it.id == id }?.let { _draft.value = it.toDraft() }
    }
    fun change(d: AutoReplyDraft) { _draft.value = d }
    fun setTime(start: Boolean, minute: Int) { _draft.value = _draft.value?.let { if (start) it.copy(startMinute = minute) else it.copy(endMinute = minute) } }
    fun dismiss() { _draft.value = null }

    fun save() = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        if (d.name.isBlank() || d.message.isBlank() || d.days == 0) return@launch
        repo.saveAutoReply(d.toRule())
        _draft.value = null
        if (!roles.isHeld(AppRole.SMS)) _events.send("Saved. Make Callion your SMS app so it can send auto-replies.")
        else _events.send("Saved \"${d.name.trim()}\"")
    }

    fun delete() = viewModelScope.launch {
        val d = _draft.value ?: return@launch
        if (d.id != 0L) repo.deleteAutoReply(d.id)
        _draft.value = null
    }

    fun toggle(id: Long, enabled: Boolean) = viewModelScope.launch { repo.setAutoReplyEnabled(id, enabled) }

    fun setReminders(v: Boolean) = viewModelScope.launch {
        settings.setReminders(v)
        runCatching { if (v) ReminderWorker.schedule(context) else ReminderWorker.cancel(context) }
    }

    private fun startOfToday() = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
