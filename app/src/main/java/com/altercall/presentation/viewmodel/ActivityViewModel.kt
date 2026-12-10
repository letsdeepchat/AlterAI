package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.ActivityFilter
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.RuleRepository
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.TurnUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val calls: CallLogRepository,
    private val rules: RuleRepository,
    settings: SettingsRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(ActivityFilterUi.ALL)
    private val expanded = MutableStateFlow<Long?>(null)
    /** Unlock lasts for this ViewModel's lifetime (i.e. until the app leaves the Activity tab's back stack). */
    private val unlocked = MutableStateFlow(false)
    private val query = MutableStateFlow("")

    private val items = combine(filter.flatMapLatest { f -> calls.observe(f.toRepo()) }, query) { list, q ->
        val needle = q.trim().lowercase()
        list.map { it.toUi() }.filter { needle.isEmpty() || it.title.lowercase().contains(needle) || it.number?.contains(needle) == true }
    }
    private val transcript = expanded.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else calls.observeTranscript(id) }
        .map { turns -> turns.map { TurnUi(it.speaker, it.text, TIME.format(Date(it.atMs)), it.intent) } }

    val state: StateFlow<ActivityUiState> = combine(
        combine(filter, query) { f, q -> f to q }, items, expanded, transcript,
        combine(settings.settings, unlocked) { s, u -> s.biometricLock && !u },
    ) { (f, q), i, e, t, locked ->
        ActivityUiState(f, i, e, if (locked) emptyList() else t, locked, q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityUiState())

    fun setFilter(f: ActivityFilterUi) { filter.value = f }
    fun setQuery(q: String) { query.value = q }
    fun toggle(id: Long) { expanded.value = if (expanded.value == id) null else id }
    fun markUnlocked() { unlocked.value = true }
    fun allow(item: CallItemUi) = item.number?.let { n -> viewModelScope.launch { rules.remove(RuleType.BLOCK, n); rules.add(RuleType.ALLOW, n, "Allowed from Recents") } }
    fun block(item: CallItemUi) = item.number?.let { n -> viewModelScope.launch { rules.remove(RuleType.ALLOW, n); rules.add(RuleType.BLOCK, n, "Blocked from Recents") } }

    private fun ActivityFilterUi.toRepo() = when (this) {
        ActivityFilterUi.ALL -> ActivityFilter.ALL
        ActivityFilterUi.NON_SPAM -> ActivityFilter.NON_SPAM
        ActivityFilterUi.SPAM -> ActivityFilter.SPAM
        ActivityFilterUi.RECORDINGS -> ActivityFilter.RECORDINGS
    }

    private fun CallRecordEntity.toUi() = CallItemUi(
        id = id,
        title = displayName ?: callerStatedName?.let { "$it (unverified)" } ?: e164 ?: "Hidden number",
        number = e164,
        timeLabel = WHEN.format(Date(startedAt)),
        decision = decision, outcome = outcome, riskScore = riskScore, intent = intent,
        reason = topReason, summary = summary,
        durationLabel = durationMs.takeIf { it > 0 }?.let { "${it / 60_000}m ${(it / 1000) % 60}s" },
    )

    private companion object {
        val TIME = SimpleDateFormat("h:mm:ss", Locale.getDefault())
        val WHEN = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
    }
}
