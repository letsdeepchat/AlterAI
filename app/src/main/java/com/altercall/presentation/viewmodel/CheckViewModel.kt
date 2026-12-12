package com.altercall.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.guard.CheckAnything
import com.altercall.ai.guard.CheckFact
import com.altercall.ai.guard.CheckKind
import com.altercall.ai.guard.ReportMedium
import com.altercall.ai.guard.ReportTarget
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.screens.CheckUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Shield › Check anything (route "check?text=…", also the target of "Share › Check with Callion"). */
@HiltViewModel
class CheckViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val rules: RuleRepository,
    private val calls: CallLogRepository,
    private val sms: SmsRepository,
    private val cc: CountryCodeProvider,
    private val contacts: ContactsLookup,
) : ViewModel() {

    private val _state = MutableStateFlow(CheckUiState(input = handle.get<String>("text").orEmpty()))
    val state: StateFlow<CheckUiState> = _state.asStateFlow()
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init { if (_state.value.input.isNotBlank()) check() }

    fun setInput(v: String) = _state.update { it.copy(input = v.take(4000), result = null, localFacts = emptyList()) }

    fun check() = viewModelScope.launch {
        val input = _state.value.input
        val result = withContext(Dispatchers.Default) { CheckAnything.check(input) }
        val local = if (result.kind == CheckKind.NUMBER) localFacts(input) else emptyList()
        _state.update { it.copy(result = result, localFacts = local) }
    }

    /** What only this phone knows about a number. Read from Callion's encrypted stores; nothing leaves the phone. */
    private suspend fun localFacts(raw: String): List<CheckFact> = withContext(Dispatchers.IO) {
        val facts = mutableListOf<CheckFact>()
        val e164 = cc.normalize(raw)
        runCatching { contacts.match(raw)?.displayName }.getOrNull()?.let { facts += CheckFact("Saved in your contacts as $it", true) }
        if (e164 != null) {
            val snap = rules.snapshot()
            when {
                snap.isBlocked(e164) -> facts += CheckFact("You blocked this number", false)
                snap.isAllowed(e164) -> facts += CheckFact("On your allow list", true)
                snap.blockedPrefix(e164) != null -> facts += CheckFact("In a number series you blocked", false)
            }
            val n = runCatching { calls.countFrom(e164) }.getOrDefault(0)
            val spam = runCatching { calls.spamFrom(e164) }.getOrDefault(0)
            if (spam > 0) facts += CheckFact("Callion blocked or rejected $spam call${if (spam == 1) "" else "s"} from it", false)
            else if (n > 0) facts += CheckFact("$n call${if (n == 1) "" else "s"} with it in your history", null)
            val texts = runCatching { sms.inboundCount(e164) }.getOrDefault(0)
            val spamTexts = runCatching { sms.spamCount(e164) }.getOrDefault(0)
            if (spamTexts > 0) facts += CheckFact("$spamTexts of its $texts text${if (texts == 1) "" else "s"} were filed as spam", false)
            else if (texts > 0) facts += CheckFact("$texts text${if (texts == 1) "" else "s"} from it", null)
            val reported = runCatching { sms.reportsFor(e164) }.getOrDefault(0) + runCatching { sms.reportsFor(raw) }.getOrDefault(0)
            if (reported > 0) facts += CheckFact("You've already reported it", false)
        }
        facts
    }

    fun block() = viewModelScope.launch {
        val e164 = cc.normalize(_state.value.input) ?: return@launch
        rules.remove(RuleType.ALLOW, e164); rules.add(RuleType.BLOCK, e164, "Blocked from Check anything")
        _events.send("Blocked for calls and texts")
        check()
    }

    /** The subject of a report from this screen, and its medium (a number is reported as a call). */
    fun reportSubject(): Pair<String, ReportMedium> {
        val r = _state.value.result
        return if (r?.kind == CheckKind.NUMBER) (cc.normalize(_state.value.input) ?: _state.value.input.trim()) to ReportMedium.CALL
        else _state.value.input.trim() to ReportMedium.SMS
    }

    fun logReport(target: ReportTarget) = viewModelScope.launch {
        val (subject, medium) = reportSubject()
        sms.logReport(target.name, medium.name, subject.take(64))
    }
}
