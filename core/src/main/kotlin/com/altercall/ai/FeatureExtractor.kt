package com.altercall.ai

import com.altercall.domain.CallSignals
import com.altercall.domain.E164Normalizer
import com.altercall.domain.Presentation
import com.altercall.domain.VerificationStatus
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/**
 * Metadata feature vector for the on-device spam model.
 *
 * CONTRACT: the order and scaling here MUST match `tools/train_spam_model.py`
 * (FEATURE_NAMES). Bump [VERSION] and retrain whenever this changes; the app refuses
 * to run a model whose metadata version differs (see LiteRtSpamModel).
 */
object FeatureExtractor {
    const val VERSION = 1
    const val SIZE = 14

    val NAMES = listOf(
        "is_contact", "presentation_hidden", "stir_failed", "stir_passed", "stir_none",
        "short_code", "same_number_burst", "sequential_prefix_burst", "hour_sin", "hour_cos",
        "digit_entropy", "max_digit_run_ratio", "length_norm", "foreign_cc",
    )

    fun extract(
        signals: CallSignals,
        burst: BurstStats,
        localHour: Int,
        defaultCountryCode: String,
    ): FloatArray {
        val e164 = signals.e164
        val digits = e164?.removePrefix("+").orEmpty()
        val hidden = signals.presentation != Presentation.ALLOWED || e164 == null
        val cc = defaultCountryCode.trimStart('+')
        return floatArrayOf(
            signals.isContact.f(),
            hidden.f(),
            (signals.verification == VerificationStatus.FAILED).f(),
            (signals.verification == VerificationStatus.PASSED).f(),
            (signals.verification == VerificationStatus.NOT_VERIFIED).f(),
            (e164 != null && E164Normalizer.isShortCode(e164)).f(),
            (burst.sameNumberCount.coerceAtMost(5) / 5f),
            (burst.sequentialPrefixCount >= SEQUENTIAL_THRESHOLD).f(),
            sin(2 * PI * localHour / 24.0).toFloat(),
            cos(2 * PI * localHour / 24.0).toFloat(),
            digitEntropy(digits),
            maxRunRatio(digits),
            (digits.length / 15f).coerceIn(0f, 1f),
            (e164 != null && !digits.startsWith(cc)).f(),
        )
    }

    const val SEQUENTIAL_THRESHOLD = 3

    /** Shannon entropy of digit distribution, normalised to [0,1] (log2(10) max). */
    internal fun digitEntropy(digits: String): Float {
        if (digits.isEmpty()) return 0f
        val counts = IntArray(10)
        digits.forEach { counts[it - '0']++ }
        val n = digits.length.toDouble()
        val h = counts.filter { it > 0 }.sumOf { val p = it / n; -p * ln(p) / ln(2.0) }
        return (h / (ln(10.0) / ln(2.0))).toFloat()
    }

    internal fun maxRunRatio(digits: String): Float {
        if (digits.isEmpty()) return 0f
        var best = 1; var cur = 1
        for (i in 1 until digits.length) {
            cur = if (digits[i] == digits[i - 1]) cur + 1 else 1
            if (cur > best) best = cur
        }
        return best.toFloat() / digits.length
    }

    private fun Boolean.f() = if (this) 1f else 0f
}
