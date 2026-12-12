package com.altercall.presentation.viewmodel

import android.text.format.DateUtils
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.GreetingScriptInput
import com.altercall.ai.guard.Guardian
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.ai.guard.SensitiveKind
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.SmsRepository
import com.altercall.guard.GuardianNotifier
import com.altercall.presentation.ui.model.ContactSuggestionUi
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Shield › Family safety. Guardians live in the encrypted messages store; contacts are searched on demand and never saved. */
@HiltViewModel
class FamilyViewModel @Inject constructor(
    private val repo: SmsRepository,
    private val settings: SettingsRepository,
    private val roles: RoleHelper,
    private val contacts: ContactsLookup,
    private val notifier: GuardianNotifier,
) : ViewModel() {

    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private val _suggestions = MutableStateFlow<List<ContactSuggestionUi>>(emptyList())
    val suggestions: StateFlow<List<ContactSuggestionUi>> = _suggestions
    /** Bumped on resume so a role granted in system settings shows up. */
    private val refresh = MutableStateFlow(0)

    val state: StateFlow<FamilyUiState> = combine(
        settings.settings, repo.observeGuardians(), repo.observeLastGuardianAlert(), refresh,
    ) { s, guardians, last, _ ->
        val owner = s.userName.takeUnless { it == GreetingScriptInput.DEFAULT_NAME }.orEmpty()
        FamilyUiState(
            elderMode = s.elderMode,
            guardianAlerts = s.guardianAlerts,
            guardians = guardians.map { GuardianUi(it.number, it.name) },
            canSend = roles.isHeld(AppRole.SMS),
            ownerName = owner,
            preview = GuardianAlerts.alert(owner, SensitiveKind.OTP, SAMPLE_CALLER, System.currentTimeMillis()),
            lastAlert = last?.let {
                val now = System.currentTimeMillis()
                val whenText = if (now - it.at < 60_000) "just now"
                    else DateUtils.getRelativeTimeSpanString(it.at, now, DateUtils.MINUTE_IN_MILLIS)
                val what = if (it.kind == "TEST") "Test text" else "Last alert"
                "$what $whenText, to ${it.sentTo}"
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FamilyUiState())

    fun onResume() { refresh.value++ }

    fun setElderMode(on: Boolean) = viewModelScope.launch {
        settings.setElderMode(on)
        _events.send(if (on) "Elder mode on: bigger text and strict screening" else "Elder mode off")
    }

    fun setGuardianAlerts(on: Boolean) = viewModelScope.launch { settings.setGuardianAlerts(on) }

    fun setOwnerName(name: String) = viewModelScope.launch { settings.setUserName(name) }

    fun add(name: String, number: String) = viewModelScope.launch {
        val current = repo.guardians()
        when {
            !GuardianAlerts.validNumber(number) -> _events.send("That number doesn't look right")
            current.size >= GuardianAlerts.MAX_GUARDIANS -> _events.send("You can add up to ${GuardianAlerts.MAX_GUARDIANS} guardians")
            else -> {
                repo.addGuardian(Guardian(number, name))
                _events.send("Added ${name.ifBlank { number }}. Tell them to expect a text from you.")
            }
        }
        _suggestions.value = emptyList()
    }

    fun remove(g: GuardianUi) = viewModelScope.launch { repo.removeGuardian(g.number) }

    fun sendTest() = viewModelScope.launch {
        val n = runCatching { notifier.sendInvite() }.getOrElse { -1 }
        _events.send(
            when {
                n > 0 -> "Test text sent to ${if (n == 1) "your guardian" else "$n guardians"}"
                n == 0 -> "Make Callion your SMS app first"
                else -> "Couldn't send the text. Check your SIM and try again."
            },
        )
    }

    fun search(query: String) = viewModelScope.launch {
        val q = query.trim()
        _suggestions.value = if (q.length < 2) emptyList() else withContext(Dispatchers.IO) {
            contacts.search(q, limit = 8).filter { GuardianAlerts.validNumber(it.number) }
                .distinctBy { it.number.filter(Char::isDigit).takeLast(10) }
                .map { ContactSuggestionUi(it.name, it.number) }
        }
    }

    private companion object {
        /** Only the last four digits show in the preview, as in a real alert. */
        const val SAMPLE_CALLER = "+919876502110"
    }
}
