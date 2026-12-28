package com.altercall.ai

import com.altercall.ai.receptionist.ReceptionistRules
import kotlinx.coroutines.cancelAndJoin
import android.media.AudioAttributes
import android.util.Log
import com.altercall.ai.ScreeningStateMachine.Action
import com.altercall.ai.ScreeningStateMachine.Event
import com.altercall.ai.tts.VoiceOutput
import com.altercall.ai.voicenote.RecordedNote
import com.altercall.ai.voicenote.SpeechEndpointer
import com.altercall.ai.voicenote.VoiceNoteRecorder
import com.altercall.ai.voicenote.VoiceNoteSource
import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.Sensitivity
import com.altercall.domain.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Telecom-side effects the screener asks for. Implemented by the InCallService and by the Simulator. */
interface ScreeningCallControl {
    /** Called before the AI speaks / listens so the router can switch speaker & mic state. */
    fun onAiSpeaking(speaking: Boolean) {}
    fun disconnect()
    fun escalate(result: IntentResult, summary: String)
    /** AI could not run: stop AI handling and ring the user normally. Must never drop the call. */
    fun failOpen(reason: String)
    fun onTurn(speaker: Speaker, text: String, intent: CallerIntent?) {}
    fun onResolved(resolution: ScreeningStateMachine.Resolution, lastIntent: IntentResult?) {}
    /** The AI has asked for a voice note and is about to record. [onVoiceNote] may or may not follow. */
    fun onRecordingVoiceNote() {}
    /** The caller's recording, also when they hung up while speaking. Called on any thread. */
    fun onVoiceNote(note: RecordedNote) {}
    /** Android gave the AI only silence from the caller, both to record and to transcribe. */
    fun onCallerAudioBlocked() {}
}

/**
 * Executes [ScreeningStateMachine] actions with on-device TTS/STT.
 *
 * Fail-open guarantees (spec §2.3): any TTS init failure, STT engine crash, or unexpected
 * exception emits Event.EngineFailure -> Action.FailOpen, which the telecom layer turns into
 * normal ringing. Nothing here ever calls disconnect() except an explicit reject decision.
 */
class OfflineVoiceScreener(
    private val tts: VoiceOutput,
    private val stt: OfflineStt,
    private val vad: VoiceActivityDetector,
    private val classifier: IntentClassifier,
    private val scope: CoroutineScope,
    private val recorder: VoiceNoteSource = VoiceNoteRecorder(),
) {
    private val _state = MutableStateFlow(LiveScreeningState())
    val state: StateFlow<LiveScreeningState> = _state

    private var machine: ScreeningStateMachine? = null
    private var job: Job? = null
    private var control: ScreeningCallControl? = null
    private var resolvedReported = false
    /** The user has taken the call over: what the microphone still hears is their conversation, not a voice note. */
    @Volatile private var dropNote = false

    fun start(
        script: ScreeningStateMachine.Script,
        sensitivity: Sensitivity,
        control: ScreeningCallControl,
        audioUsage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION,
        rules: ReceptionistRules = ReceptionistRules.DEFAULT,
        risk: Double = 0.0,
        contactName: String? = null,
    ) {
        stop()
        this.control = control
        val sm = ScreeningStateMachine(classifier, script, sensitivity, rules, risk, contactName)
        machine = sm
        dropNote = false
        resolvedReported = false
        _state.value = LiveScreeningState(phase = LiveScreeningState.Phase.GREETING)
        job = scope.launch {
            try {
                if (!tts.prepare(audioUsage)) {
                    dispatch(Event.EngineFailure("Offline text-to-speech unavailable")); return@launch
                }
                _state.update { it.copy(voiceLabel = tts.label()) }
                val useVad = !stt.isOnDeviceAvailable()
                _state.update { it.copy(sttMode = if (useVad) LiveScreeningState.SttMode.VAD_ONLY else LiveScreeningState.SttMode.ON_DEVICE) }
                dispatch(Event.Start)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c // the call ended or the user took over: not an engine failure
            } catch (t: Throwable) {
                Log.e(TAG, "screener crashed", t)
                dispatch(Event.EngineFailure(t.message ?: t.javaClass.simpleName))
            }
        }
    }

    fun userTakeOver() {
        dropNote = true
        job?.cancel() // stop listening and recording at once: from here on it is a private conversation
        scope.launch { dispatch(Event.UserTakeOver) }
    }

    /** 1.5.0: the AI connected this caller but the user didn't pick up, so ask for a voice note instead. */
    fun userDidNotAnswer() {
        job = scope.launch {
            try {
                resolvedReported = false
                dispatch(Event.UserDidNotAnswer)
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "voice note after no answer failed", t)
                dispatch(Event.EngineFailure(t.message ?: t.javaClass.simpleName))
            }
        }
    }

    /**
     * 1.3.0: say a line the user tapped. Whatever the assistant was doing (talking or listening) stops first, then the
     * conversation carries on from the reply, or ends after it when [endCall] is set.
     */
    fun reply(text: String, endCall: Boolean) {
        val old = job
        job = scope.launch {
            try {
                old?.cancelAndJoin()
                tts.stop()
                dispatch(Event.UserReply(text, endCall))
            } catch (c: kotlinx.coroutines.CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.e(TAG, "reply failed", t)
                dispatch(Event.EngineFailure(t.message ?: t.javaClass.simpleName))
            }
        }
    }
    fun callerHungUp() { scope.launch { dispatch(Event.CallerHungUp) } }

    fun stop() {
        job?.cancel(); job = null
        tts.stop()
    }

    fun release() { stop(); tts.release() }

    private suspend fun dispatch(event: Event) {
        val sm = machine ?: return
        val actions = sm.on(event)
        for (a in actions) execute(a, sm)
        // Actions may dispatch nested events (Speak -> SpeechDone -> Listen ...); report resolution once.
        (sm.state as? ScreeningStateMachine.State.Resolved)?.takeUnless { resolvedReported }?.let { r ->
            resolvedReported = true
            _state.update { it.copy(resolution = r.resolution, phase = phaseFor(r.resolution)) }
            control?.onResolved(r.resolution, sm.lastIntent)
        }
    }

    private suspend fun execute(action: Action, sm: ScreeningStateMachine) {
        val ctl = control ?: return
        when (action) {
            is Action.Speak -> {
                _state.update { it.copy(phase = phaseForSpeaking(sm.state), keepingBusy = sm.state is ScreeningStateMachine.State.KeepingBusy) }
                addTurn(Speaker.AI, action.text, null)
                ctl.onAiSpeaking(true)
                val ok = withTimeoutOrNull(20_000) { tts.speak(action.text) } ?: false
                ctl.onAiSpeaking(false)
                _state.update { it.copy(voiceLabel = tts.label()) }
                if (!ok && sm.state !is ScreeningStateMachine.State.Resolved) {
                    dispatch(Event.EngineFailure("Speech synthesis failed")); return
                }
                if (sm.state !is ScreeningStateMachine.State.Resolved) dispatch(Event.SpeechDone)
            }
            is Action.Listen -> listen(action)
            is Action.RecordVoiceNote -> recordVoiceNote(action, ctl)
            is Action.Classified -> _state.update {
                it.copy(intent = action.result, phase = LiveScreeningState.Phase.THINKING, turns = it.turns.tagLastCaller(action.result.intent))
            }
            is Action.EscalateToUser -> {
                _state.update { it.copy(summary = action.summary, phase = LiveScreeningState.Phase.ESCALATED) }
                ctl.escalate(action.result, action.summary)
            }
            Action.Disconnect -> ctl.disconnect()
            Action.StopAudio -> { tts.stop(); ctl.onAiSpeaking(false) }
            is Action.FailOpen -> {
                addTurn(Speaker.SYSTEM, "AI screening unavailable (${action.reason}). Ringing normally.", null)
                ctl.failOpen(action.reason)
            }
        }
    }

    private suspend fun listen(a: Action.Listen) {
        _state.update { it.copy(phase = LiveScreeningState.Phase.LISTENING, partial = "") }
        val vadMode = _state.value.sttMode == LiveScreeningState.SttMode.VAD_ONLY
        val event: Event = if (!vadMode) {
            val r = stt.listen(a.maxMs, a.deadAirMs,
                onPartial = { p -> _state.update { it.copy(partial = p) } },
                onLevel = { l -> _state.update { it.copy(level = l) } })
            if (r.unavailable) {
                // Recogniser missing / language pack not downloaded: switch to VAD for the rest of the call.
                _state.update { it.copy(sttMode = LiveScreeningState.SttMode.VAD_ONLY) }
                vadEvent(a)
            } else heardEvent(r.transcript.orEmpty(), r.speechDetected)
        } else vadEvent(a)
        if (event is Event.Heard && event.transcript.isNotBlank()) addTurn(Speaker.CALLER, event.transcript, null)
        if (event is Event.Heard && event.transcript.isBlank() && event.vadDetectedSpeech) {
            addTurn(Speaker.CALLER, "[speech detected — offline transcription unavailable]", null)
        }
        _state.update { it.copy(partial = "", level = 0f) }
        dispatch(event)
    }

    private suspend fun recordVoiceNote(a: Action.RecordVoiceNote, ctl: ScreeningCallControl) {
        _state.update { it.copy(phase = LiveScreeningState.Phase.RECORDING, partial = "") }
        ctl.onRecordingVoiceNote()
        var saved = false
        val stop = recorder.record(a.maxMs, a.deadAirMs, onLevel = { l -> _state.update { it.copy(level = l) } }) { note ->
            if (!dropNote) { saved = true; ctl.onVoiceNote(note) }
        }
        _state.update { it.copy(level = 0f) }
        val event = when {
            saved -> Event.VoiceNoteLeft
            stop != SpeechEndpointer.Stop.BLOCKED -> Event.NoVoiceNote(captureBlocked = false)
            // The phone's own speech service can sometimes still hear a call this app can't: then keep the text.
            else -> writtenNote()
        }
        if (event is Event.NoVoiceNote && event.captureBlocked) ctl.onCallerAudioBlocked()
        dispatch(event)
    }

    private suspend fun writtenNote(): Event {
        if (_state.value.sttMode == LiveScreeningState.SttMode.VAD_ONLY) return Event.NoVoiceNote(captureBlocked = true)
        val r = stt.listen(WRITTEN_NOTE_MS, ScreeningStateMachine.DEAD_AIR_MS, onPartial = { p -> _state.update { it.copy(partial = p) } })
        _state.update { it.copy(partial = "") }
        val text = r.transcript?.trim().orEmpty()
        if (text.isEmpty()) return Event.NoVoiceNote(captureBlocked = true)
        addTurn(Speaker.CALLER, text, null)
        return Event.VoiceNoteLeft
    }

    private suspend fun vadEvent(a: Action.Listen): Event {
        val v = vad.listen(a.maxMs, a.deadAirMs) { l -> _state.update { it.copy(level = l) } }
        return heardEvent("", v.speechDetected)
    }

    private fun heardEvent(text: String, speech: Boolean): Event =
        if (text.isBlank() && !speech) Event.DeadAir else Event.Heard(text, speech)

    private fun addTurn(speaker: Speaker, text: String, intent: CallerIntent?) {
        _state.update { it.copy(turns = it.turns + LiveScreeningState.Turn(speaker, text, System.currentTimeMillis(), intent)) }
        control?.onTurn(speaker, text, intent)
    }

    private fun List<LiveScreeningState.Turn>.tagLastCaller(intent: CallerIntent): List<LiveScreeningState.Turn> {
        val idx = indexOfLast { it.speaker == Speaker.CALLER }
        return if (idx < 0) this else toMutableList().also { it[idx] = it[idx].copy(intent = intent) }
    }

    private fun phaseForSpeaking(s: ScreeningStateMachine.State) = when (s) {
        ScreeningStateMachine.State.Greeting -> LiveScreeningState.Phase.GREETING
        is ScreeningStateMachine.State.Probing, is ScreeningStateMachine.State.KeepingBusy -> LiveScreeningState.Phase.PROBING
        ScreeningStateMachine.State.Closing -> LiveScreeningState.Phase.CLOSING
        is ScreeningStateMachine.State.Resolved -> LiveScreeningState.Phase.ESCALATED
        ScreeningStateMachine.State.TakingMessage -> LiveScreeningState.Phase.CLOSING
        else -> LiveScreeningState.Phase.GREETING
    }

    private fun phaseFor(r: ScreeningStateMachine.Resolution) = when (r) {
        ScreeningStateMachine.Resolution.ESCALATED, ScreeningStateMachine.Resolution.USER_TOOK_OVER -> LiveScreeningState.Phase.ESCALATED
        ScreeningStateMachine.Resolution.FAILED_OPEN -> LiveScreeningState.Phase.FAILED
        else -> LiveScreeningState.Phase.DONE
    }

    private companion object {
        const val TAG = "OfflineVoiceScreener"
        const val WRITTEN_NOTE_MS = 30_000L
    }
}
