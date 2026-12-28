package com.altercall.ai

import com.altercall.ai.CallPipeline.Route.DECLINE
import com.altercall.ai.CallPipeline.Route.RING
import com.altercall.ai.CallPipeline.Route.SILENCE
import com.altercall.ai.CallPipeline.Route.VERIFY
import com.altercall.domain.CallDirection
import com.altercall.domain.CallSignals
import com.altercall.domain.Presentation
import com.altercall.domain.RuleSnapshot
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.ScreeningRule
import com.altercall.domain.Sensitivity
import com.altercall.domain.SpamModel
import com.altercall.domain.VerificationStatus
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * Who rings directly and who the AI answers, for every kind of caller in every mode (1.5.0). A global switch lets every
 * call ring, and only the user's own block list survives that switch.
 */
class CallPipelineTest {

    private val now = 1_700_000_000_000L
    private val rules = RuleSnapshot.of(listOf(
        ScreeningRule(type = RuleType.ALLOW, pattern = "+919800000001"),
        ScreeningRule(type = RuleType.BLOCK, pattern = "+919800000002"),
        ScreeningRule(type = RuleType.PREFIX_BLOCK, pattern = "+91140"),
        ScreeningRule(type = RuleType.PREFIX_ALLOW, pattern = "+9180"),
    ))

    private enum class Caller(val raw: String?, val contact: Boolean = false, val presentation: Presentation = Presentation.ALLOWED,
                              val verification: VerificationStatus = VerificationStatus.NOT_VERIFIED, val model: Double? = null,
                              val family: Boolean = false, val emergency: Boolean = false) {
        CONTACT("+919811111111", contact = true, model = 0.99),
        FAMILY_CONTACT("+919811111112", contact = true, family = true),
        FAMILY_NOT_SAVED("+919811111113", family = true),
        SPOOFED_FAMILY("+919811111114", family = true, verification = VerificationStatus.FAILED),
        SPOOFED_FAMILY_CONTACT("+919811111115", contact = true, family = true, verification = VerificationStatus.FAILED),
        EMERGENCY("112", emergency = true),
        ALLOWLISTED("+919800000001", model = 0.99),
        TRUSTED_SERIES("+918022222222", model = 0.2),
        SERVICE_LINE_1600("1600123456", model = 0.9),
        BLOCKLISTED("+919800000002", model = 0.01),
        BLOCKED_SERIES("+911401234567", model = 0.01),
        UNKNOWN_CLEAN("+919822222222", verification = VerificationStatus.PASSED, model = 0.05),
        UNKNOWN_PLAIN("+919833333333"),
        HIDDEN(null, presentation = Presentation.RESTRICTED, model = 0.05),
        SPOOFED_SPAMMER("+919844444444", verification = VerificationStatus.FAILED, model = 0.97),
    }

    private fun verdict(c: Caller, sensitivity: Sensitivity = Sensitivity.BALANCED) =
        SpamRiskEngine(c.model?.let { m -> SpamModel { m } }, BurstDetector(), clock = { now }).evaluate(
            CallSignals(c.raw, c.raw?.takeIf { it.startsWith("+") }, c.presentation, c.verification, CallDirection.INCOMING, c.contact, now),
            rules, SpamRiskEngine.Config(sensitivity, "91", localHour = 14),
        )

    private fun who(c: Caller) = CallPipeline.Caller(c.contact, c.family, c.verification == VerificationStatus.FAILED, c.emergency)

    /** Both steps, the way AlterInCallService and AlterCallScreeningService run them. */
    private fun modeB(c: Caller, s: Sensitivity, on: Boolean = true) =
        CallPipeline.identify(who(c), s, on) ?: CallPipeline.route(verdict(c, s), s, on)

    @Test fun `each mode lets exactly its own callers ring and sends the rest to the AI`() {
        //                                              Strict   Balanced Contacts only
        val expected = mapOf(
            Caller.EMERGENCY to              listOf(RING,    RING,    RING),
            Caller.FAMILY_CONTACT to         listOf(RING,    RING,    RING),
            Caller.FAMILY_NOT_SAVED to       listOf(RING,    RING,    VERIFY),
            Caller.SPOOFED_FAMILY to         listOf(VERIFY,  VERIFY,  VERIFY),
            Caller.SPOOFED_FAMILY_CONTACT to listOf(VERIFY,  RING,    RING),
            Caller.CONTACT to                listOf(VERIFY,  RING,    RING),
            Caller.ALLOWLISTED to            listOf(VERIFY,  RING,    VERIFY),
            Caller.TRUSTED_SERIES to         listOf(VERIFY,  RING,    VERIFY),
            Caller.SERVICE_LINE_1600 to      listOf(VERIFY,  RING,    VERIFY),
            Caller.BLOCKLISTED to            listOf(DECLINE, DECLINE, DECLINE),
            Caller.BLOCKED_SERIES to         listOf(DECLINE, DECLINE, DECLINE),
            Caller.UNKNOWN_CLEAN to          listOf(VERIFY,  VERIFY,  VERIFY),
            Caller.UNKNOWN_PLAIN to          listOf(VERIFY,  VERIFY,  VERIFY),
            Caller.HIDDEN to                 listOf(VERIFY,  VERIFY,  VERIFY),
            // Near-certain spam is answered too, but never connected (ConnectPolicyTest).
            Caller.SPOOFED_SPAMMER to        listOf(VERIFY,  VERIFY,  VERIFY),
        )
        assertThat(expected.keys).containsExactlyElementsIn(Caller.entries)
        val modes = listOf(Sensitivity.STRICT, Sensitivity.BALANCED, Sensitivity.CONTACTS_ONLY)
        for ((caller, routes) in expected) modes.forEachIndexed { i, mode ->
            val step = modeB(caller, mode)
            assertWithMessage("$caller in $mode (${step.reason})").that(step.route).isEqualTo(routes[i])
        }
    }

    @Test fun `a caller who rings directly is never scored`() {
        for ((c, mode) in listOf(Caller.CONTACT to Sensitivity.BALANCED, Caller.CONTACT to Sensitivity.CONTACTS_ONLY, Caller.FAMILY_NOT_SAVED to Sensitivity.STRICT)) {
            assertThat(CallPipeline.identify(who(c), mode, screeningOn = true)?.route).isEqualTo(RING)
        }
        assertThat(CallPipeline.identify(who(Caller.UNKNOWN_PLAIN), Sensitivity.BALANCED, screeningOn = true)).isNull()
    }

    @Test fun `when the AI can't take the call, near-certain spam is declined and everyone else rings`() {
        assertThat(CallPipeline.withoutAi(verdict(Caller.SPOOFED_SPAMMER), "Battery saver on").route).isEqualTo(DECLINE)
        assertThat(CallPipeline.withoutAi(verdict(Caller.UNKNOWN_PLAIN), "Battery saver on")).isEqualTo(CallPipeline.Step(RING, "Battery saver on"))
        assertThat(CallPipeline.withoutAi(null, "Battery saver on").route).isEqualTo(RING)
    }

    @Test fun `with screening off, calls connect directly except numbers you blocked`() {
        for (caller in Caller.entries) {
          for (mode in Sensitivity.entries) {
            val step = modeB(caller, mode, on = false)
            val expected = if (caller == Caller.BLOCKLISTED || caller == Caller.BLOCKED_SERIES) DECLINE else RING
            assertWithMessage("$caller in $mode (${step.reason})").that(step.route).isEqualTo(expected)
          }
        }
        assertThat(CallPipeline.route(verdict(Caller.SPOOFED_SPAMMER), Sensitivity.BALANCED, screeningOn = false).reason).isEqualTo(CallPipeline.SCREENING_OFF)
    }

    @Test fun `a caller that couldn't be scored in time still goes to the AI`() {
        for (mode in Sensitivity.entries) {
            assertThat(CallPipeline.route(null, mode, screeningOn = true)).isEqualTo(CallPipeline.Step(VERIFY, CallPipeline.NOT_SCORED))
            assertThat(CallPipeline.route(null, mode, screeningOn = false).route).isEqualTo(RING)
        }
        assertThat(CallPipeline.routeScreeningOnly(null, screeningOn = true)).isEqualTo(CallPipeline.Step(RING, CallPipeline.NOT_SCORED))
    }

    @Test fun `routes record the decision the history and Shield count`() {
        val b = Sensitivity.BALANCED
        assertThat(CallPipeline.route(verdict(Caller.UNKNOWN_CLEAN), b, true).decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
        assertThat(CallPipeline.route(verdict(Caller.BLOCKLISTED), b, true).decision).isEqualTo(ScreeningDecision.BLOCK)
        assertThat(CallPipeline.route(verdict(Caller.SPOOFED_SPAMMER), b, false).decision).isEqualTo(ScreeningDecision.ALLOW)
    }

    @Test fun `screening-role-only mode silences flagged callers and lets plain unknown callers ring`() {
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.UNKNOWN_CLEAN), true).route).isEqualTo(RING)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.HIDDEN), true).route).isEqualTo(SILENCE)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.BLOCKLISTED), true).route).isEqualTo(DECLINE)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.HIDDEN), false).route).isEqualTo(RING)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.SPOOFED_SPAMMER), true).route).isEqualTo(DECLINE)
        // There is no AI to answer a contact here, so silencing one would only lose the call.
        assertThat(CallPipeline.identifyScreeningOnly(who(Caller.CONTACT))?.route).isEqualTo(RING)
        assertThat(CallPipeline.identifyScreeningOnly(who(Caller.FAMILY_NOT_SAVED))?.route).isEqualTo(RING)
        assertThat(CallPipeline.identifyScreeningOnly(who(Caller.SPOOFED_FAMILY))).isNull()
    }

    @Test fun `the AI step fails open with the first missing condition`() {
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = false, onAnotherCall = false)).isNull()
        assertThat(CallPipeline.cannotVerify(micGranted = false, batterySaver = true, onAnotherCall = true)).isEqualTo("Microphone permission missing")
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = true, onAnotherCall = true)).isEqualTo("Battery saver on")
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = false, onAnotherCall = true)).isEqualTo("You're on another call")
    }
}
