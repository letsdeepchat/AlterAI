package com.altercall.presentation.viewmodel

import com.altercall.telecom.CallLabels
import android.content.Context
import android.media.AudioAttributes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.tts.VoiceCatalog
import com.altercall.ai.tts.VoiceOutput
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.ai.tts.VoiceStyle
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactSearch
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.ai.guard.ReportMedium
import com.altercall.ai.guard.ReportTarget
import com.altercall.ai.guard.RiskExplainer
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.RuleType
import com.altercall.domain.Sensitivity
import com.altercall.domain.Speaker
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.DialerSearchUi
import com.altercall.presentation.ui.model.SearchScope
import com.altercall.presentation.ui.model.TurnUi
import com.altercall.presentation.ui.model.VoiceNoteUi
import com.altercall.presentation.ui.model.matchesCallFilter
import com.altercall.presentation.ui.model.searchDialer
import com.altercall.search.SearchIndex
import com.altercall.ai.voicenote.VoiceNotePlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.altercall.ai.copilot.CallCopilot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject

/** Dialer call history: filters, search, expanded row, transcript, and Recordings playback. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActivityViewModel @Inject constructor(
    private val calls: CallLogRepository,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val voices: VoiceOutputFactory,
    private val sms: SmsRepository,
    vault: com.altercall.data.repository.VaultRepository,
    contactSearch: ContactSearch,
    @ApplicationContext context: Context,
) : ViewModel() {

    private val player = VoiceNotePlayer(context, viewModelScope)

    private val filter = MutableStateFlow(ActivityFilterUi.ALL)
    private val expanded = MutableStateFlow<Long?>(null)
    /** Unlock lasts for this ViewModel's lifetime (i.e. until the app leaves the Dialer's back stack). */
    private val unlocked = MutableStateFlow(false)
    /** The search field's text. Compose state, so a typed letter is on screen in the same frame whatever the results take. */
    var query by mutableStateOf("")
        private set
    private val typed = MutableStateFlow("")
    private val scope = MutableStateFlow(SearchScope.ALL)
    private val playing = MutableStateFlow<Long?>(null)
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** Calls with the secret vault's private contacts are shown only inside the vault (1.4.0). Built off the main thread. */
    private val all: SharedFlow<List<CallItemUi>> = combine(calls.observeAll(), vault.privateNumbers(), calls.observeVoiceNotes()) { list, private, notes ->
        val byCall = notes.associateBy { it.callId }
        list.filterNot { private.hides(it.e164) }.map { r -> r.toUi(byCall[r.id]?.let { VoiceNoteUi(it.durationMs, isNew = it.heardAt == null) }) }
    }.flowOn(Dispatchers.Default).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    private val items = combine(all, filter) { list, f -> list.filter { matchesCallFilter(it, f) } }.flowOn(Dispatchers.Default)

    /** The Dialer's search. Both indexes are ready before the first letter, and a newer letter drops an unfinished search. */
    val results: StateFlow<DialerSearchUi> = combine(
        typed, scope, contactSearch.snapshot, all.map { SearchIndex(it, CallItemUi::title, CallItemUi::number) },
    ) { q, s, c, history -> searchDialer(q, s, c.index, history, c.permission) }
        .conflate().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DialerSearchUi())

    private val transcript = expanded.flatMapLatest { id -> if (id == null) flowOf(emptyList()) else calls.observeTranscript(id) }
        .map { turns -> turns.map { TurnUi(it.speaker, it.text, at(it.atMs).format(TIME), it.intent) } }

    val state: StateFlow<ActivityUiState> = combine(
        combine(filter, playing, player.state) { f, p, v -> Triple(f, p, player.toUi(v)) }, combine(items, all) { i, a -> i to a }, expanded, transcript,
        combine(settings.settings, unlocked) { s, u -> (s.biometricLock && !u) to s.showSpamId },
    ) { (f, p, voice), (i, a), e, t, (locked, showSpam) ->
        val open = e?.let { id -> a.firstOrNull { it.id == id } }
        val risk = open?.takeIf { it.direction != CallDirection.OUTGOING }?.let { c ->
            // A locked vault hides the transcript, so the risk then explains only what's on the row.
            val callerTurns = if (locked) emptyList() else t.filter { it.speaker == Speaker.CALLER }.map { it.text }
            RiskExplainer.forCall(c.riskScore, listOf(c.reason).filter { it.isNotBlank() }, callerTurns, trusted = c.isContact)
        }
        // Copilot: rebuilt from the note and (unless the vault is locked) the screened transcript each time it's shown.
        val copilot = open?.let { c ->
            CallCopilot.summarize(CallCopilot.Input(
                who = c.title.takeIf { c.isContact || c.title != c.number },
                intent = c.intent,
                callerLines = if (locked) emptyList() else t.filter { it.speaker == Speaker.CALLER }.map { it.text },
                note = c.note,
                endedAt = c.startedAt,
                flagged = c.outcome == CallOutcome.AI_REJECTED || c.outcome == CallOutcome.BLOCKED,
            )).takeUnless { it.isEmpty }
        }
        ActivityUiState(
            filter = f, items = i, expandedId = e, transcript = if (locked) emptyList() else t, vaultLocked = locked,
            playingId = p, showSpamId = showSpam, risk = risk, copilot = copilot,
            voicePlayback = voice, newVoiceNotes = a.count { it.voiceNote?.isNew == true },
            missedCount = a.count { it.outcome == CallOutcome.MISSED && it.direction != CallDirection.OUTGOING && isToday(it.startedAt) },
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityUiState())

    fun setFilter(f: ActivityFilterUi) { filter.value = f }
    fun search(typedText: String) { query = typedText; typed.value = typedText }
    fun setSearchScope(s: SearchScope) { scope.value = s }
    /** Search was closed: the next one starts empty, on All. */
    fun endSearch() { search(""); scope.value = SearchScope.ALL }
    fun toggle(id: Long) { expanded.value = if (expanded.value == id) null else id }
    /** From a notification: show this call, expanded, whatever filter or search was on. */
    fun open(id: Long) { filter.value = ActivityFilterUi.ALL; endSearch(); expanded.value = id }
    fun markUnlocked() { unlocked.value = true }
    fun allow(item: CallItemUi) = item.number?.let { n ->
        viewModelScope.launch { rules.remove(RuleType.BLOCK, n); rules.add(RuleType.ALLOW, n, "Allowed from call history"); _events.send(
            if (settings.current().sensitivity == Sensitivity.BALANCED) "$n will always ring" else "$n will ring directly when screening is on Balanced") }
    }
    /** Logged only on this phone, so Shield can show how many scams were reported. */
    fun logReport(target: ReportTarget, item: CallItemUi) = item.number?.let { n ->
        viewModelScope.launch { sms.logReport(target.name, ReportMedium.CALL.name, n) }
    }
    fun block(item: CallItemUi) = item.number?.let { n ->
        viewModelScope.launch { rules.remove(RuleType.ALLOW, n); rules.add(RuleType.BLOCK, n, "Blocked from call history"); _events.send("$n is blocked for calls and texts") }
    }

    // ── Voice notes: play what the caller recorded ──────────────────────
    fun toggleVoiceNote(item: CallItemUi) {
        // The lock that hides what callers said in transcripts covers their voice too.
        if (state.value.vaultLocked) { viewModelScope.launch { _events.send("Unlock first: tap the call, then Unlock") }; return }
        stopPlayback()
        player.toggle(item.id, load = {
            calls.voiceNoteAudio(item.id)?.also { calls.markVoiceNoteHeard(item.id) }
        }, onMissing = { viewModelScope.launch { _events.send("This voice note isn't on this phone any more") } })
    }
    fun seekVoiceNote(item: CallItemUi, positionMs: Long) = player.seek(item.id, positionMs)

    // ── Recordings: replay a screened conversation from its transcript ──────────────────────
    private var playJob: Job? = null
    private var playOut: VoiceOutput? = null

    /**
     * Only a voice note is ever recorded, so the rest of a screened conversation is replayed from its saved
     * transcript: the AI's lines in the screening voice, the caller's in a contrasting voice. The same
     * HybridVoiceOutput path as Rules › Preview (USAGE_ASSISTANT, with its system-voice fallback).
     */
    fun togglePlay(item: CallItemUi) {
        if (playing.value == item.id) { stopPlayback(); return }
        stopPlayback(); player.pause()
        if (state.value.vaultLocked) { viewModelScope.launch { _events.send("Unlock the transcript first: tap the call, then Unlock") }; return }
        playJob = viewModelScope.launch {
            val turns = runCatching { calls.transcript(item.id) }.getOrDefault(emptyList()).filter { it.speaker != Speaker.SYSTEM && it.text.isNotBlank() }
            if (turns.isEmpty()) { _events.send("No conversation was saved for this call"); return@launch }
            playing.value = item.id
            val s = settings.current()
            val aiVoice = VoiceCatalog.byId(s.voiceId)
            val callerVoice = contrastingVoice(aiVoice)
            var current: Pair<VoiceStyle, Float> = aiVoice to s.speechRate
            val out = voices.create { current }.also { playOut = it }
            try {
                if (!out.prepare(AudioAttributes.USAGE_ASSISTANT)) { _events.send("No voice available on this device"); return@launch }
                for (t in turns) {
                    current = if (t.speaker == Speaker.AI) aiVoice to s.speechRate else callerVoice to 1.0f
                    if (!out.speak(t.text)) break
                }
            } finally {
                out.release(); playOut = null
                if (playing.value == item.id) playing.value = null
            }
        }
    }

    private fun stopPlayback() {
        playOut?.stop(); playJob?.cancel(); playJob = null; playing.value = null
    }

    override fun onCleared() { playOut?.stop(); player.stop(); super.onCleared() }

    private fun contrastingVoice(ai: VoiceStyle): VoiceStyle =
        VoiceCatalog.SELECTABLE.firstOrNull { it.family == ai.family && it.male != ai.male && it.accent == ai.accent }
            ?: VoiceCatalog.SELECTABLE.firstOrNull { it.male != ai.male } ?: ai

    private fun CallRecordEntity.toUi(voiceNote: VoiceNoteUi?) = CallItemUi(
        id = id,
        title = displayName ?: networkName ?: callerStatedName?.let { "$it (unverified)" } ?: e164 ?: "Hidden number",
        number = e164,
        timeLabel = at(startedAt).format(WHEN),
        decision = decision, outcome = outcome, riskScore = riskScore, intent = intent,
        reason = topReason, summary = summary,
        durationLabel = durationMs.takeIf { it >= 1000 }?.let { formatDuration(it) },
        shortDuration = durationMs.takeIf { it >= 1000 }?.let { shortDuration(it) },
        direction = direction,
        // Voicemail and conference rows carry a fixed label in displayName, but they aren't contacts.
        isContact = displayName != null && displayName != CallLabels.VOICEMAIL && displayName != CallLabels.CONFERENCE,
        shortTime = MessagesViewModel.timeLabel(startedAt),
        startedAt = startedAt,
        note = note,
        voiceNote = voiceNote,
    )

    companion object {
        // java.time formatters are safe to share between threads; SimpleDateFormat isn't.
        private val TIME = DateTimeFormatter.ofPattern("h:mm:ss", Locale.getDefault())
        private val WHEN = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.getDefault())
        private fun at(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())

        fun formatDuration(ms: Long): String {
            val s = ms / 1000
            return when {
                s < 60 -> "${s}s"
                s < 3600 -> "${s / 60}m ${s % 60}s"
                else -> "${s / 3600}h ${(s % 3600) / 60}m"
            }
        }

        /** For the one-line row: "49m" instead of "49m 12s", so the line fits beside the call button. */
        fun shortDuration(ms: Long): String = (ms / 1000).let { s -> if (s in 60 until 3600) "${s / 60}m" else formatDuration(ms) }

        fun isToday(at: Long, now: Calendar = Calendar.getInstance()): Boolean {
            val c = Calendar.getInstance().apply { timeInMillis = at }
            return c.get(Calendar.YEAR) == now.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        }
    }
}
