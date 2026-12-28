package com.altercall.telecom

import android.Manifest
import android.app.Notification
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.DisconnectCause
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.util.Log
import com.altercall.ai.CallPipeline
import com.altercall.ai.IntentPredictor
import com.altercall.ai.IntentClassifier
import com.altercall.ai.IntentPrediction
import com.altercall.ai.OfflineStt
import com.altercall.ai.OfflineVoiceScreener
import com.altercall.ai.ScreeningCallControl
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.VoiceActivityDetector
import com.altercall.ai.voicenote.RecordedNote
import com.altercall.ai.guard.VerifiedDirectory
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
import com.altercall.domain.RiskVerdict
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Speaker
import com.altercall.presentation.call.InCallActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Mode B — ROLE_DIALER InCallService (we are the phone UI).
 *
 * For calls [CallPipeline] sends to the AI: answer silently, run the offline
 * conversation, then reject / escalate / take a voice note. Every failure path converges on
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
    @Inject lateinit var copilot: PostCallCopilot
    @Inject lateinit var voiceNotes: VoiceNoteKeeper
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
        /** Copilot: what an unknown caller is probably calling about, before anyone speaks. */
        var predicted: IntentPrediction? = null
        /** In-call More › Note. [saveNote] writes it to the call's row while it is being typed. */
        var note: String? = null
        var noteJob: Job? = null
        @Volatile var noteSave = NoteSave.IDLE
        /** Creating the row for a note and writing the finished call must not both insert one. */
        val rowLock = Mutex()
        /** The AI has talked to this caller, whether or not it still is. */
        var aiHandled = false
        /** The AI asked for a voice note, so what follows the call depends on whether one was left. */
        @Volatile var voiceNoteAsked = false
        @Volatile var voiceNoteLeft = false
        /** Runs while the user is being rung for a caller the AI connected. */
        var answerTimer: Job? = null
        /** The AI loaded the voice for this call (balanced by [releaseAi]). */
        var voiceHeld = false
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
        // 1.2.0: nothing is pre-loaded here. A contact's call never needs the AI; for an unknown caller the
        // pipeline's last step loads the voice while the phone is still ringing (see startAiScreening).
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
        s.answerTimer?.cancel()
        val outcome = s.outcome ?: if (s.aiActive) CallOutcome.MISSED else null
        if (s.aiActive) {
            screener?.callerHungUp() // records the resolution; the screener then idles
            screener?.stop()
            liveJob?.cancel(); liveJob = null
        }
        releaseAi(s)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { router.onAvailableEndpoints(availableEndpoints); publish() }
    }

    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { router.onEndpoint(callEndpoint); publish() }
    }

    @Deprecated("Superseded by onCallEndpointChanged on API 34+, still the only signal before it")
    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        audioState ?: return
        router.onAudioState(audioState)
        publish()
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

    /**
     * The incoming-call pipeline (see [CallPipeline]): each step runs only if the one before didn't settle the call.
     * Steps 1–4 are cheap lookups; step 5 (the AI) runs only for a caller they send to it and loads its voice on the spot.
     */
    private fun handleIncoming(s: Session) = scope.launch {
        // Step 1 · Identify. Whoever may ring directly in this mode rings now: no scoring, no model, no AI.
        var name: String? = null
        val signals = mapper.map(s.call.details) { raw -> coordinator.contactName(raw).also { name = it } != null }
        s.known = name != null
        s.networkName = signals.networkName.takeIf { name == null }
        s.label = name ?: s.networkName ?: signals.e164 ?: if (signals.e164 == null && s.number.isNullOrBlank()) "Hidden number" else s.number!!
        val st = settings.current()
        val known = CallPipeline.identify(coordinator.caller(signals, st.sensitivity), st.sensitivity, st.screeningOn)
        if (known != null) {
            s.evaluated = coordinator.identified(signals, name, known)
            s.info = CallerInfo.lines(nameFromNetwork = s.networkName != null, series = signals.series, introduction = null, helpline = null)
            if (s.ended || stateOf(s.call) != Call.STATE_RINGING) return@launch
            Log.i(TAG, "call ${s.key}: ${known.route} (${known.reason})")
            if (known.route == CallPipeline.Route.VERIFY) verify(s) else ringNormally(s, null)
            return@launch
        }
        val introduction = coordinator.lastIntroduction(signals.e164)
        s.info = CallerInfo.lines(nameFromNetwork = s.networkName != null, series = signals.series, introduction = introduction,
            helpline = VerifiedDirectory.helplineFor(s.number))
        // The intent badge reads texts and earlier calls; it runs alongside scoring so it adds no wait.
        val predicting = async { coordinator.predictIntent(signals) }

        // Steps 2–3 · Switch and rules: the risk engine's verdict, routed by the global screening switch.
        val raw = coordinator.cached(signals) ?: withTimeoutOrNull(2_500) { coordinator.evaluate(signals, null) }
        s.predicted = IntentPredictor.badge(predicting.await(), raw?.verdict?.score)
        val step = CallPipeline.route(raw?.verdict, st.sensitivity, st.screeningOn)
        s.evaluated = raw?.routed(step) ?: coordinator.unscored(signals).takeIf { step.route == CallPipeline.Route.VERIFY }
        // The caller may have hung up while we were scoring: never ring or answer a call that is gone.
        if (s.ended || stateOf(s.call) != Call.STATE_RINGING) return@launch
        Log.i(TAG, "call ${s.key}: ${step.route} (${step.reason})")

        when (step.route) {
            CallPipeline.Route.DECLINE -> declineBlocked(s)
            CallPipeline.Route.VERIFY -> verify(s, raw?.verdict)
            CallPipeline.Route.RING, CallPipeline.Route.SILENCE ->
                ringNormally(s, step.reason.takeIf { raw == null })
        }
    }

    /**
     * Step 4 · Readiness, then the AI. If the AI can't take the call, near-certain spam is declined and everyone else
     * rings (fail open). [verdict] is the risk engine's own, before routing.
     */
    private fun verify(s: Session, verdict: RiskVerdict? = null) {
        val reason = cannotScreenReason()
        if (reason == null) { startAiScreening(s); return }
        val step = CallPipeline.withoutAi(verdict, reason)
        if (step.route == CallPipeline.Route.DECLINE) { s.evaluated = s.evaluated?.routed(step); declineBlocked(s) } else ringNormally(s, reason)
    }

    private fun declineBlocked(s: Session) {
        s.outcome = CallOutcome.BLOCKED
        s.call.reject(false, null)
    }

    /** Pipeline step 4: any missing precondition means passive logging and normal ringing. */
    private fun cannotScreenReason(): String? = CallPipeline.cannotVerify(
        micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        batterySaver = getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
        onAnotherCall = sessions.values.any { stateOf(it.call) == Call.STATE_ACTIVE || stateOf(it.call) == Call.STATE_HOLDING },
    )

    private fun ringNormally(s: Session, fallbackReason: String?) {
        if (s.ended) return
        s.outcome = CallOutcome.ALLOWED
        if (fallbackReason != null && s.evaluated?.verdict?.decision == ScreeningDecision.SCREEN_WITH_AI) s.outcome = CallOutcome.FAILED_OPEN
        val sub = CallLabels.ringingSubtitle(
            riskScore = s.evaluated?.verdict?.score, reason = s.evaluated?.verdict?.topReason,
            verifyWanted = s.evaluated?.verdict?.decision == ScreeningDecision.SCREEN_WITH_AI, fallbackReason = fallbackReason,
            predicted = s.predicted?.label,
        )
        postCallNotification(s, notifications.incoming(s.label, sub, escalated = false, callKey = s.key))
        if (stateOf(s.call) == Call.STATE_RINGING) startRinging(s)
        publish()
    }

    /**
     * Pipeline step 5 · Verify. Runs only for a caller the AI was given and can take now. The voice is loaded here, while
     * the caller still hears ringing, and given back by [releaseAi] as soon as the AI is done with this call.
     */
    private fun startAiScreening(s: Session) = scope.launch {
        if (s.ended) return@launch
        s.aiActive = true; s.aiHandled = true
        val e = s.evaluated!!
        s.recordId = runCatching { coordinator.log(e, HandlingMode.DIALER_ROLE, CallOutcome.MISSED) }.getOrNull()
        if (s.ended) return@launch
        startForegroundServiceCompat(s.label, s.key)
        publish()

        // 5a · Load the voice. Not ready in time → the AI starts with the system voice; the call never waits longer.
        s.voiceHeld = true
        val neural = voices.loadForCall(VOICE_LOAD_BUDGET_MS)
        Log.i(TAG, "call ${s.key}: voice ${if (neural) "loaded" else "not ready, system voice"}")
        if (s.ended) return@launch
        if (stateOf(s.call) != Call.STATE_RINGING) { releaseAi(s); return@launch }

        // 5b · Answer and talk.
        s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        if (withTimeoutOrNull(5_000) { s.activeSignal.first { it } } == null) {
            if (!s.ended) failOpen(s, "Call didn't connect for screening")
            return@launch
        }
        if (s.ended) return@launch
        router.prepareForAi()
        s.muted = true; s.speaker = true

        val st = settings.current()
        // The voice was loaded (or given up on) before answering, so don't wait for it again here.
        val sc = OfflineVoiceScreener(voices.create(neuralWaitMs = 300), OfflineStt(this@AlterInCallService),
            VoiceActivityDetector(), classifier, scope)
        screener = sc
        liveJob?.cancel()
        liveJob = scope.launch { sc.state.collect { callManager.publishLive(it); updateScreeningNotification(s, it.phase.name) } }
        sc.start(
            ScreeningStateMachine.Script(userName = st.userName, greeting = st.greeting),
            st.sensitivity,
            control(s),
            rules = st.receptionist,
            risk = e.verdict.score,
            contactName = s.label.takeIf { s.known },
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
                ScreeningStateMachine.Resolution.CALLER_HUNG_UP, ScreeningStateMachine.Resolution.NO_MESSAGE -> CallOutcome.MISSED
                ScreeningStateMachine.Resolution.FAILED_OPEN -> CallOutcome.FAILED_OPEN
                ScreeningStateMachine.Resolution.REPLIED -> CallOutcome.AI_REPLIED
            }
            // The AI has finished with this call (took a voice note, hung up): free its voice now. After connecting a
            // caller it stays ready, because it takes a voice note if you don't pick up; answering frees it.
            if (resolution != ScreeningStateMachine.Resolution.ESCALATED) mainHandler.post { releaseAi(s) }
            val id = s.recordId ?: return
            val outcome = s.outcome!!
            val summary = screener?.state?.value?.summary
            appScope.launch {
                runCatching {
                    callLog.finish(id) { r ->
                        r.copy(outcome = outcome, intent = lastIntent?.intent, intentConfidence = lastIntent?.confidence,
                            callerStatedName = lastIntent?.extractedName, summary = summary)
                    }
                }
            }
        }

        override fun onRecordingVoiceNote() { s.voiceNoteAsked = true }

        override fun onVoiceNote(note: RecordedNote) {
            val id = s.recordId ?: return
            s.voiceNoteLeft = true
            // The app scope outlives the call: most callers hang up right after speaking.
            appScope.launch { voiceNotes.keep(id, note); settings.setCallerAudioBlocked(false) }
        }

        override fun onCallerAudioBlocked() { appScope.launch { settings.setCallerAudioBlocked(true) } }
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
        s.answerTimer?.cancel()
        s.answerTimer = scope.launch { delay(ANSWER_WAIT_MS); nobodyAnswered(s) }
    }

    /** You were rung for a caller the AI connected and didn't pick up: the AI goes back to them and takes a voice note. */
    private suspend fun nobodyAnswered(s: Session) {
        val sc = screener
        // Only a caller the AI really talked to. If the AI had failed, it can't take a voice note either: keep ringing.
        if (s.ended || !s.escalated || sc == null || sc.state.value.resolution != ScreeningStateMachine.Resolution.ESCALATED) return
        stopRinging()
        s.escalated = false; s.outcome = null
        shownKey = null; s.notification = null
        notifications.cancel(CallNotifications.ID_CALL)
        if (stateOf(s.call) == Call.STATE_HOLDING) {
            s.call.unhold()
            withTimeoutOrNull(3_000) { while (stateOf(s.call) == Call.STATE_HOLDING) delay(50) }
        }
        if (s.ended || !s.aiActive) return
        publish()
        sc.userDidNotAnswer()
    }

    private fun failOpen(s: Session, reason: String) {
        if (s.ended) return
        Log.w(TAG, "fail-open: $reason")
        screener?.stop()
        mainHandler.post { releaseAi(s) }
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

    /**
     * 1.3.0 · Call screen › Say for me: while the assistant is still talking to the caller, it says [text] for the user
     * and, when [endCall] is set, hangs up after it. False once the user is ringing or has taken over.
     */
    internal fun sayForMe(text: String, endCall: Boolean): Boolean {
        val s = focused()?.takeIf { it.aiActive && !it.escalated && !it.ended } ?: return false
        val line = text.trim().take(com.altercall.ai.receptionist.ReceptionistRules.MAX_REPLY).ifBlank { return false }
        val sc = screener ?: return false
        sc.reply(line, endCall)
        return true
    }

    /** "Take Over Call": stop TTS/STT, unhold, unmute, earpiece — the user now owns the audio. */
    internal fun takeOver(): Boolean = focused()?.let { takeOver(it); true } ?: false

    private fun takeOver(s: Session) {
        screener?.userTakeOver()
        stopRinging()
        s.answerTimer?.cancel()
        s.aiActive = false; s.escalated = false
        if (stateOf(s.call) == Call.STATE_HOLDING) s.call.unhold()
        if (stateOf(s.call) == Call.STATE_RINGING) s.call.answer(VideoProfile.STATE_AUDIO_ONLY)
        router.apply(CallAudioRouter.AiPhase.HANDED_TO_USER)
        s.muted = false; s.speaker = false
        s.outcome = CallOutcome.USER_TOOK_OVER
        stopScreeningService()
        mainHandler.post { releaseAi(s) }
        showOngoing(s)
        publish()
    }

    /**
     * The AI step is over for [s]: release the screener (system TTS, recogniser) and hand the neural voice back, which
     * unloads it unless another screened call still uses it. Idempotent.
     */
    private fun releaseAi(s: Session) {
        if (!s.voiceHeld) return
        s.voiceHeld = false
        if (sessions.values.none { it !== s && it.aiActive && !it.escalated }) screener?.let { runCatching { it.release() } }
        voices.releaseAfterCall()
    }

    internal fun toggleMute() { focused()?.let { it.muted = !it.muted; router.setMuted(it.muted); publish() } }
    internal fun toggleSpeaker() {
        focused()?.let { val on = router.routes.current != AudioRoute.SPEAKER; it.speaker = on; router.speaker(on); publish() }
    }

    /** Call screen › Bluetooth: move the call to the headset or car kit, or back to the phone. */
    internal fun toggleBluetooth() {
        focused()?.let { val on = router.routes.current != AudioRoute.BLUETOOTH; if (on) it.speaker = false; router.bluetooth(on); publish() }
    }

    /**
     * Call screen › More › Note. Saved to this call's history row as it is typed, so nothing can lose it. [key] is the
     * call the note was opened for: another call may have taken over the screen between a letter and this.
     */
    internal fun setNote(key: Long, text: String) {
        val s = sessions.values.firstOrNull { it.key == key } ?: return
        val note = text.trim().take(NOTE_MAX).ifBlank { null }
        if (note == s.note) return
        s.note = note
        s.noteSave = NoteSave.SAVING
        s.noteJob?.cancel()
        s.noteJob = appScope.launch {
            delay(NOTE_SAVE_MS) // one write per pause in typing, not one per letter
            s.noteSave = runCatching { saveNote(s) }.fold({ NoteSave.SAVED }) {
                if (it is CancellationException) throw it
                Log.w(TAG, "couldn't save the note yet", it) // tried again with the next letter and when the call ends
                NoteSave.FAILED
            }
            scope.launch { publish() }
        }
        publish()
    }

    /** Writes the note now. A call that isn't in the history yet (it is still going on) gets its row here. */
    private suspend fun saveNote(s: Session) = withContext(NonCancellable) { // a row half created would be created twice
        s.rowLock.withLock {
            val id = s.recordId
            when {
                id != null -> callLog.edit(id) { it.copy(note = s.note) }
                s.note != null && !s.ended -> s.recordId = newRecord(s, CallOutcome.ALLOWED, 0)
            }
        }
    }

    /** A conference isn't a call in the history, but the people in it are: its note goes to the first of them. */
    private fun noteOwner(s: Session): Session =
        if (!s.conferencePart) s else live().firstOrNull { it.call.parent === s.call && !it.conferencePart } ?: s

    /** The history row of a call the AI didn't handle. Null when there is nothing to log it from. */
    private suspend fun newRecord(s: Session, outcome: CallOutcome?, talked: Long): Long? {
        val e = s.evaluated
        return when {
            s.outgoing || s.conferencePart -> callLog.insert(outgoingRecord(s, talked).copy(note = s.note))
            e != null && outcome != null -> coordinator.log(e, HandlingMode.DIALER_ROLE, outcome, durationMs = talked, note = s.note)
            outcome != null -> callLog.insert(unscoredRecord(s, outcome, talked).copy(note = s.note))
            else -> null
        }
    }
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
                s.noteJob?.cancel()
                val written: Long? = s.rowLock.withLock {
                    val id = s.recordId
                    when {
                        // Each person in a conference is logged as their own call; the conference itself isn't a call.
                        s.conferencePart && id == null -> null
                        id != null -> id.also {
                            callLog.finish(id) { r ->
                                r.copy(outcome = final ?: r.outcome, durationMs = if (talked > 0 || !s.aiHandled) talked else now - r.startedAt, note = s.note,
                                    topReason = if (s.outgoing) outgoingRecord(s, talked).topReason else r.topReason)
                            }
                        }
                        else -> newRecord(s, final, talked)
                    }
                }
                // Copilot: a summary and action items for a call you took notes on or that the AI talked to. A caller's
                // voice note has its own notification, so that call doesn't get a second one.
                if (s.voiceNoteAsked && !s.voiceNoteLeft) delay(500) // the recording ends a moment after the call does
                if (written != null && (s.note != null || s.aiHandled) && !s.voiceNoteLeft) copilot.afterCall(written, s.label.takeIf { s.known })
            }.onFailure { Log.w(TAG, "couldn't log call ${s.key}", it) }
            // 1.1.0 auto-reply ("I'm driving…"): not for blocked or suspicious callers. Since 1.2.0 every unknown
            // caller is routed to the AI, so the risk score (not the routing) says who is suspicious.
            if (final == CallOutcome.MISSED && !s.outgoing && !s.conferencePart) {
                autoReplier.onMissedCall(s.number, risky = e != null &&
                    (e.verdict.decision == ScreeningDecision.BLOCK || e.verdict.score >= CallLabels.RISK_WORTH_SHOWING))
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
            audio = router.routes,
            predicted = s.predicted?.label, predictedWhy = s.predicted?.why,
            note = noteOwner(s).note, noteKey = noteOwner(s).key, noteSave = noteOwner(s).noteSave,
        ))
    }

    @Suppress("DEPRECATION")
    private fun stateOf(call: Call): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) call.details.state else call.state

    private companion object {
        const val TAG = "AlterInCall"
        const val NOTE_MAX = 2_000
        const val NOTE_SAVE_MS = 300L
        /** How long you are rung for a caller the AI connected before it takes a voice note instead. */
        const val ANSWER_WAIT_MS = 30_000L
        /** Step 5a: how long the caller may hear ringing while the voice loads. Kokoro loads in ≈1–3 s. */
        const val VOICE_LOAD_BUDGET_MS = 3_500L
    }
}
