package com.altercall.ai

import com.altercall.domain.CallDirection
import com.altercall.domain.CallSignals
import com.altercall.domain.Presentation
import com.altercall.domain.RuleSnapshot
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.ScreeningRule
import com.altercall.domain.Sensitivity
import com.altercall.domain.SignalSource
import com.altercall.domain.SpamModel
import com.altercall.domain.VerificationStatus
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SpamRiskEngineTest {

    private val cfg = SpamRiskEngine.Config(Sensitivity.BALANCED, "91", localHour = 14)
    private val noRules = RuleSnapshot.of(emptyList())
    private var now = 1_700_000_000_000L

    private fun signals(
        e164: String? = "+919876543210",
        presentation: Presentation = Presentation.ALLOWED,
        verification: VerificationStatus = VerificationStatus.NOT_VERIFIED,
        contact: Boolean = false,
        at: Long = now,
    ) = CallSignals(e164, e164, presentation, verification, CallDirection.INCOMING, contact, at)

    private fun engine(model: SpamModel? = null) = SpamRiskEngine(model, BurstDetector(), clock = { now })

    @Test fun `contact is always allowed even if blocklisted`() {
        val rules = RuleSnapshot.of(listOf(ScreeningRule(type = RuleType.BLOCK, pattern = "+919876543210")))
        val v = engine { 0.99 }.evaluate(signals(contact = true), rules, cfg)
        assertThat(v.decision).isEqualTo(ScreeningDecision.ALLOW)
        assertThat(v.contributions.single().source).isEqualTo(SignalSource.CONTACT)
    }

    @Test fun `exact allowlist beats model`() {
        val rules = RuleSnapshot.of(listOf(ScreeningRule(type = RuleType.ALLOW, pattern = "+919876543210")))
        assertThat(engine { 0.99 }.evaluate(signals(), rules, cfg).decision).isEqualTo(ScreeningDecision.ALLOW)
    }

    @Test fun `exact blocklist blocks`() {
        val rules = RuleSnapshot.of(listOf(ScreeningRule(type = RuleType.BLOCK, pattern = "+919876543210")))
        val v = engine().evaluate(signals(), rules, cfg)
        assertThat(v.decision).isEqualTo(ScreeningDecision.BLOCK)
        assertThat(v.score).isEqualTo(1.0)
    }

    @Test fun `1600 service lines ring through every rule, model and sensitivity`() {
        // TRAI: 1600-series service and transactional calls must not be tagged, blocked or filtered.
        val rules = RuleSnapshot.of(listOf(ScreeningRule(type = RuleType.PREFIX_BLOCK, pattern = "+91160")))
        for (sensitivity in Sensitivity.entries) {
            val v = engine { 0.99 }.evaluate(signals("+911600123456"), rules, cfg.copy(sensitivity = sensitivity))
            assertThat(v.decision).isEqualTo(ScreeningDecision.ALLOW)
            assertThat(v.contributions.single().source).isEqualTo(SignalSource.NUMBER_SERIES)
        }
    }

    @Test fun `blocking one exact 1600 number is still the user's choice`() {
        val rules = RuleSnapshot.of(listOf(ScreeningRule(type = RuleType.BLOCK, pattern = "+911600123456")))
        assertThat(engine().evaluate(signals("+911600123456"), rules, cfg).decision).isEqualTo(ScreeningDecision.BLOCK)
    }

    @Test fun `140 promotional series raises the risk`() {
        val plain = engine().evaluate(signals("+919876543210"), noRules, cfg).score
        val promo = engine().evaluate(signals("+911401234567"), noRules, cfg)
        assertThat(promo.score).isGreaterThan(plain)
        assertThat(promo.contributions.map { it.source }).contains(SignalSource.NUMBER_SERIES)
    }

    @Test fun `prefix block uses longest match and longer allow prefix overrides`() {
        val rules = RuleSnapshot.of(listOf(
            ScreeningRule(type = RuleType.PREFIX_BLOCK, pattern = "+91140"),
            ScreeningRule(type = RuleType.PREFIX_ALLOW, pattern = "+911406"),
        ))
        assertThat(engine().evaluate(signals("+911401234567"), rules, cfg).decision).isEqualTo(ScreeningDecision.BLOCK)
        assertThat(engine().evaluate(signals("+911406234567"), rules, cfg).decision).isNotEqualTo(ScreeningDecision.BLOCK)
    }

    @Test fun `unknown clean number is allowed in balanced, screened in strict`() {
        assertThat(engine().evaluate(signals(), noRules, cfg).decision).isEqualTo(ScreeningDecision.ALLOW)
        val strict = cfg.copy(sensitivity = Sensitivity.STRICT)
        assertThat(engine().evaluate(signals(), noRules, strict).decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
    }

    @Test fun `contacts-only screens every non-contact`() {
        val c = cfg.copy(sensitivity = Sensitivity.CONTACTS_ONLY)
        assertThat(engine { 0.01 }.evaluate(signals(verification = VerificationStatus.PASSED), noRules, c).decision)
            .isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
    }

    @Test fun `hidden caller id is never auto-allowed`() {
        val v = engine { 0.05 }.evaluate(signals(e164 = null, presentation = Presentation.RESTRICTED), noRules, cfg)
        assertThat(v.decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
    }

    @Test fun `failed STIR plus high model score blocks`() {
        val v = engine { 0.97 }.evaluate(signals(verification = VerificationStatus.FAILED), noRules, cfg)
        assertThat(v.decision).isEqualTo(ScreeningDecision.BLOCK)
        assertThat(v.contributions.map { it.source }).containsAtLeast(SignalSource.STIR_SHAKEN, SignalSource.ML_MODEL)
    }

    @Test fun `failed STIR alone only screens`() {
        val v = engine().evaluate(signals(verification = VerificationStatus.FAILED), noRules, cfg)
        assertThat(v.decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
    }

    @Test fun `sequential prefix burst raises risk`() {
        val e = engine()
        listOf("+911409990001", "+911409990002", "+911409990003").forEach {
            e.evaluate(signals(it), noRules, cfg); now += 60_000
        }
        val v = e.evaluate(signals("+911409990004"), noRules, cfg)
        assertThat(v.contributions.any { it.source == SignalSource.BURST }).isTrue()
        assertThat(v.decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
    }

    @Test fun `burst window expires after 10 minutes`() {
        val e = engine()
        listOf("+911409990001", "+911409990002", "+911409990003").forEach { e.evaluate(signals(it), noRules, cfg) }
        now += 11 * 60_000
        val v = e.evaluate(signals("+911409990004", at = now), noRules, cfg)
        assertThat(v.contributions.none { it.source == SignalSource.BURST }).isTrue()
    }

    @Test fun `model exception degrades to rules only`() {
        val v = engine { error("tflite crashed") }.evaluate(signals(), noRules, cfg)
        assertThat(v.modelScore).isNull()
        assertThat(v.decision).isEqualTo(ScreeningDecision.ALLOW)
    }

    @Test fun `score is monotonic in model probability`() {
        val scores = listOf(0.05, 0.3, 0.6, 0.9).map { p -> engine { p }.evaluate(signals(), noRules, cfg).score }
        assertThat(scores).isInStrictOrder()
    }

    @Test fun `feature vector has contract size`() {
        val f = FeatureExtractor.extract(signals(), BurstStats(0, 0), 14, "91")
        assertThat(f.size).isEqualTo(FeatureExtractor.SIZE)
        assertThat(FeatureExtractor.NAMES.size).isEqualTo(FeatureExtractor.SIZE)
    }
}
