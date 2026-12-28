package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.model.InCallUiState
import com.altercall.presentation.ui.model.OtherCallUi
import com.altercall.presentation.ui.model.ConferenceMemberUi
import com.altercall.presentation.ui.model.NoteSaveUi
import com.altercall.presentation.ui.model.RecentNotesUi
import com.altercall.presentation.ui.model.SimOptionUi
import com.altercall.telecom.AudioRoute
import com.altercall.telecom.CallManager
import com.altercall.telecom.CallUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class InCallViewModel @Inject constructor(
    private val calls: CallManager,
    settings: com.altercall.data.prefs.SettingsRepository,
    /** More menu: contact lookup and blocking. Lazy: built only when the user opens one of them. */
    private val actions: dagger.Lazy<CallScreenActions>,
) : ViewModel() {

    private val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(1_000) } }

    val state: StateFlow<InCallUiState> = combine(calls.call, calls.live, ticker, settings.settings) { c, live, now, st ->
        if (c == null) InCallUiState(phase = InCallPhase.ENDED) else InCallUiState(
            gesture = st.gesture, quickResponses = st.quickResponses, showSpamId = st.showSpamId,
            label = c.label, number = c.number, callerInfo = c.info,
            otherCalls = c.multi.others.map { OtherCallUi(it.label, it.status) },
            participants = c.multi.participants.map { ConferenceMemberUi(it.key, it.label, it.canSeparate, it.canDisconnect) },
            canSwap = c.multi.canSwap, canMerge = c.multi.canMerge, canAddCall = c.multi.canAddCall,
            waitingBehind = c.multi.waitingBehind,
            sims = c.sims.map { SimOptionUi(it.id, it.label) },
            phase = when (c.state) {
                CallUiState.RINGING -> InCallPhase.RINGING
                CallUiState.DIALING -> InCallPhase.DIALING
                CallUiState.ACTIVE -> InCallPhase.ACTIVE
                CallUiState.HOLDING -> InCallPhase.HOLDING
                CallUiState.AI_SCREENING -> InCallPhase.AI_SCREENING
                CallUiState.AI_ESCALATED -> InCallPhase.AI_ESCALATED
                CallUiState.DISCONNECTED -> InCallPhase.ENDED
            },
            elapsedLabel = c.connectedAtMs?.let { ((now - it) / 1000).let { s -> "%02d:%02d".format(s / 60, s % 60) } } ?: "",
            muted = c.muted, speaker = c.speaker, riskScore = c.riskScore, reason = c.reason,
            summary = c.summary ?: live?.summary,
            live = live?.takeIf { c.state == CallUiState.AI_SCREENING || c.state == CallUiState.AI_ESCALATED },
            risk = live?.takeIf { c.state == CallUiState.AI_SCREENING || c.state == CallUiState.AI_ESCALATED }
                ?.turns?.filter { it.speaker == com.altercall.domain.Speaker.CALLER }?.map { it.text }?.takeIf { it.isNotEmpty() }
                ?.let { turns -> com.altercall.ai.guard.RiskExplainer.forCall(c.riskScore ?: 0.0, listOfNotNull(c.reason), turns, live = true, trusted = c.known) },
            // Not on a call to an official helpline: Scam Guard doesn't act there (bank IVRs send OTPs).
            guardWatching = st.otpGuard && !c.known && c.state == CallUiState.ACTIVE &&
                com.altercall.ai.guard.VerifiedDirectory.helplineFor(c.number) == null,
            bluetoothAvailable = c.audio.bluetoothAvailable, bluetoothOn = c.audio.current == AudioRoute.BLUETOOTH,
            bluetoothName = c.audio.bluetoothName, known = c.known,
            predicted = c.predicted?.takeIf { !c.known }, predictedWhy = c.predictedWhy?.takeIf { !c.known },
            note = c.note, noteKey = c.noteKey, noteSave = NoteSaveUi.valueOf(c.noteSave.name),
        ).let { ui -> if (c.audio.reported) ui.copy(speaker = c.audio.current == AudioRoute.SPEAKER) else ui }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), InCallUiState())

    /**
     * True once there is no call to show: CallManager published null (onCallRemoved) or a
     * DISCONNECTED call. Read straight from CallManager's StateFlow, so a conflated update or a
     * screen that was off when the call ended still sees it the moment it resumes collecting.
     */
    val callGone: Flow<Boolean> = calls.call.map { it == null || it.state == CallUiState.DISCONNECTED }.distinctUntilChanged()

    /** No InCallService call at all (e.g. opened from a stale notification after a restart). */
    fun noLiveCall() = !calls.hasLiveCall()

    fun answer() = calls.answer()
    fun decline() = calls.decline()
    fun reply(text: String) = calls.declineWithMessage(text)
    fun hangUp() = calls.hangUp()
    fun takeOver() = calls.takeOver()
    fun sayForMe(text: String, endCall: Boolean) = calls.sayForMe(text, endCall)
    fun mute() = calls.toggleMute()
    fun speaker() = calls.toggleSpeaker()
    fun hold() = calls.toggleHold()
    fun dtmf(c: Char) = calls.dtmf(c)
    fun swap() = calls.swap()
    fun merge() = calls.merge()
    fun answerWaiting(endCurrent: Boolean) = calls.answerWaiting(endCurrent)
    fun separate(key: Long) = calls.separate(key)
    fun endParticipant(key: Long) = calls.endParticipant(key)
    fun selectSim(id: String) = calls.selectSim(id)
    fun bluetooth() = calls.toggleBluetooth()
    fun saveNote(text: String) { calls.call.value?.let { calls.setNote(it.noteKey, text) } }

    // ── ⋮ › Note: notes from earlier calls ──
    /** The screen shows over the lock screen, so other people's notes stay hidden until the phone is unlocked. */
    private val notesFor = MutableStateFlow(false to true) // panel open, phone locked
    fun notesPanel(open: Boolean, phoneLocked: Boolean) { notesFor.value = open to phoneLocked }

    @OptIn(ExperimentalCoroutinesApi::class)
    val recentNotes: StateFlow<RecentNotesUi> = combine(
        notesFor, calls.call.map { it?.number to it?.recordId }.distinctUntilChanged(),
    ) { panel, call -> panel to call }.flatMapLatest { (panel, call) ->
        val (open, locked) = panel
        when {
            !open -> flowOf(RecentNotesUi(loading = true)) // nothing is read until the note is opened
            locked -> flowOf(RecentNotesUi(locked = true))
            else -> actions.get().recentNotes(call.first, call.second).map { RecentNotesUi(it) }
                .catch { emit(RecentNotesUi()) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), RecentNotesUi(loading = true))

    /** ⋮ › View contact / Add to contacts: the contact's id when the number is saved, else null (start a new one). */
    fun contactFor(number: String?, done: (Long?) -> Unit) = viewModelScope.launch {
        done(runCatching { actions.get().contactId(number) }.getOrNull())
    }

    /** ⋮ › Block number: future calls and texts from it are declined, and this call ends. */
    fun block(number: String?) {
        val raw = number?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            runCatching { actions.get().block(raw) }
            calls.hangUp()
        }
    }
}
