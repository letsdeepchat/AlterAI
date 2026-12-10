package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.model.InCallUiState
import com.altercall.telecom.CallManager
import com.altercall.telecom.CallUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class InCallViewModel @Inject constructor(private val calls: CallManager) : ViewModel() {

    private val ticker = flow { while (true) { emit(System.currentTimeMillis()); delay(1_000) } }

    val state: StateFlow<InCallUiState> = combine(calls.call, calls.live, ticker) { c, live, now ->
        if (c == null) InCallUiState(phase = InCallPhase.ENDED) else InCallUiState(
            label = c.label, number = c.number,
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
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), InCallUiState())

    fun answer() = calls.answer()
    fun decline() = calls.decline()
    fun hangUp() = calls.hangUp()
    fun takeOver() = calls.takeOver()
    fun mute() = calls.toggleMute()
    fun speaker() = calls.toggleSpeaker()
    fun hold() = calls.toggleHold()
    fun dtmf(c: Char) = calls.dtmf(c)
}
