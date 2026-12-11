package com.altercall.ai

import com.altercall.domain.NumberSeries
import com.altercall.domain.CallSignals
import com.altercall.domain.Presentation
import com.altercall.domain.RiskContribution
import com.altercall.domain.RiskVerdict
import com.altercall.domain.RuleSnapshot
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.domain.SignalSource
import com.altercall.domain.SpamModel
import com.altercall.domain.VerificationStatus
import kotlin.math.exp
import kotlin.math.ln

/**
 * Multi-signal, fully offline spam scorer.
 *
 * Decision order (first match wins):
 *  1. Contact / exact allowlist           -> ALLOW (hard)
 *  2. Exact blocklist / prefix blocklist  -> BLOCK (hard, user intent)
 *  3. Evidence fusion in log-odds space:
 *       logit = prior + Σ signal deltas + w_ml · logit(p_ml)
 *     then sensitivity-specific thresholds map p -> ALLOW / SCREEN_WITH_AI / BLOCK.
 *
 * Log-odds fusion keeps each signal's contribution additive and auditable (shown in the
 * Activity feed as "why"), and degrades gracefully: when the model is missing the
 * ML term is simply 0 and the hand-tuned priors carry the decision.
 *
 * Pure function of its inputs + the [BurstDetector] window: no I/O, no Android, O(rules).
 */
class SpamRiskEngine(
    private val model: SpamModel?,
    private val burstDetector: BurstDetector = BurstDetector(),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    data class Config(
        val sensitivity: Sensitivity,
        val defaultCountryCode: String,
        val localHour: Int,
    )

    fun evaluate(signals: CallSignals, rules: RuleSnapshot, config: Config): RiskVerdict {
        val start = clock()
        val e164 = signals.e164
        val contributions = mutableListOf<RiskContribution>()

        fun done(decision: ScreeningDecision, p: Double, ml: Double? = null): RiskVerdict {
            e164?.let { burstDetector.record(it, signals.timestampMs) }
            return RiskVerdict(decision, p, contributions.toList(), ml, clock() - start)
        }

        // ---- 1. Hard trust ----------------------------------------------------------
        if (signals.isContact) {
            contributions += RiskContribution(SignalSource.CONTACT, -10.0, "Saved contact")
            return done(ScreeningDecision.ALLOW, 0.0)
        }
        if (e164 != null && rules.isAllowed(e164)) {
            contributions += RiskContribution(SignalSource.ALLOWLIST, -10.0, "On your allowlist")
            return done(ScreeningDecision.ALLOW, 0.0)
        }

        // ---- 2. Hard block (explicit user rules) ------------------------------------
        if (e164 != null && rules.isBlocked(e164)) {
            contributions += RiskContribution(SignalSource.BLOCKLIST, 10.0, "On your blocklist")
            return done(ScreeningDecision.BLOCK, 1.0)
        }
        // ---- 2b. Regulated service lines -----------------------------------------------
        // TRAI: 1600 / 1601 service and transactional calls must not be tagged, blocked or filtered, so no series
        // rule, model score or AI screen applies to them. Only blocking that exact number (above) can stop one.
        signals.series?.takeIf { it.protectedService }?.let {
            contributions += RiskContribution(SignalSource.NUMBER_SERIES, -10.0, it.label)
            return done(ScreeningDecision.ALLOW, 0.0)
        }

        if (e164 != null) {
            rules.blockedPrefix(e164)?.let { prefix ->
                if (rules.allowedPrefix(e164)?.let { it.length > prefix.length } != true) {
                    contributions += RiskContribution(SignalSource.PREFIX_RULE, 10.0, "Blocked series $prefix")
                    return done(ScreeningDecision.BLOCK, 1.0)
                }
            }
        }

        // ---- 3. Evidence fusion -----------------------------------------------------
        var logit = PRIOR_LOGIT
        fun add(source: SignalSource, delta: Double, reason: String) {
            logit += delta
            contributions += RiskContribution(source, delta, reason)
        }

        if (e164 != null) rules.allowedPrefix(e164)?.let { add(SignalSource.PREFIX_RULE, -2.5, "Trusted series $it") }
        if (signals.series == NumberSeries.PROMOTIONAL_140) add(SignalSource.NUMBER_SERIES, 1.2, NumberSeries.PROMOTIONAL_140.label)

        when (signals.verification) {
            VerificationStatus.FAILED -> add(SignalSource.STIR_SHAKEN, 2.0, "Carrier verification FAILED (likely spoofed)")
            VerificationStatus.PASSED -> add(SignalSource.STIR_SHAKEN, -0.8, "Carrier verified caller ID")
            VerificationStatus.NOT_VERIFIED -> Unit
        }

        val hidden = e164 == null || signals.presentation != Presentation.ALLOWED
        if (hidden) add(SignalSource.PRESENTATION, 1.6, "Caller ID hidden (${signals.presentation.name.lowercase()})")

        val burst = burstDetector.stats(e164, signals.timestampMs)
        if (burst.sequentialPrefixCount >= FeatureExtractor.SEQUENTIAL_THRESHOLD) {
            add(SignalSource.BURST, 1.8, "${burst.sequentialPrefixCount} calls from sequential numbers in 10 min")
        }
        if (burst.sameNumberCount >= 2) {
            // Repeated redial is ambiguous: robodialers retry, but so do humans with something urgent.
            add(SignalSource.BURST, 0.4, "Called ${burst.sameNumberCount + 1}× in 10 min")
        }

        val features = FeatureExtractor.extract(signals, burst, config.localHour, config.defaultCountryCode)
        val ml = runCatching { model?.score(features) }.getOrNull()?.coerceIn(1e-4, 1 - 1e-4)
        if (ml != null) {
            val delta = ML_WEIGHT * ln(ml / (1 - ml))
            add(SignalSource.ML_MODEL, delta, "On-device model: ${(ml * 100).toInt()}% spam")
        }

        val p = sigmoid(logit)
        val decision = decide(p, hidden, config.sensitivity, contributions)
        return done(decision, p, ml)
    }

    private fun decide(
        p: Double,
        hidden: Boolean,
        sensitivity: Sensitivity,
        contributions: MutableList<RiskContribution>,
    ): ScreeningDecision {
        val t = thresholds(sensitivity)
        return when {
            p >= t.block -> ScreeningDecision.BLOCK
            sensitivity == Sensitivity.CONTACTS_ONLY -> {
                contributions += RiskContribution(SignalSource.SENSITIVITY, 0.0, "Contacts-only mode: non-contacts are screened")
                ScreeningDecision.SCREEN_WITH_AI
            }
            p >= t.screen || hidden -> ScreeningDecision.SCREEN_WITH_AI
            else -> ScreeningDecision.ALLOW
        }
    }

    data class Thresholds(val screen: Double, val block: Double)

    companion object {
        /** Base rate for unknown (non-contact) numbers ≈ 27% spam. */
        const val PRIOR_LOGIT = -1.0
        const val ML_WEIGHT = 0.8

        fun thresholds(s: Sensitivity) = when (s) {
            Sensitivity.STRICT -> Thresholds(screen = 0.10, block = 0.85)
            Sensitivity.BALANCED -> Thresholds(screen = 0.35, block = 0.93)
            Sensitivity.CONTACTS_ONLY -> Thresholds(screen = 0.0, block = 0.93)
        }

        fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))
    }
}
