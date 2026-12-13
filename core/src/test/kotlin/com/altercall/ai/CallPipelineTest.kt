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
 * 1.2.0 sequential screening: contacts ring at once, every other caller is verified by the AI first, a global switch
 * lets every call ring, and only the user's own block list survives that switch.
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
                              val verification: VerificationStatus = VerificationStatus.NOT_VERIFIED, val model: Double? = null) {
        CONTACT("+919811111111", contact = true, model = 0.99),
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

    @Test fun `contacts ring at once, before any scoring`() {
        assertThat(CallPipeline.identify(isContact = true)).isEqualTo(CallPipeline.Step(RING, CallPipeline.CONTACT))
        assertThat(CallPipeline.identify(isContact = false)).isNull()
    }

    @Test fun `with screening on, every unknown caller is verified by the AI first`() {
        val expected = mapOf(
            Caller.CONTACT to RING,
            Caller.ALLOWLISTED to RING,
            Caller.TRUSTED_SERIES to RING,
            Caller.SERVICE_LINE_1600 to RING, // TRAI: never filtered
            Caller.BLOCKLISTED to DECLINE,
            Caller.BLOCKED_SERIES to DECLINE,
            Caller.UNKNOWN_CLEAN to VERIFY,   // rang directly before 1.2.0 (Balanced)
            Caller.UNKNOWN_PLAIN to VERIFY,
            Caller.HIDDEN to VERIFY,
            Caller.SPOOFED_SPAMMER to DECLINE, // near-certain spam doesn't reach the AI
        )
        for (s in Sensitivity.entries) for ((caller, route) in expected) {
            val step = CallPipeline.route(verdict(caller, s), screeningOn = true)
            assertWithMessage("$caller in $s (${step.reason})").that(step.route).isEqualTo(route)
        }
    }

    @Test fun `with screening off, calls connect directly except numbers you blocked`() {
        for (caller in Caller.entries) {
            val step = CallPipeline.route(verdict(caller), screeningOn = false)
            val expected = if (caller == Caller.BLOCKLISTED || caller == Caller.BLOCKED_SERIES) DECLINE else RING
            assertWithMessage("$caller (${step.reason})").that(step.route).isEqualTo(expected)
        }
        assertThat(CallPipeline.route(verdict(Caller.SPOOFED_SPAMMER), screeningOn = false).reason).isEqualTo(CallPipeline.SCREENING_OFF)
    }

    @Test fun `a caller that couldn't be scored in time rings`() {
        assertThat(CallPipeline.route(null, screeningOn = true)).isEqualTo(CallPipeline.Step(RING, CallPipeline.NOT_SCORED))
    }

    @Test fun `routes record the decision the history and Shield count`() {
        assertThat(CallPipeline.route(verdict(Caller.UNKNOWN_CLEAN), true).decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
        assertThat(CallPipeline.route(verdict(Caller.BLOCKLISTED), true).decision).isEqualTo(ScreeningDecision.BLOCK)
        assertThat(CallPipeline.route(verdict(Caller.SPOOFED_SPAMMER), false).decision).isEqualTo(ScreeningDecision.ALLOW)
    }

    @Test fun `screening-role-only mode silences flagged callers and lets plain unknown callers ring`() {
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.UNKNOWN_CLEAN), true).route).isEqualTo(RING)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.HIDDEN), true).route).isEqualTo(SILENCE)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.BLOCKLISTED), true).route).isEqualTo(DECLINE)
        assertThat(CallPipeline.routeScreeningOnly(verdict(Caller.HIDDEN), false).route).isEqualTo(RING)
    }

    @Test fun `the AI step fails open with the first missing condition`() {
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = false, onAnotherCall = false)).isNull()
        assertThat(CallPipeline.cannotVerify(micGranted = false, batterySaver = true, onAnotherCall = true)).isEqualTo("Microphone permission missing")
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = true, onAnotherCall = true)).isEqualTo("Battery saver on")
        assertThat(CallPipeline.cannotVerify(micGranted = true, batterySaver = false, onAnotherCall = true)).isEqualTo("You're on another call")
    }
}
