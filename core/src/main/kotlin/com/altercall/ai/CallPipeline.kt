package com.altercall.ai

import com.altercall.domain.RiskVerdict
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.SignalSource

/**
 * The incoming-call pipeline (1.2.0), as pure decisions.
 *
 * The steps run one after another inside the call service, and each one either settles the call or hands it to the
 * next. Nothing waits in the background for a call: a step that settles a call means the later steps never run, and
 * the AI's voice model is only loaded by the last step and freed again as soon as that call no longer needs it.
 *
 *  1. Identify   A saved contact rings at once. Nothing is scored and nothing of the AI is loaded.
 *  2. Switch     With call screening off, every call rings. Only a number you blocked yourself is still declined.
 *  3. Rules      Your block list and near-certain spam are declined. Your allow list, your trusted series and
 *                TRAI 1600/1601 service lines ring. Every other caller goes to the AI.
 *  4. Readiness  If the AI can't take the call right now (no microphone permission, battery saver, you're already on
 *                a call), the call rings instead. Screening fails open, never closed.
 *  5. Verify     The voice loads while the caller still hears ringing, then the AI answers, asks who is calling and
 *                why, and rings you, takes a message or hangs up. The voice is freed when the AI is done.
 *
 * Mode A (call-screening role only, no conversation possible) uses [routeScreeningOnly] instead of steps 3 to 5.
 */
object CallPipeline {

    enum class Route {
        /** Ring the user now. */
        RING,
        /** Reject without ringing. */
        DECLINE,
        /** Answer silently and let the AI verify the caller first (Mode B). */
        VERIFY,
        /** Ring silently with a notification (Mode A can't talk to the caller). */
        SILENCE,
    }

    data class Step(val route: Route, val reason: String) {
        /** What the call history and the Shield counters record for this route. */
        val decision: ScreeningDecision get() = when (route) {
            Route.RING -> ScreeningDecision.ALLOW
            Route.DECLINE -> ScreeningDecision.BLOCK
            Route.VERIFY, Route.SILENCE -> ScreeningDecision.SCREEN_WITH_AI
        }
    }

    const val CONTACT = "Saved contact"
    const val SCREENING_OFF = "Call screening is off"
    const val NOT_SCORED = "Couldn't score in time"
    const val UNKNOWN_CALLER = "Not in your contacts"

    /** Step 1. Null when the caller isn't a saved contact and the next step decides. */
    fun identify(isContact: Boolean): Step? = if (isContact) Step(Route.RING, CONTACT) else null

    /**
     * Steps 2 and 3, once the rules and the on-device model have scored the caller.
     * [verdict] is null when scoring didn't finish in time: the call then rings (fail open).
     */
    fun route(verdict: RiskVerdict?, screeningOn: Boolean): Step = when {
        verdict == null -> Step(Route.RING, NOT_SCORED)
        userBlocked(verdict) -> Step(Route.DECLINE, verdict.topReason)
        !screeningOn -> Step(Route.RING, SCREENING_OFF)
        trustedBy(verdict) != null -> Step(Route.RING, trustedBy(verdict)!!)
        verdict.decision == ScreeningDecision.BLOCK -> Step(Route.DECLINE, verdict.topReason)
        verdict.decision == ScreeningDecision.SCREEN_WITH_AI -> Step(Route.VERIFY, verdict.topReason)
        else -> Step(Route.VERIFY, UNKNOWN_CALLER)
    }

    /**
     * Mode A (Callion holds only the call-screening role): Android lets it allow, silence or reject a call but not
     * talk to the caller, so only the callers the risk engine flags are silenced; the rest ring as before.
     */
    fun routeScreeningOnly(verdict: RiskVerdict?, screeningOn: Boolean): Step {
        val step = route(verdict, screeningOn)
        if (step.route != Route.VERIFY) return step
        return if (verdict?.decision == ScreeningDecision.SCREEN_WITH_AI) Step(Route.SILENCE, step.reason)
        else Step(Route.RING, verdict?.topReason ?: UNKNOWN_CALLER)
    }

    /** Step 4: why the AI can't take this call right now, or null when it can. The first missing condition wins. */
    fun cannotVerify(micGranted: Boolean, batterySaver: Boolean, onAnotherCall: Boolean): String? = when {
        !micGranted -> "Microphone permission missing"
        batterySaver -> "Battery saver on"
        // Never auto-answer a waiting call: answering would put the user's own call on hold.
        onAnotherCall -> "You're on another call"
        else -> null
    }

    /** A number or series the user blocked. These stay blocked even with call screening off. */
    fun userBlocked(v: RiskVerdict): Boolean = v.decision == ScreeningDecision.BLOCK && v.contributions.any {
        (it.source == SignalSource.BLOCKLIST || it.source == SignalSource.PREFIX_RULE) && it.delta > 0
    }

    /** Why this caller may ring without the AI: your allow list or a trusted series, or a TRAI service line. */
    fun trustedBy(v: RiskVerdict): String? = v.contributions.firstOrNull {
        it.source == SignalSource.CONTACT || it.source == SignalSource.ALLOWLIST ||
            ((it.source == SignalSource.NUMBER_SERIES || it.source == SignalSource.PREFIX_RULE) && it.delta < 0)
    }?.reason
}
