package com.altercall.ai

import com.altercall.domain.RiskVerdict
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.domain.SignalSource

/**
 * The incoming-call pipeline, as pure decisions.
 *
 * The steps run one after another inside the call service, and each one either settles the call or hands it to the
 * next. Nothing waits in the background for a call: a step that settles a call means the later steps never run, and
 * the AI's voice model is only loaded by the last step and freed again as soon as that call no longer needs it.
 *
 *  1. Identify   Who is calling, against the mode the user picked (see the table). A caller who may ring directly rings
 *                at once: nothing is scored and nothing of the AI is loaded.
 *  2. Switch     With call screening off, every call rings. Only a number you blocked yourself is still declined.
 *  3. Rules      Your block list is declined. In Balanced, your allow list, your trusted series and TRAI 1600/1601
 *                service lines ring. Every other caller goes to the AI, together with their spam risk.
 *  4. Readiness  If the AI can't take the call right now (no microphone permission, battery saver, you're already on
 *                a call), the call rings instead ([withoutAi]). Screening fails open, never closed.
 *  5. Verify     The voice loads while the caller still hears ringing, then the AI answers and asks who is calling and
 *                why. What the caller says and their spam risk decide whether you are rung ([ConnectPolicy]).
 *
 * Who rings directly while screening is on (1.5.0):
 *
 *  | Caller                                  | Strict | Balanced | Contacts only |
 *  |-----------------------------------------|--------|----------|---------------|
 *  | Emergency service or its callback       | rings  | rings    | rings         |
 *  | Family member, caller ID not spoofed    | rings  | rings    | AI, unless also a contact |
 *  | Saved contact                           | AI     | rings    | rings         |
 *  | Allow list, trusted series, 1600 / 1601 | AI     | rings    | AI            |
 *  | Anyone else                             | AI     | AI       | AI            |
 *
 * Mode A (call-screening role only) can't talk to a caller, so it uses [identifyScreeningOnly] and
 * [routeScreeningOnly] instead: silencing a contact nobody answers would only lose the call.
 */
object CallPipeline {

    /** Who is calling, as far as step 1 can tell before anything is scored. */
    data class Caller(
        val isContact: Boolean = false,
        /** On the family list (Shield › Family safety), which includes the family guardians. */
        val isFamily: Boolean = false,
        /** The carrier checked this caller ID and it failed: someone may be pretending to be that number. */
        val spoofed: Boolean = false,
        /** An emergency number, or a call back from one. Never kept from the user. */
        val emergency: Boolean = false,
    ) {
        val verifiedFamily: Boolean get() = isFamily && !spoofed
    }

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
    const val FAMILY = "Family member"
    const val EMERGENCY = "Emergency service"
    const val STRICT_CONTACT = "Strict mode: only family rings directly"
    const val SCREENING_OFF = "Call screening is off"
    const val NOT_SCORED = "Couldn't score in time"
    const val UNKNOWN_CALLER = "Not in your contacts"

    /** Step 1. Null when who the caller is doesn't settle it: the next steps then score and route the call. */
    fun identify(who: Caller, mode: Sensitivity, screeningOn: Boolean): Step? = when {
        who.emergency -> Step(Route.RING, EMERGENCY)
        !screeningOn -> if (who.isContact) Step(Route.RING, CONTACT) else null
        who.verifiedFamily && mode != Sensitivity.CONTACTS_ONLY -> Step(Route.RING, FAMILY)
        who.isContact -> if (mode == Sensitivity.STRICT) Step(Route.VERIFY, STRICT_CONTACT) else Step(Route.RING, CONTACT)
        else -> null
    }

    /**
     * Steps 2 and 3 for a caller step 1 didn't settle, once the rules and the on-device model have scored them.
     * [verdict] is null when scoring didn't finish in time; the AI then takes the call without a risk score.
     * A high risk never declines a call here: it goes to the AI, which takes a voice note instead of connecting it.
     */
    fun route(verdict: RiskVerdict?, mode: Sensitivity, screeningOn: Boolean): Step = when {
        verdict != null && userBlocked(verdict) -> Step(Route.DECLINE, verdict.topReason)
        !screeningOn -> Step(Route.RING, SCREENING_OFF)
        verdict == null -> Step(Route.VERIFY, NOT_SCORED)
        mode == Sensitivity.BALANCED && trustedBy(verdict) != null -> Step(Route.RING, trustedBy(verdict)!!)
        verdict.decision == ScreeningDecision.ALLOW -> Step(Route.VERIFY, trustedBy(verdict) ?: UNKNOWN_CALLER)
        else -> Step(Route.VERIFY, verdict.topReason)
    }

    /** Step 4 said the AI can't take a call that [route] sent to it: near-certain spam is declined, anyone else rings. */
    fun withoutAi(verdict: RiskVerdict?, reason: String): Step =
        if (verdict?.decision == ScreeningDecision.BLOCK) Step(Route.DECLINE, verdict.topReason) else Step(Route.RING, reason)

    /** Mode A, step 1: contacts and family ring whatever the mode, because there is no AI to answer them. */
    fun identifyScreeningOnly(who: Caller): Step? = when {
        who.emergency -> Step(Route.RING, EMERGENCY)
        who.isContact -> Step(Route.RING, CONTACT)
        who.verifiedFamily -> Step(Route.RING, FAMILY)
        else -> null
    }

    /**
     * Mode A (Callion holds only the call-screening role): Android lets it allow, silence or reject a call but not
     * talk to the caller, so near-certain spam is declined, callers the risk engine flags are silenced, the rest ring.
     */
    fun routeScreeningOnly(verdict: RiskVerdict?, screeningOn: Boolean): Step = when {
        verdict == null -> Step(Route.RING, NOT_SCORED)
        userBlocked(verdict) -> Step(Route.DECLINE, verdict.topReason)
        !screeningOn -> Step(Route.RING, SCREENING_OFF)
        trustedBy(verdict) != null -> Step(Route.RING, trustedBy(verdict)!!)
        verdict.decision == ScreeningDecision.BLOCK -> Step(Route.DECLINE, verdict.topReason)
        verdict.decision == ScreeningDecision.SCREEN_WITH_AI -> Step(Route.SILENCE, verdict.topReason)
        else -> Step(Route.RING, verdict.topReason)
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

    /** Why this caller may ring without the AI in Balanced: your allow list or a trusted series, or a TRAI service line. */
    fun trustedBy(v: RiskVerdict): String? = v.contributions.firstOrNull {
        it.source == SignalSource.CONTACT || it.source == SignalSource.ALLOWLIST ||
            ((it.source == SignalSource.NUMBER_SERIES || it.source == SignalSource.PREFIX_RULE) && it.delta < 0)
    }?.reason
}
