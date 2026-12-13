package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.Sensitivity
import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.ai.receptionist.RuleAction
import com.altercall.ai.receptionist.TimeWaster

/**
 * Deterministic screening dialogue. Pure: (state, event) -> (state, actions).
 * The Android side (OfflineVoiceScreener) executes actions (TTS, STT, telecom) and feeds
 * back events. Keeping this pure lets us exhaustively unit-test the conversation and makes
 * the on-call behaviour reproducible from a logged event trace.
 */
class ScreeningStateMachine(
    private val classifier: IntentClassifier,
    private val script: Script,
    private val sensitivity: Sensitivity,
    /** 1.3.0: what to do with confident delivery, appointment, family, sales and scam callers. */
    private val rules: ReceptionistRules = ReceptionistRules.DEFAULT,
) {
    data class Script(
        val userName: String,
        val greeting: String = DEFAULT_GREETING,
        val probe: String = "Could you clarify which company or person you're calling from?",
        val rejectMessage: String = "This number does not accept unsolicited calls. Goodbye.",
        val escalateMessage: String = "Thank you. Please hold while I connect you.",
        val takeMessagePrompt: String = "They're unavailable right now. Please leave a short message after this and I'll pass it on.",
        val messageThanks: String = "Thank you, your message has been recorded. Goodbye.",
    ) {
        fun renderedGreeting() = greeting.replace("[User Name]", userName).replace("{name}", userName)

        companion object {
            const val DEFAULT_GREETING =
                "Hi, you've reached the AI call assistant for [User Name]. Please state your name and the reason for your call."
        }
    }

    sealed interface State {
        data object Idle : State
        data object Greeting : State
        data class Listening(val probed: Boolean, val heard: String) : State
        data class Probing(val heard: String) : State
        data object TakingMessage : State
        data object Closing : State
        /** 1.3.0 time-waster: keeping a scammer talking; [turn] lines said so far. */
        data class KeepingBusy(val turn: Int) : State
        data class Resolved(val resolution: Resolution) : State
    }

    sealed interface Event {
        data object Start : Event
        data object SpeechDone : Event
        /** Final transcript for the listening window ("" if STT produced nothing but VAD heard speech). */
        data class Heard(val transcript: String, val vadDetectedSpeech: Boolean) : Event
        /** No voice activity for the dead-air window (6 s). */
        data object DeadAir : Event
        data object UserTakeOver : Event
        data object CallerHungUp : Event
        data class EngineFailure(val reason: String) : Event
        /** 1.3.0: the user tapped a reply for the assistant to say. [endCall] hangs up after it. */
        data class UserReply(val text: String, val endCall: Boolean) : Event
    }

    sealed interface Action {
        data class Speak(val text: String) : Action
        data class Listen(val maxMs: Long, val deadAirMs: Long) : Action
        data object StopAudio : Action
        data class Classified(val result: IntentResult) : Action
        data class EscalateToUser(val result: IntentResult, val summary: String) : Action
        data object Disconnect : Action
        /** Abort AI handling, ring the user normally. Never drop the call. */
        data class FailOpen(val reason: String) : Action
    }

    /** REPLIED (1.3.0): the assistant said a receptionist rule's or the user's reply and ended the call. */
    enum class Resolution { REJECTED_SPAM, REJECTED_DEAD_AIR, ESCALATED, MESSAGE_TAKEN, USER_TOOK_OVER, CALLER_HUNG_UP, FAILED_OPEN, REPLIED }

    var state: State = State.Idle
        private set
    var lastIntent: IntentResult? = null
        private set
    private var pendingResolution: Resolution? = null

    fun on(event: Event): List<Action> {
        val (next, actions) = transition(state, event)
        state = next
        return actions
    }

    private fun transition(s: State, e: Event): Pair<State, List<Action>> {
        // Global events valid in any non-terminal state.
        if (s !is State.Resolved) {
            when (e) {
                Event.UserTakeOver -> return State.Resolved(Resolution.USER_TOOK_OVER) to listOf(Action.StopAudio)
                Event.CallerHungUp -> return State.Resolved(Resolution.CALLER_HUNG_UP) to listOf(Action.StopAudio)
                is Event.EngineFailure -> return State.Resolved(Resolution.FAILED_OPEN) to
                    listOf(Action.StopAudio, Action.FailOpen(e.reason))
                is Event.UserReply -> if (s != State.Idle && s != State.Closing && e.text.isNotBlank()) {
                    val heard = when (s) { is State.Listening -> s.heard; is State.Probing -> s.heard; else -> "" }
                    return if (e.endCall) {
                        pendingResolution = Resolution.REPLIED
                        State.Closing to listOf(Action.StopAudio, Action.Speak(e.text))
                    } else State.Probing(heard) to listOf(Action.StopAudio, Action.Speak(e.text))
                }
                else -> Unit
            }
        }
        return when (s) {
            State.Idle -> when (e) {
                Event.Start -> State.Greeting to listOf(Action.Speak(script.renderedGreeting()))
                else -> s to emptyList()
            }
            State.Greeting -> when (e) {
                Event.SpeechDone -> State.Listening(probed = false, heard = "") to listOf(listen())
                else -> s to emptyList()
            }
            is State.Probing -> when (e) {
                Event.SpeechDone -> State.Listening(probed = true, heard = s.heard) to listOf(listen())
                else -> s to emptyList()
            }
            is State.Listening -> when (e) {
                Event.DeadAir -> close(Resolution.REJECTED_DEAD_AIR, script.rejectMessage)
                is Event.Heard -> onHeard(s, e)
                else -> s to emptyList()
            }
            State.TakingMessage -> when (e) {
                Event.SpeechDone -> s to listOf(Action.Listen(MESSAGE_MAX_MS, DEAD_AIR_MS))
                is Event.Heard, Event.DeadAir -> close(Resolution.MESSAGE_TAKEN, script.messageThanks)
                else -> s to emptyList()
            }
            is State.KeepingBusy -> when (e) {
                Event.SpeechDone -> s to listOf(Action.Listen(TimeWaster.LISTEN_MS, TimeWaster.LISTEN_MS))
                is Event.Heard, Event.DeadAir ->
                    if (s.turn >= TimeWaster.MAX_TURNS) close(Resolution.REJECTED_SPAM, TimeWaster.GOODBYE)
                    else State.KeepingBusy(s.turn + 1) to listOf(Action.Speak(TimeWaster.line(s.turn)))
                else -> s to emptyList()
            }
            State.Closing -> when (e) {
                Event.SpeechDone -> State.Resolved(pendingResolution ?: Resolution.REJECTED_SPAM) to listOf(Action.Disconnect)
                else -> s to emptyList()
            }
            is State.Resolved -> s to emptyList()
        }
    }

    private fun onHeard(s: State.Listening, e: Event.Heard): Pair<State, List<Action>> {
        val combined = (s.heard + " " + e.transcript).trim()
        if (combined.isBlank() && !e.vadDetectedSpeech) return close(Resolution.REJECTED_DEAD_AIR, script.rejectMessage)

        val result = classifier.classify(combined).let {
            // VAD heard a human but STT gave nothing (no offline language pack): unknown, not silence.
            if (it.intent == CallerIntent.SILENCE && e.vadDetectedSpeech) it.copy(intent = CallerIntent.UNKNOWN, confidence = 0.0) else it
        }
        lastIntent = result
        val classified = Action.Classified(result)

        return when (result.intent) {
            CallerIntent.SCAM_URGENCY, CallerIntent.TELEMARKETING ->
                if (result.confidence >= REJECT_CONFIDENCE) apply(rules.actionFor(result.intent), result, combined, classified)
                else ambiguous(s, combined, result, classified)
            CallerIntent.DELIVERY, CallerIntent.BANK_VERIFIED, CallerIntent.PERSONAL ->
                if (result.confidence >= ESCALATE_CONFIDENCE) apply(rules.actionFor(result.intent), result, combined, classified)
                else ambiguous(s, combined, result, classified)
            CallerIntent.SILENCE -> close(Resolution.REJECTED_DEAD_AIR, script.rejectMessage, classified)
            CallerIntent.UNKNOWN -> ambiguous(s, combined, result, classified)
        }
    }

    /** A receptionist rule for a confident result. Spam and scams default to declining, real callers to ringing. */
    private fun apply(rule: RuleAction?, r: IntentResult, heard: String, classified: Action): Pair<State, List<Action>> {
        val spam = r.intent == CallerIntent.SCAM_URGENCY || r.intent == CallerIntent.TELEMARKETING
        return when (val action = rule ?: if (spam) RuleAction.Decline else RuleAction.Ring) {
            RuleAction.Ring -> escalate(r, heard, classified)
            RuleAction.TakeMessage -> State.TakingMessage to listOf(classified, Action.Speak(script.takeMessagePrompt))
            is RuleAction.ReplyAndEnd -> close(Resolution.REPLIED, action.text, classified)
            RuleAction.Decline -> close(Resolution.REJECTED_SPAM, script.rejectMessage, classified)
            RuleAction.KeepBusy -> State.KeepingBusy(1) to listOf(classified, Action.Speak(TimeWaster.line(0)))
        }
    }

    private fun ambiguous(s: State.Listening, heard: String, r: IntentResult, classified: Action): Pair<State, List<Action>> =
        if (!s.probed) {
            // Keep what we heard so the probe answer is classified together with the first utterance.
            State.Probing(heard) to listOf(classified, Action.Speak(script.probe))
        } else when (sensitivity) {
            // A human who answered twice but stayed vague: Strict takes a message, others ring the user.
            Sensitivity.STRICT -> State.TakingMessage to listOf(classified, Action.Speak(script.takeMessagePrompt))
            else -> escalate(r, heard, classified)
        }

    private fun escalate(r: IntentResult, heard: String, classified: Action): Pair<State, List<Action>> =
        State.Resolved(Resolution.ESCALATED) to listOf(
            classified,
            Action.Speak(script.escalateMessage),
            Action.EscalateToUser(r, summarize(r, heard)),
        )

    private fun close(res: Resolution, text: String, vararg pre: Action): Pair<State, List<Action>> {
        pendingResolution = res
        return State.Closing to (pre.toList() + Action.Speak(text))
    }

    private fun listen() = Action.Listen(LISTEN_MAX_MS, DEAD_AIR_MS)

    fun summarize(r: IntentResult, heard: String): String {
        val who = r.extractedName ?: "Unknown caller"
        val why = when (r.intent) {
            CallerIntent.DELIVERY -> "Delivery"
            CallerIntent.BANK_VERIFIED -> "Bank / institution"
            CallerIntent.PERSONAL -> "Personal"
            CallerIntent.TELEMARKETING -> "Sales"
            CallerIntent.SCAM_URGENCY -> "Possible scam"
            CallerIntent.SILENCE -> "Silent"
            CallerIntent.UNKNOWN -> "Unclear purpose"
        }
        val quote = heard.take(140).let { if (heard.length > 140) "$it…" else it }
        return "$who · $why — \"$quote\""
    }

    companion object {
        const val LISTEN_MAX_MS = 10_000L
        const val DEAD_AIR_MS = 6_000L
        const val MESSAGE_MAX_MS = 20_000L
        const val REJECT_CONFIDENCE = 0.55
        const val ESCALATE_CONFIDENCE = 0.45
    }
}
