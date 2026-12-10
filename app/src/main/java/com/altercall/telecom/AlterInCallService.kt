package com.altercall.telecom

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.telecom.VideoProfile
import android.util.Log
import com.altercall.ai.IntentClassifier
import com.altercall.ai.OfflineStt
import com.altercall.ai.OfflineVoiceScreener
import com.altercall.ai.ScreeningCallControl
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.VoiceActivityDetector
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.data.local.HandlingMode
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.di.ApplicationScope
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Speaker
import com.altercall.presentation.call.InCallActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Mode B — ROLE_DIALER InCallService (we are the phone UI).
 *
 * For calls the risk engine marks SCREEN_WITH_AI: answer silently, run the offline
 * conversation, then reject / escalate / take a message. Every failure path converges on
 * [failOpen] -> ring the user. The service never disconnects a call except on an explicit
 * reject decision or a user action.
 */
@AndroidEntryPoint
class AlterInCallService : InCallService() {

    @Inject lateinit var coordinator: ScreeningCoordinator
    @Inject lateinit var mapper: CallSignalsMapper
    @Inject lateinit var callManager: CallManager
    @Inject lateinit var notifications: CallNotifications
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var callLog: CallLogRepository
    @Inject lateinit var classifier: IntentClassifier
    @Inject lateinit var voices: VoiceOutputFactory
    @Inject lateinit var neuralTts: NeuralTtsEngine
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val router by lazy { CallAudioRouter(this) }
    private val ringer by lazy { Ringer(this) }
    private var screener: OfflineVoiceScreener? = null
    private var liveJob: Job? = null

    /** Per-call bookkeeping. */
    private inner class Session(val call: Call) {
        var label: String = call.details.handle?.schemeSpecificPart ?: "Unknown"
        var number: String? = call.details.handle?.schemeSpecificPart
        var evaluated: ScreeningCoordinator.Evaluated? = null
        var recordId: Long? = null
        var aiActive = false
        var escalated = false
        var muted = false
        var speaker = false
        var outcome: CallOutcome? = null
        val activeSignal = MutableStateFlow(false)
    }

    private val sessions = LinkedHashMap<Call, Session>()

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            val s = sessions[call] ?: return
            if (state == Call.STATE_ACTIVE) s.activeSignal.value = true
            if (state == Call.STATE_ACTIVE && !s.aiActive && !s.escalated) { ringer.stop(); showOngoing(s) }
            publish()
        }
    }

    // ───────────────────────── lifecycle ─────────────────────────

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
        // Telecom binds us when a call arrives: start loading the neural voice now so it is (usually)
        // ready by the time the screener speaks. HybridVoiceOutput waits ≤2.5 s, then uses the system voice.
        neuralTts.prewarm()
    }

    override fun onCallAdded(call: Call) {
        callManager.attach(this)
        val s = Session(call)
        sessions[call] = s
        call.registerCallback(callback)
        if (stateOf(call) == Call.STATE_RINGING) handleIncoming(s) else {
            // Outgoing (placed via TelecomManager.placeCall from our Dialer) — show the in-call UI.
            s.label = coordinator.contactName(s.number) ?: s.number ?: "Unknown"
            showOngoing(s)
            startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        publish()
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        val s = sessions.remove(call) ?: return
        ringer.stop()
        if (s.aiActive) screener?.callerHungUp()
        finishSession(s, s.outcome ?: if (s.aiActive) CallOutcome.MISSED else null)
        if (sessions.isEmpty()) {
            notifications.cancel(CallNotifications.ID_CALL)
            stopService(Intent(this, ScreeningForegroundService::class.java))
            callManager.publishLive(null)
        }
        publish()
    }

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) router.onAvailableEndpoints(availableEndpoints)
    }

    override fun onDestroy() {
        callManager.detach(this)
        screener?.release()
        ringer.stop()
        router.release()
        scope.cancel()
        super.onDestroy()
    }

    // ───────────────────────── incoming ─────────────────────────

    private fun handleIncoming(s: Session) = scope.launch {
        var name: String? = null
        val signals = mapper.map(s.call.details) { raw -> coordinator.contactName(raw).also { name = it } != null }
        s.label = name ?: signals.e164 ?: if (signals.e164 == null && s.number.isNullOrBlank()) "Hidden number" else s.number!!
        val evaluated = coordinator.cached(signals) ?: withTimeoutOrNull(2_500) { coordinator.evaluate(signals, name) }
        s.evaluated = evaluated
        if (evaluated == null) { ringNormally(s, "Couldn't score in time"); return@launch }

        when (evaluated.verdict.decision) {
            ScreeningDecision.BLOCK -> {
                s.outcome = CallOutcome.BLOCKED
                s.call.reject(false, null)
            }
            ScreeningDecision.SCREEN_WITH_AI -> {
                val reason = cannotScreenReason()
                if (reason == null) startAiScreening(s) else ringNormally(s, reason)
            }
            ScreeningDecision.ALLOW -> ringNormally(s, null)
        }
    }

    /** Spec §2.3 fallbacks: any missing precondition => passive logging + normal ringing. */
    private suspend fun cannotScreenReason(): String? {
        if (!settings.current().aiEnabled) return "AI assistant is off"
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return "Microphone permission missing"
        if (getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return "Battery saver on"
        if (sessions.values.count { stateOf(it.call) == Call.STATE_ACTIVE || stateOf(it.call) == Call.STATE_HOLDING } > 0) {
            return "You're on another call" // never auto-answer call-waiting: it would hold the user's call
        }
        return null
    }

    private fun ringNormally(s: Session, fallbackReason: String?) {
        s.outcome = CallOutcome.ALLOWED
        if (fallbackReason != null && s.evaluated?.verdict?.decision == ScreeningDecision.SCREEN_WITH_AI) s.outcome = CallOutcome.FAILED_OPEN
        val sub = s.evaluated?.let { e ->
            if (e.verdict.decision == ScreeningDecision.ALLOW) "Incoming call"
            else "⚠ ${(e.verdict.score * 100).toInt()}% risk · ${e.verdict.topReason}" + (fallbackReason?.let { " · $it" } ?: "")
        } ?: "Incoming call"
        notifications.notify(CallNotifications.ID_CALL, notifications.incoming(s.label, sub, escalated = false))
        ringer.start()
        publish()
    }

    private fun startAiScreening(s: Session) = scope.launch {
        s.aiActive = true
        val e = s.evaluated!!
        s.recordId = runCatching { coordinator.log(e, HandlingMode.DIALER_ROLE, CallOutcome.MISSED) }.getOrNull()
        startForegroundServiceCompat(s.label)
        publish()

        s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        if (withTimeoutOrNull(5_000) { s.activeSignal.first { it } } == null) {
            failOpen(s, "Call didn't connect for screening"); return@launch
        }
        router.prepareForAi()
        s.muted = true; s.speaker = true

        val st = settings.current()
        val sc = OfflineVoiceScreener(voices.create(), OfflineStt(this@AlterInCallService),
            VoiceActivityDetector(), classifier, scope)
        screener = sc
        liveJob?.cancel()
        liveJob = scope.launch { sc.state.collect { callManager.publishLive(it); updateScreeningNotification(s, it.phase.name) } }
        sc.start(
            ScreeningStateMachine.Script(userName = st.userName, greeting = st.greeting),
            st.sensitivity,
            control(s),
        )
    }

    private fun control(s: Session) = object : ScreeningCallControl {
        override fun onAiSpeaking(speaking: Boolean) {
            router.apply(if (speaking) CallAudioRouter.AiPhase.AI_SPEAKING else CallAudioRouter.AiPhase.AI_LISTENING)
            s.muted = false
        }
        override fun disconnect() { s.outcome = CallOutcome.AI_REJECTED; s.call.disconnect() }
        override fun escalate(result: IntentResult, summary: String) = escalateToUser(s, result.intent, summary)
        override fun failOpen(reason: String) = this@AlterInCallService.failOpen(s, reason)
        override fun onTurn(speaker: Speaker, text: String, intent: CallerIntent?) {
            val id = s.recordId ?: return
            appScope.launch { runCatching { callLog.appendTurn(TranscriptTurnEntity(callId = id, speaker = speaker, text = text, atMs = System.currentTimeMillis(), intent = intent)) } }
        }
        override fun onResolved(resolution: ScreeningStateMachine.Resolution, lastIntent: IntentResult?) {
            s.outcome = when (resolution) {
                ScreeningStateMachine.Resolution.REJECTED_SPAM, ScreeningStateMachine.Resolution.REJECTED_DEAD_AIR -> CallOutcome.AI_REJECTED
                ScreeningStateMachine.Resolution.ESCALATED -> CallOutcome.AI_ESCALATED
                ScreeningStateMachine.Resolution.MESSAGE_TAKEN -> CallOutcome.MESSAGE_TAKEN
                ScreeningStateMachine.Resolution.USER_TOOK_OVER -> CallOutcome.USER_TOOK_OVER
                ScreeningStateMachine.Resolution.CALLER_HUNG_UP -> CallOutcome.MISSED
                ScreeningStateMachine.Resolution.FAILED_OPEN -> CallOutcome.FAILED_OPEN
            }
            val id = s.recordId ?: return
            appScope.launch {
                runCatching {
                    callLog.get(id)?.let { r ->
                        callLog.update(r.copy(outcome = s.outcome!!, intent = lastIntent?.intent, intentConfidence = lastIntent?.confidence,
                            callerStatedName = lastIntent?.extractedName, summary = screener?.state?.value?.summary))
                    }
                }
            }
        }
    }

    /** Legit caller: put them on hold (or keep muted), ring the user, full-screen takeover UI. */
    private fun escalateToUser(s: Session, intent: CallerIntent, summary: String) {
        s.escalated = true
        router.apply(CallAudioRouter.AiPhase.AI_IDLE); s.muted = true
        if (s.call.details.can(Call.Details.CAPABILITY_HOLD)) s.call.hold()
        ringer.startEscalationAlert()
        notifications.notify(CallNotifications.ID_CALL, notifications.incoming(s.label, "AI: $summary", escalated = true))
        // Default dialers are exempt from background-activity-start limits while bound; the
        // full-screen intent above covers the locked case.
        runCatching { startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        publish(summary)
    }

    private fun failOpen(s: Session, reason: String) {
        Log.w(TAG, "fail-open: $reason")
        screener?.stop()
        s.aiActive = false
        if (stateOf(s.call) == Call.STATE_ACTIVE || stateOf(s.call) == Call.STATE_HOLDING) {
            // Already answered: we can't un-answer, so treat as an escalation with no summary.
            escalateToUser(s, CallerIntent.UNKNOWN, "AI unavailable ($reason). Caller is waiting.")
        } else ringNormally(s, reason)
        s.outcome = CallOutcome.FAILED_OPEN
    }

    // ───────────────────────── user actions (via CallManager) ─────────────────────────

    private fun focused(): Session? =
        sessions.values.firstOrNull { it.escalated } ?: sessions.values.firstOrNull { stateOf(it.call) == Call.STATE_RINGING }
        ?: sessions.values.firstOrNull { stateOf(it.call) == Call.STATE_ACTIVE } ?: sessions.values.firstOrNull()

    internal fun answerFocused() { focused()?.let { ringer.stop(); it.call.answer(VideoProfile.STATE_AUDIO_ONLY) } }
    internal fun declineFocused() { focused()?.let { ringer.stop(); it.call.reject(false, null) } }
    internal fun hangUpFocused() { focused()?.call?.disconnect() }

    /** "Take Over Call": stop TTS/STT, unhold, unmute, earpiece — the user now owns the audio. */
    internal fun takeOver() {
        val s = focused() ?: return
        screener?.userTakeOver()
        ringer.stop()
        s.aiActive = false; s.escalated = false
        if (stateOf(s.call) == Call.STATE_HOLDING) s.call.unhold()
        if (stateOf(s.call) == Call.STATE_RINGING) s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        router.apply(CallAudioRouter.AiPhase.HANDED_TO_USER)
        s.muted = false; s.speaker = false
        s.outcome = CallOutcome.USER_TOOK_OVER
        stopService(Intent(this, ScreeningForegroundService::class.java))
        showOngoing(s)
        publish()
    }

    internal fun toggleMute() { focused()?.let { it.muted = !it.muted; router.setMuted(it.muted); publish() } }
    internal fun toggleSpeaker() { focused()?.let { it.speaker = !it.speaker; router.speaker(it.speaker); publish() } }
    internal fun toggleHold() { focused()?.let { if (stateOf(it.call) == Call.STATE_HOLDING) it.call.unhold() else it.call.hold() } }
    internal fun dtmf(c: Char) { focused()?.call?.let { it.playDtmfTone(c); it.stopDtmfTone() } }

    // ───────────────────────── helpers ─────────────────────────

    private fun showOngoing(s: Session) {
        notifications.notify(CallNotifications.ID_CALL, notifications.ongoing(s.label))
    }

    private fun updateScreeningNotification(s: Session, phase: String) {
        if (!s.aiActive || s.escalated) return
        notifications.notify(ScreeningForegroundService.NOTIFICATION_ID,
            notifications.screening(s.label, "CallionAI is talking to this caller · ${phase.lowercase()}"))
    }

    private fun startForegroundServiceCompat(label: String) {
        val i = Intent(this, ScreeningForegroundService::class.java).putExtra(ScreeningForegroundService.EXTRA_LABEL, label)
        runCatching { startForegroundService(i) }.onFailure { Log.w(TAG, "FGS start refused", it) }
    }

    private fun finishSession(s: Session, outcome: CallOutcome?) {
        val e = s.evaluated
        appScope.launch {
            runCatching {
                val id = s.recordId
                if (id != null) {
                    callLog.get(id)?.let { r ->
                        callLog.update(r.copy(outcome = outcome ?: r.outcome, durationMs = System.currentTimeMillis() - r.startedAt))
                    }
                } else if (e != null && outcome != null) {
                    coordinator.log(e, HandlingMode.DIALER_ROLE, outcome)
                }
            }
        }
    }

    private fun publish(summary: String? = null) {
        val s = focused() ?: run { callManager.publish(null); return }
        val st = when {
            s.escalated -> CallUiState.AI_ESCALATED
            s.aiActive -> CallUiState.AI_SCREENING
            else -> when (stateOf(s.call)) {
                Call.STATE_RINGING -> CallUiState.RINGING
                Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> CallUiState.DIALING
                Call.STATE_ACTIVE -> CallUiState.ACTIVE
                Call.STATE_HOLDING -> CallUiState.HOLDING
                else -> CallUiState.DISCONNECTED
            }
        }
        callManager.publish(CallUi(
            label = s.label, number = s.number, state = st,
            connectedAtMs = s.call.details.connectTimeMillis.takeIf { it > 0 },
            muted = s.muted, speaker = s.speaker,
            riskScore = s.evaluated?.verdict?.score, reason = s.evaluated?.verdict?.topReason,
            summary = summary ?: callManager.call.value?.summary, recordId = s.recordId,
        ))
    }

    @Suppress("DEPRECATION")
    private fun stateOf(call: Call): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) call.details.state else call.state

    private companion object { const val TAG = "AlterInCall" }
}
