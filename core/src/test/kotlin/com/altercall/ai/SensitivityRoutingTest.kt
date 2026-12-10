package com.altercall.ai

import com.altercall.domain.CallDirection
import com.altercall.domain.CallSignals
import com.altercall.domain.Presentation
import com.altercall.domain.RuleSnapshot
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.ScreeningDecision.ALLOW
import com.altercall.domain.ScreeningDecision.BLOCK
import com.altercall.domain.ScreeningDecision.SCREEN_WITH_AI
import com.altercall.domain.ScreeningRule
import com.altercall.domain.Sensitivity
import com.altercall.domain.SpamModel
import com.altercall.domain.VerificationStatus
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * The routing table behind Shield › Sensitivity, for every kind of caller. Both screening paths
 * use this verdict: CallScreeningService (Mode A: BLOCK rejects, SCREEN silences the ring) and
 * AlterInCallService (Mode B: BLOCK rejects, SCREEN is answered by the AI, ALLOW rings).
 */
class SensitivityRoutingTest {

    private val now = 1_700_000_000_000L
    private val rules = RuleSnapshot.of(listOf(
        ScreeningRule(type = RuleType.ALLOW, pattern = "+919800000001"),
        ScreeningRule(type = RuleType.BLOCK, pattern = "+919800000002"),
        ScreeningRule(type = RuleType.PREFIX_BLOCK, pattern = "+91140"),
    ))

    private enum class Caller(val e164: String?, val contact: Boolean = false, val presentation: Presentation = Presentation.ALLOWED,
                              val verification: VerificationStatus = VerificationStatus.NOT_VERIFIED, val model: Double? = null) {
        CONTACT("+919811111111", contact = true, model = 0.99),
        ALLOWLISTED("+919800000001", model = 0.99),
        BLOCKLISTED("+919800000002", model = 0.01),
        BLOCKED_SERIES("+911401234567", model = 0.01),
        UNKNOWN_CLEAN("+919822222222", verification = VerificationStatus.PASSED, model = 0.05),
        UNKNOWN_PLAIN("+919833333333"),
        HIDDEN(null, presentation = Presentation.RESTRICTED, model = 0.05),
        SPOOFED_SPAMMER("+919844444444", verification = VerificationStatus.FAILED, model = 0.97),
    }

    private val expected = mapOf(
        Caller.CONTACT to listOf(ALLOW, ALLOW, ALLOW),
        Caller.ALLOWLISTED to listOf(ALLOW, ALLOW, ALLOW),
        Caller.BLOCKLISTED to listOf(BLOCK, BLOCK, BLOCK),
        Caller.BLOCKED_SERIES to listOf(BLOCK, BLOCK, BLOCK),
        // Strict ("anything that looks even slightly risky"): a carrier-verified number the model rates
        // 5% rings; an unknown number with no evidence either way (27% base rate) is screened.
        // Balanced lets both ring. Contacts only screens both.
        Caller.UNKNOWN_CLEAN to listOf(ALLOW, ALLOW, SCREEN_WITH_AI),
        Caller.UNKNOWN_PLAIN to listOf(SCREEN_WITH_AI, ALLOW, SCREEN_WITH_AI),
        Caller.HIDDEN to listOf(SCREEN_WITH_AI, SCREEN_WITH_AI, SCREEN_WITH_AI),
        Caller.SPOOFED_SPAMMER to listOf(BLOCK, BLOCK, BLOCK),
    )

    @Test fun `every caller routes as the sensitivity mode promises`() {
        val modes = listOf(Sensitivity.STRICT, Sensitivity.BALANCED, Sensitivity.CONTACTS_ONLY)
        for ((caller, decisions) in expected) for ((i, mode) in modes.withIndex()) {
            val engine = SpamRiskEngine(caller.model?.let { m -> SpamModel { m } }, BurstDetector(), clock = { now })
            val v = engine.evaluate(
                CallSignals(caller.e164, caller.e164, caller.presentation, caller.verification, CallDirection.INCOMING, caller.contact, now),
                rules, SpamRiskEngine.Config(mode, "91", localHour = 14),
            )
            assertWithMessage("$caller in $mode (score ${"%.2f".format(v.score)}, ${v.topReason})")
                .that(v.decision).isEqualTo(decisions[i])
        }
    }
}
