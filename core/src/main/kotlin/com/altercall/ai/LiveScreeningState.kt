package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.Speaker

/** Observable state of a live (or simulated) AI screening conversation. */
data class LiveScreeningState(
    val phase: Phase = Phase.IDLE,
    val turns: List<Turn> = emptyList(),
    val partial: String = "",
    val intent: IntentResult? = null,
    val level: Float = 0f,
    val sttMode: SttMode = SttMode.ON_DEVICE,
    val resolution: ScreeningStateMachine.Resolution? = null,
    val summary: String? = null,
    /** Which synthesiser is speaking, e.g. "Kokoro · Heart", "Piper", "System voice". */
    val voiceLabel: String = "",
    /** 1.3.0: the assistant is keeping a scam caller busy (time-waster) instead of hanging up. */
    val keepingBusy: Boolean = false,
) {
    /** RECORDING (1.5.0): the caller is leaving a voice note. */
    enum class Phase { IDLE, GREETING, LISTENING, THINKING, PROBING, RECORDING, CLOSING, ESCALATED, DONE, FAILED }
    enum class SttMode { ON_DEVICE, VAD_ONLY }
    data class Turn(val speaker: Speaker, val text: String, val atMs: Long, val intent: CallerIntent? = null)
}

