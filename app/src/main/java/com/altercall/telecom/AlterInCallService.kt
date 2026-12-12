package com.altercall.telecom

import android.Manifest
import android.app.Notification
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import com.altercall.ai.IntentClassifier
import com.altercall.ai.OfflineStt
import com.altercall.ai.OfflineVoiceScreener
import com.altercall.ai.ScreeningCallControl
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.VoiceActivityDetector
import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.HandlingMode
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.di.ApplicationScope
import com.altercall.domain.NumberSeries
import com.altercall.domain.CallDirection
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
 *
 * Call lifecycle: onCallAdded → RINGING / DIALING → ACTIVE / HOLDING → DISCONNECTED → onCallRemoved.
 * Cleanup runs on whichever of STATE_DISCONNECTED and onCallRemoved comes first ([endSession],
 * idempotent): the callback is unregistered, async work for that call is cancelled and can no
 * longer post anything, the ringer stops, the call notification is replaced by the next live call's
 * or cancelled, the screening foreground service drops its notification (STOP_FOREGROUND_REMOVE),
 * and CallManager publishes the next call or null so InCallActivity finishes itself.
 * onDestroy repeats the global part in case Telecom unbinds without removing every call.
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
    @Inject lateinit var autoReplier: com.altercall.inbox.AutoReplier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val router by lazy { CallAudioRouter(this) }
    private val ringer by lazy { Ringer(this) }
    private val announcer by lazy { CallerAnnouncer(this, ringer) }
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var screener: OfflineVoiceScreener? = null
    private var liveJob: Job? = null

    private var nextKey = 1L

    /** Per-call bookkeeping. */
    private inner class Session(val call: Call) {
        /** Identifies this call in notification actions, so a stale button can't act on another call. */
        val key: Long = nextKey++
        /** Set once by [endSession]; every async path checks it before touching the call or the UI. */
        var ended = false
        var incomingJob: Job? = null
        /** The ID_CALL notification last posted for this call, re-posted if another call's ends. */
        var notification: Notification? = null
        var number: String? = CallLabels.number(call.details.handle?.schemeSpecificPart)
        val conference: Boolean get() = call.details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
        var label: String = CallLabels.label(call.details.handle?.scheme, number, null, conference)
        /** Added by Telecom as a conference or one of its participants, not placed or received by the user. */
        var conferencePart = false
        /** CNAP name when the caller isn't a contact. */
        var networkName: String? = null
        /** A saved contact (Scam Guard stays quiet for them unless told otherwise). */
        var known = false
        /** Lines under the name on the call screen: network name, number series, how they introduced themselves before. */
        var info: List<String> = emptyList()
        var evaluated: ScreeningCoordinator.Evaluated? = null
        var recordId: Long? = null
        var aiActive = false
        var escalated = false
        var muted = false
        var speaker = false
        var outcome: CallOutcome? = null
        val activeSignal = MutableStateFlow(false)
        /** Placed from a dialer (ours or another app via Telecom) rather than received. */
        var outgoing = false
        /** Reached STATE_ACTIVE at least once: answered (incoming) or connected (outgoing). */
        var everActive = false
        /** The user turned this call down (Decline, notification button, reply with a text). */
        var declinedByUser = false
        val addedAt = System.currentTimeMillis()
    }

    private val sessions = LinkedHashMap<Call, Session>()

    /** Call whose notification currently occupies ID_CALL. */
    private var shownKey: Long? = null

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            val s = sessions[call] ?: return
            if (state == Call.STATE_DISCONNECTED) { endSession(s, "disconnected"); return }
            if (state == Call.STATE_ACTIVE) { s.activeSignal.value = true; s.everActive = true }
            if (state == Call.STATE_ACTIVE && !s.aiActive && !s.escalated) {
                // Call waiting: the other call is still ringing, so only stop the tone if nothing else rings.
                if (live().none { it !== s && stateOf(it.call) == Call.STATE_RINGING }) stopRinging()
                if (s.call.parent == null) showOngoing(s)
            }
            publish()
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            val s = sessions[call] ?: return
            if (s.conference && s.label != CallLabels.CONFERENCE) { s.label = CallLabels.CONFERENCE; refreshCallNotification() }
            publish()
        }

        // Merging, splitting and conference membership change who is focused and what the screen offers.
        override fun onParentChanged(call: Call, parent: Call?) { refreshCallNotification(); publish() }
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) { refreshCallNotification(); publish() }
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = publish()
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
        if (stateOf(call) == Call.STATE_DISCONNECTED) { endSession(s, "added already disconnected"); return }
        if (stateOf(call) == Call.STATE_RINGING) s.incomingJob = handleIncoming(s) else {
            // A conference (or a participant Telecom adds to one) arrives here too: it isn't a call the user placed.
            s.conferencePart = s.conference || call.parent != null
            // Otherwise outgoing (placed via TelecomManager.placeCall from our Dialer): show the in-call UI.
            s.outgoing = !s.conferencePart
            val contact = coordinator.contactName(s.number)
            s.known = contact != null
            s.label = CallLabels.label(call.details.handle?.scheme, s.number, contact, s.conference)
            s.info = CallerInfo.lines(nameFromNetwork = false, series = NumberSeries.classify(s.number), introduction = null,
                helpline = if (contact == null) VerifiedDirectory.helplineFor(s.number) else null)
            if (s.conferencePart) refreshCallNotification() else {
                showOngoing(s)
                startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        publish()
    }

    override fun onCallRemoved(call: Call) {
        runCatching { call.unregisterCallback(callback) }
        val s = sessions[call]
        if (s != null) endSession(s, "removed")
        else if (sessions.isEmpty()) teardownAll() // already ended on DISCONNECTED: make sure nothing is left behind
    }

    /**
     * Idempotent per-call cleanup for STATE_DISCONNECTED and onCallRemoved (whichever comes first).
     * After this, nothing for this call can ring, post a notification, start the screening service
     * or show the in-call screen.
     */
    private fun endSession(s: Session, why: String) {
        sessions.remove(s.call)
        if (s.ended) return
        s.ended = true
        Log.i(TAG, "call ${s.key} ended ($why); ${sessions.size} other call(s)")
        runCatching { s.call.unregisterCallback(callback) }
        s.incomingJob?.cancel()
        val outcome = s.outcome ?: if (s.aiActive) CallOutcome.MISSED else null
        if (s.aiActive) {
            screener?.callerHungUp() // records the resolution; the screener then idles
            screener?.stop()
            liveJob?.cancel(); liveJob = null
        }
        s.aiActive = false; s.escalated = false
        finishSession(s, outcome)
        // Scam Guard keeps watching for a code for a few minutes after a talked-to call ends.
        if (s.everActive && !s.conferencePart) callManager.recordEnded(EndedCall(s.label, s.number, s.known, s.outgoing, System.currentTimeMillis()))

        if (sessions.isEmpty()) { teardownAll(); return }
        // Another call is still here (call waiting): keep its ringing / notification, drop ours.
        if (sessions.values.none { it.escalated || (stateOf(it.call) == Call.STATE_RINGING && !it.aiActive) }) stopRinging()
        if (sessions.values.none { it.aiActive }) stopScreeningService()
        if (shownKey == s.key || shownKey == null) refreshCallNotification()
        publish()
    }

    /**
     * No calls left: every call notification, the ringer, the foreground service and the UI state go.
     * The screener (and its per-call voice output) is released and dropped, so nothing from the last
     * call is still referenced. CallManager publishing null is the "idle" state: InCallActivity sees it
     * and calls finishAndRemoveTask().
     */
    private fun teardownAll() {
        stopRinging()
        screener?.let { runCatching { it.release() } }
        screener = null
        liveJob?.cancel(); liveJob = null
        shownKey = null
        notifications.cancel(CallNotifications.ID_CALL)
        stopScreeningService()
        callManager.publishLive(null)
        callManager.publish(null)
        // Android 15 can re-show a notification whose notify() raced the cancel above (a late
        // screener update, a binder call in flight). Sweep once more after things settle.
        mainHandler.removeCallbacks(sweep)
        mainHandler.postDelayed(sweep, 750)
    }

    private val sweep = Runnable {
        if (sessions.isEmpty()) {
            notifications.cancel(CallNotifications.ID_CALL)
            notifications.cancel(ScreeningForegroundService.NOTIFICATION_ID)
            if (ScreeningForegroundService.isRunning) ScreeningForegroundService.stop(this)
            if (callManager.call.value != null) callManager.publish(null)
        }
    }

    private fun stopRinging() { announcer.stop(); ringer.stop() }

    /** Rings with the user's Sounds and vibration / Flip to silence / announcement settings. */
    private fun startRinging(s: Session) = scope.launch {
        val st = settings.current()
        if (s.ended || stateOf(s.call) != Call.STATE_RINGING) return@launch
        if (onAnotherCall(s)) { ringer.startCallWaiting(); return@launch }
        ringer.start(vibrate = st.vibrateForCalls, flipToSilence = st.flipToSilence)
        if (announcer.shouldAnnounce(st.announce)) announcer.announce(s.label)
    }

    private fun stopScreeningService() {
        ScreeningForegroundService.stop(this)
        notifications.cancel(ScreeningForegroundService.NOTIFICATION_ID)
    }

    /** Re-posts the focused live call's last notification, an ongoing one for an answered call, or nothing. */
    private fun refreshCallNotification() {
        val f = focused()
        val n = f?.notification ?: f?.takeIf { stateOf(it.call) == Call.STATE_ACTIVE || stateOf(it.call) == Call.STATE_HOLDING }
            ?.let { notifications.ongoing(it.label, it.key) }
        if (f == null || n == null) { shownKey = null; notifications.cancel(CallNotifications.ID_CALL); return }
        postCallNotification(f, n)
    }

    private fun postCallNotification(s: Session, n: Notification) {
        if (s.ended) return
        s.notification = n
        shownKey = s.key
        notifications.notify(CallNotifications.ID_CALL, n)
    }

    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) router.onAvailableEndpoints(availableEndpoints)
    }

    override fun onDestroy() {
        // Telecom unbinding normally follows onCallRemoved for every call; if it ever doesn't, no
        // notification, ringer or "on call" screen may outlive the binding.
        sessions.values.toList().forEach { endSession(it, "service destroyed") }
        teardownAll()
        mainHandler.removeCallbacks(sweep)
        sweep.run()
        callManager.detach(this)
        screener?.release(); screener = null
        stopRinging()
        router.release()
        scope.cancel()
        super.onDestroy()
    }

    // ───────────────────────── incoming ─────────────────────────

    private fun handleIncoming(s: Session) = scope.launch {
        var name: String? = null
        val signals = mapper.map(s.call.details) { raw -> coordinator.contactName(raw).also { name = it } != null }
        s.known = name != null
        s.networkName = signals.networkName.takeIf { name == null }
        s.label = name ?: s.networkName ?: signals.e164 ?: if (signals.e164 == null && s.number.isNullOrBlank()) "Hidden number" else s.number!!
        val introduction = if (name == null) coordinator.lastIntroduction(signals.e164) else null
        s.info = CallerInfo.lines(nameFromNetwork = s.networkName != null, series = signals.series, introduction = introduction,
            helpline = if (name == null) VerifiedDirectory.helplineFor(s.number) else null)
        val evaluated = coordinator.cached(signals) ?: withTimeoutOrNull(2_500) { coordinator.evaluate(signals, name) }
        s.evaluated = evaluated
        // The caller may have hung up while we were scoring: never ring or answer a call that is gone.
        if (s.ended || stateOf(s.call) != Call.STATE_RINGING) return@launch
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
        if (s.ended) return
        s.outcome = CallOutcome.ALLOWED
        if (fallbackReason != null && s.evaluated?.verdict?.decision == ScreeningDecision.SCREEN_WITH_AI) s.outcome = CallOutcome.FAILED_OPEN
        val sub = s.evaluated?.let { e ->
            if (e.verdict.decision == ScreeningDecision.ALLOW) "Incoming call"
            else "⚠ ${(e.verdict.score * 100).toInt()}% risk · ${e.verdict.topReason}" + (fallbackReason?.let { " · $it" } ?: "")
        } ?: "Incoming call"
        postCallNotification(s, notifications.incoming(s.label, sub, escalated = false, callKey = s.key))
        if (stateOf(s.call) == Call.STATE_RINGING) startRinging(s)
        publish()
    }

    private fun startAiScreening(s: Session) = scope.launch {
        if (s.ended) return@launch
        s.aiActive = true
        val e = s.evaluated!!
        s.recordId = runCatching { coordinator.log(e, HandlingMode.DIALER_ROLE, CallOutcome.MISSED) }.getOrNull()
        if (s.ended) return@launch
        startForegroundServiceCompat(s.label, s.key)
        publish()

        s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        if (withTimeoutOrNull(5_000) { s.activeSignal.first { it } } == null) {
            if (!s.ended) failOpen(s, "Call didn't connect for screening")
            return@launch
        }
        if (s.ended) return@launch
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
            appScope.launch {
                // Settings › Call recording › Keep screening transcripts.
                if (!settings.current().keepTranscripts) return@launch
                runCatching { callLog.appendTurn(TranscriptTurnEntity(callId = id, speaker = speaker, text = text, atMs = System.currentTimeMillis(), intent = intent)) }
            }
        }
        override fun onResolved(resolution: ScreeningStateMachine.Resolution, lastIntent: IntentResult?) {
            s.outcome = when (resolution) {
                ScreeningStateMachine.Resolution.REJECTED_SPAM, ScreeningStateMachine.Resolution.REJECTED_DEAD_AIR -> CallOutcome.AI_REJECTED
                ScreeningStateMachine.Resolution.ESCALATED -> CallOutcome.AI_ESCALATED
                ScreeningStateMachine.Resolution.MESSAGE_TAKEN -> CallOutcome.MESSAGE_TAKEN
                ScreeningStateMachine.Resolution.USER_TOOK_OVER -> CallOutcome.USER_TOOK_OVER
                ScreeningStateMachine.Resolution.CALLER_HUNG_UP -> CallOutcome.MISSED
                ScreeningStateMachine.Resolution.FAILED_OPEN -> CallOutcome.FAILED_OPEN
                ScreeningStateMachine.Resolution.REPLIED -> CallOutcome.AI_REPLIED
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
        if (s.ended) return
        s.escalated = true
        router.apply(CallAudioRouter.AiPhase.AI_IDLE); s.muted = true
        if (s.call.details.can(Call.Details.CAPABILITY_HOLD)) s.call.hold()
        scope.launch { ringer.startEscalationAlert(settings.current().vibrateForCalls) }
        postCallNotification(s, notifications.incoming(s.label, "AI: $summary", escalated = true, callKey = s.key))
        // Default dialers are exempt from background-activity-start limits while bound; the
        // full-screen intent above covers the locked case.
        runCatching { startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        publish(summary)
    }

    private fun failOpen(s: Session, reason: String) {
        if (s.ended) return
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

    private fun live(): List<Session> = sessions.values.filter { !it.ended && stateOf(it.call) != Call.STATE_DISCONNECTED }

    /** Calls the user sees as calls: conference participants live inside their conference. */
    private fun topLevel(): List<Session> = live().filter { it.call.parent == null }

    private fun focused(): Session? {
        val l = topLevel()
        return l.firstOrNull { it.escalated } ?: l.firstOrNull { stateOf(it.call) == Call.STATE_RINGING }
            ?: l.firstOrNull { stateOf(it.call) == Call.STATE_ACTIVE } ?: l.firstOrNull()
    }

    internal val hasLiveCall get() = live().isNotEmpty()

    // Each returns false when there is no live call to act on, so the caller can clear a stale UI.
    internal fun answerFocused(): Boolean = focused()?.let { stopRinging(); it.call.answer(VideoProfile.STATE_AUDIO_ONLY); true } ?: false
    internal fun declineFocused(): Boolean = focused()?.let { decline(it, null); true } ?: false

    /** In-call screen › Message: decline and let Telecom text the caller one of the quick responses. */
    internal fun declineWithMessage(text: String): Boolean = focused()?.takeIf { stateOf(it.call) == Call.STATE_RINGING }
        ?.let { decline(it, text.trim().take(160).ifBlank { null }); true } ?: false

    private fun decline(s: Session, message: String?) {
        stopRinging()
        s.declinedByUser = true
        s.call.reject(message != null, message)
    }
    internal fun hangUpFocused(): Boolean = focused()?.let { it.call.disconnect(); true } ?: false

    /**
     * A notification button for the call [key]. Returns false if that call is gone (the button was
     * stale); the notification is then corrected here or, with no calls at all, by the receiver.
     */
    internal fun notificationAction(action: String, key: Long): Boolean {
        val s = live().firstOrNull { it.key == key }
        if (s == null) { refreshCallNotification(); return false }
        when (action) {
            CallActionReceiver.ACTION_ANSWER -> { stopRinging(); s.call.answer(VideoProfile.STATE_AUDIO_ONLY) }
            CallActionReceiver.ACTION_DECLINE -> decline(s, null)
            CallActionReceiver.ACTION_HANG_UP -> s.call.disconnect()
            CallActionReceiver.ACTION_TAKE_OVER -> takeOver(s)
            else -> return false
        }
        return true
    }

    /** "Take Over Call": stop TTS/STT, unhold, unmute, earpiece — the user now owns the audio. */
    internal fun takeOver(): Boolean = focused()?.let { takeOver(it); true } ?: false

    private fun takeOver(s: Session) {
        screener?.userTakeOver()
        stopRinging()
        s.aiActive = false; s.escalated = false
        if (stateOf(s.call) == Call.STATE_HOLDING) s.call.unhold()
        if (stateOf(s.call) == Call.STATE_RINGING) s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        router.apply(CallAudioRouter.AiPhase.HANDED_TO_USER)
        s.muted = false; s.speaker = false
        s.outcome = CallOutcome.USER_TOOK_OVER
        stopScreeningService()
        showOngoing(s)
        publish()
    }

    internal fun toggleMute() { focused()?.let { it.muted = !it.muted; router.setMuted(it.muted); publish() } }
    internal fun toggleSpeaker() { focused()?.let { it.speaker = !it.speaker; router.speaker(it.speaker); publish() } }
    internal fun toggleHold() { focused()?.let { if (stateOf(it.call) == Call.STATE_HOLDING) it.call.unhold() else it.call.hold() } }
    internal fun dtmf(c: Char) { focused()?.call?.let { it.playDtmfTone(c); it.stopDtmfTone() } }

    // ── several calls ──

    private fun onAnotherCall(s: Session) = topLevel().any {
        it !== s && stateOf(it.call).let { st -> st == Call.STATE_ACTIVE || st == Call.STATE_HOLDING || st == Call.STATE_DIALING || st == Call.STATE_CONNECTING }
    }

    /** Resume the held call; Android holds the active one. */
    internal fun swap(): Boolean = topLevel().firstOrNull { stateOf(it.call) == Call.STATE_HOLDING }?.let { it.call.unhold(); true } ?: false

    /** Merge the active call with the held one into a conference. */
    internal fun merge(): Boolean {
        val f = focused()?.takeIf { stateOf(it.call) == Call.STATE_ACTIVE } ?: return false
        val other = f.call.conferenceableCalls.firstOrNull()
        when {
            other != null -> f.call.conference(other)
            f.call.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) -> f.call.mergeConference()
            else -> return false
        }
        return true
    }

    internal fun answerWaiting(endCurrent: Boolean): Boolean {
        val ringing = topLevel().firstOrNull { stateOf(it.call) == Call.STATE_RINGING } ?: return false
        stopRinging()
        if (endCurrent) topLevel().filter { it !== ringing && stateOf(it.call) == Call.STATE_ACTIVE }.forEach { it.call.disconnect() }
        ringing.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        return true
    }

    private fun participant(key: Long): Session? = live().firstOrNull { it.key == key && it.call.parent != null }
    internal fun separate(key: Long): Boolean = participant(key)?.let { it.call.splitFromConference(); true } ?: false
    internal fun endParticipant(key: Long): Boolean = participant(key)?.let { it.call.disconnect(); true } ?: false

    @Suppress("DEPRECATION")
    private fun simHandles(s: Session): List<PhoneAccountHandle> =
        if (stateOf(s.call) != Call.STATE_SELECT_PHONE_ACCOUNT) emptyList()
        else s.call.details.intentExtras?.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS).orEmpty()

    private fun simChoices(s: Session): List<SimChoice> {
        val tm = getSystemService(TelecomManager::class.java)
        return simHandles(s).mapIndexed { i, h ->
            val name = runCatching { tm?.getPhoneAccount(h)?.label?.toString() }.getOrNull()?.trim().orEmpty()
            SimChoice(h.id, if (name.isEmpty()) "SIM ${i + 1}" else "SIM ${i + 1} · $name")
        }
    }

    /** Dual-SIM "Ask every time": place the waiting call from the SIM the user picked. */
    internal fun selectSim(id: String): Boolean {
        val s = topLevel().firstOrNull { stateOf(it.call) == Call.STATE_SELECT_PHONE_ACCOUNT } ?: return false
        val h = simHandles(s).firstOrNull { it.id == id } ?: return false
        s.call.phoneAccountSelected(h, false)
        return true
    }

    private fun line(s: Session) = MultiCall.Line(
        key = s.key, label = s.label,
        state = when (stateOf(s.call)) {
            Call.STATE_RINGING -> MultiCall.State.RINGING
            Call.STATE_SELECT_PHONE_ACCOUNT -> MultiCall.State.SELECT_SIM
            Call.STATE_ACTIVE -> MultiCall.State.ACTIVE
            Call.STATE_HOLDING -> MultiCall.State.HOLDING
            else -> MultiCall.State.DIALING
        },
        parentKey = s.call.parent?.let { p -> sessions[p]?.key },
        conference = s.conference,
        canHold = s.call.details.can(Call.Details.CAPABILITY_HOLD),
        canMerge = s.call.conferenceableCalls.isNotEmpty() || s.call.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE),
        canSeparate = s.call.details.can(Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE),
        canDisconnect = s.call.details.can(Call.Details.CAPABILITY_DISCONNECT_FROM_CONFERENCE),
        aiBusy = s.aiActive || s.escalated,
    )

    // ───────────────────────── helpers ─────────────────────────

    private fun showOngoing(s: Session) {
        postCallNotification(s, notifications.ongoing(s.label, s.key))
    }

    /** Only while the screening service is up: a late screener update must never re-post it after the call. */
    private fun updateScreeningNotification(s: Session, phase: String) {
        if (s.ended || !s.aiActive || s.escalated || !ScreeningForegroundService.isRunning) return
        notifications.notify(ScreeningForegroundService.NOTIFICATION_ID,
            notifications.screening(s.label, "Callion is talking to this caller · ${phase.lowercase()}", s.key))
    }

    private fun startForegroundServiceCompat(label: String, key: Long) {
        ScreeningForegroundService.start(this, label, key)
    }

    /**
     * Writes the call to Callion's own encrypted history: AI-screened calls update the row made when
     * screening began; rung, blocked and outgoing calls are logged now that they're over.
     * A call that rang and was never answered becomes Missed, or Declined if the user turned it down.
     */
    private fun finishSession(s: Session, outcome: CallOutcome?) {
        val e = s.evaluated
        val now = System.currentTimeMillis()
        val connectedAt = s.call.details.connectTimeMillis.takeIf { it > 0 }
        val talked = if (s.everActive && connectedAt != null) (now - connectedAt).coerceAtLeast(0) else 0L
        val cause = runCatching { s.call.details.disconnectCause?.code }.getOrNull()
        val final = when {
            s.outgoing -> CallOutcome.ALLOWED
            outcome == CallOutcome.ALLOWED || outcome == CallOutcome.FAILED_OPEN -> when {
                s.everActive -> outcome
                s.declinedByUser || cause == DisconnectCause.REJECTED -> CallOutcome.DECLINED
                else -> CallOutcome.MISSED
            }
            else -> outcome
        }
        appScope.launch {
            runCatching {
                val id = s.recordId
                when {
                    // Each person in a conference is logged as their own call; the conference itself isn't a call.
                    s.conferencePart -> Unit
                    id != null -> callLog.get(id)?.let { r ->
                        callLog.update(r.copy(outcome = final ?: r.outcome, durationMs = if (talked > 0) talked else now - r.startedAt))
                    }
                    s.outgoing -> callLog.insert(outgoingRecord(s, talked))
                    e != null && final != null -> coordinator.log(e, HandlingMode.DIALER_ROLE, final, durationMs = talked)
                    final != null -> callLog.insert(unscoredRecord(s, final, talked))
                }
            }.onFailure { Log.w(TAG, "couldn't log call ${s.key}", it) }
            // 1.1.0 auto-reply ("I'm driving…"): only for calls that were allowed to ring, not screened or blocked ones.
            if (final == CallOutcome.MISSED && !s.outgoing && !s.conferencePart) {
                autoReplier.onMissedCall(s.number, risky = e != null && e.verdict.decision != ScreeningDecision.ALLOW)
            }
        }
    }

    private fun outgoingRecord(s: Session, talked: Long) = CallRecordEntity(
        e164 = s.number?.let(coordinator::normalize) ?: s.number,
        // Voicemail and conference calls have no number of their own: keep their label so the history row has a name.
        displayName = coordinator.contactName(s.number) ?: s.label.takeIf { it == CallLabels.VOICEMAIL || it == CallLabels.CONFERENCE },
        startedAt = s.addedAt, durationMs = talked, mode = HandlingMode.DIALER_ROLE,
        decision = ScreeningDecision.ALLOW, outcome = CallOutcome.ALLOWED, riskScore = 0.0, modelScore = null,
        topReason = if (s.everActive) "Outgoing call" else "Outgoing call · not answered",
        verification = "NOT_VERIFIED", presentation = "ALLOWED", direction = CallDirection.OUTGOING,
    )

    /** Rang before it could be scored (2.5 s budget): still belongs in the call history. */
    private fun unscoredRecord(s: Session, outcome: CallOutcome, talked: Long) = CallRecordEntity(
        e164 = s.number?.let(coordinator::normalize) ?: s.number, displayName = coordinator.contactName(s.number),
        networkName = s.networkName,
        startedAt = s.addedAt, durationMs = talked, mode = HandlingMode.DIALER_ROLE,
        decision = ScreeningDecision.ALLOW, outcome = outcome, riskScore = 0.0, modelScore = null,
        topReason = "Not scored in time", verification = "NOT_VERIFIED", presentation = "ALLOWED",
    )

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
            info = s.info,
            multi = MultiCall.plan(live().map(::line), s.key),
            sims = simChoices(s),
            known = s.known, outgoing = s.outgoing,
        ))
    }

    @Suppress("DEPRECATION")
    private fun stateOf(call: Call): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) call.details.state else call.state

    private companion object { const val TAG = "AlterInCall" }
}
