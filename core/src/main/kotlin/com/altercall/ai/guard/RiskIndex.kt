package com.altercall.ai.guard

import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsVerdict
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

enum class RiskLevel(val label: String) {
    SAFE("Looks safe"), LOW("Low risk"), MEDIUM("Be careful"), HIGH("High risk"), CRITICAL("Scam pattern");

    companion object {
        fun of(score: Int) = when {
            score < 15 -> SAFE
            score < 35 -> LOW
            score < 60 -> MEDIUM
            score < 85 -> HIGH
            else -> CRITICAL
        }
    }
}

/** What the explanation is about: it changes the advice ("hang up" vs "don't reply"). */
enum class RiskContext { SMS, CALL, LIVE_CALL, LINK, NUMBER }

/**
 * Explainable Risk Index: a 0–100 score, the tactics that drove it, the other signals, and one clear action.
 * "Risk 92/100 · Detected: Authority claim + Urgency + Secret request (OTP). Recommended: Hang up and call 1930."
 */
data class RiskExplanation(
    val score: Int,
    val tactics: List<TacticHit>,
    /** Non-tactic reasons, strongest first (links, sender, number series, model). */
    val signals: List<String>,
    val recommendation: String,
    /** Facts that lower the risk ("Known sender: HDFC Bank", "Saved contact"). */
    val reassurances: List<String> = emptyList(),
) {
    val level: RiskLevel get() = RiskLevel.of(score)
    val headline: String get() = buildString {
        append("Risk ").append(score).append("/100")
        if (tactics.isNotEmpty()) append(" · Detected: ").append(tactics.joinToString(" + ") { it.label })
    }
    val oneLine: String get() = "$headline. Recommended: $recommendation"
}

object RiskExplainer {

    /**
     * Fuses a base probability (from the SMS classifier, the call engine or a link check) with the detected tactics
     * in log-odds space, so each tactic's contribution is additive and auditable, like the rest of Callion.
     */
    fun explain(
        baseProbability: Double,
        tactics: List<TacticHit>,
        signals: List<String>,
        context: RiskContext,
        reassurances: List<String> = emptyList(),
        trusted: Boolean = false,
    ): RiskExplanation {
        val set = tactics.map { it.tactic }.toSet()
        var logit = logit(baseProbability)
        // A saved contact or an allow rule is a hard trust signal elsewhere in Callion: tactics are still shown, but
        // the score stays low (a friend saying "urgent, call me" isn't a scam).
        val scale = if (trusted) 0.25 else 1.0
        logit += scale * set.sumOf { it.weight }
        logit += scale * combos(set)
        // Capped at 99: an on-device estimate is never certainty.
        val score = (100 * sigmoid(logit)).roundToInt().coerceIn(0, 99)
        return RiskExplanation(score, tactics, signals.distinct(), recommend(set, RiskLevel.of(score), context), reassurances)
    }

    fun forSms(verdict: SmsVerdict, body: String, trusted: Boolean = false, reassurances: List<String> = emptyList()): RiskExplanation {
        val tactics = TacticDetector.detect(body, TextSource.SMS)
        val signals = verdict.reasons.filterNot { it in NON_RISK_REASONS || it.startsWith("Looks like a bank") }
            .takeIf { verdict.label == SmsLabel.SPAM || verdict.label == SmsLabel.SUSPICIOUS || verdict.score >= 0.35 }.orEmpty()
        return explain(verdict.score, tactics, signals, RiskContext.SMS, reassurances, trusted)
    }

    /** A call: the engine's score and reasons, plus tactics heard in the screened transcript (caller turns). */
    fun forCall(score: Double, reasons: List<String>, callerTurns: List<String>, live: Boolean = false, trusted: Boolean = false): RiskExplanation {
        val tactics = TacticDetector.detect(callerTurns.joinToString(" "), TextSource.SPEECH)
        return explain(score, tactics, reasons, if (live) RiskContext.LIVE_CALL else RiskContext.CALL, trusted = trusted)
    }

    private fun combos(set: Set<ScamTactic>): Double {
        var c = 0.0
        if (ScamTactic.AUTHORITY in set && ScamTactic.THREAT in set) c += 1.0 // "digital arrest"
        if (ScamTactic.SECRET_REQUEST in set && (ScamTactic.AUTHORITY in set || ScamTactic.IMPERSONATION in set || ScamTactic.URGENCY in set)) c += 1.2
        if (ScamTactic.ISOLATION in set && set.size >= 2) c += 0.8
        if (ScamTactic.REMOTE_ACCESS in set && (ScamTactic.MONEY_REQUEST in set || ScamTactic.IMPERSONATION in set)) c += 0.8
        if (ScamTactic.MONEY_REQUEST in set && (ScamTactic.THREAT in set || ScamTactic.REWARD in set)) c += 0.6
        if (set.size >= 3) c += 0.8
        return c
    }

    private fun recommend(set: Set<ScamTactic>, level: RiskLevel, ctx: RiskContext): String {
        val call = ctx == RiskContext.CALL || ctx == RiskContext.LIVE_CALL
        return when {
            ScamTactic.REMOTE_ACCESS in set ->
                if (call) "Don't install any app a caller asks for. Hang up; if you installed one, uninstall it and call your bank"
                else "Don't install apps from links in messages. If you installed one, uninstall it and call your bank"
            ScamTactic.SECRET_REQUEST in set ->
                if (call) "Never share an OTP, PIN or CVV. Hang up and call your bank on the number printed on your card"
                else "Never share an OTP, PIN or CVV. Don't reply; call your bank on the number printed on your card"
            ScamTactic.AUTHORITY in set && ScamTactic.THREAT in set ->
                "Police, CBI and courts never arrest or question anyone over a phone or video call. " +
                    (if (call) "Hang up and call 1930" else "Don't reply; report it to 1930")
            ScamTactic.MONEY_REQUEST in set && level >= RiskLevel.MEDIUM ->
                "Don't pay. If you already paid, call 1930 within the hour so the money can be frozen"
            ScamTactic.ISOLATION in set ->
                "Being told to keep it secret is a scam sign. " + (if (call) "Hang up" else "Don't reply") + " and talk to someone you trust"
            ScamTactic.REWARD in set && level >= RiskLevel.MEDIUM ->
                "Real prizes, jobs and refunds never ask for a fee, a link or a PIN. Ignore it"
            ScamTactic.IMPERSONATION in set && level >= RiskLevel.MEDIUM ->
                "Contact the company through its official app or the number on its website, not this one"
            level >= RiskLevel.HIGH -> when (ctx) {
                RiskContext.LINK -> "Don't open this link or enter any details"
                RiskContext.NUMBER -> "Don't call back. Block it if it keeps calling"
                RiskContext.SMS -> "Don't tap links or reply. Report it if it keeps coming"
                else -> "Don't share anything. Hang up and block the number"
            }
            level == RiskLevel.MEDIUM -> when (ctx) {
                RiskContext.LINK -> "Open it only if you trust who sent it, and never enter a PIN or password there"
                RiskContext.NUMBER -> "Answer with care; don't share personal details"
                else -> "Be careful: verify through an official channel before acting"
            }
            else -> "No action needed"
        }
    }

    private val NON_RISK_REASONS = setOf("No risk signals")

    fun logit(p: Double): Double { val q = p.coerceIn(1e-4, 1 - 1e-4); return ln(q / (1 - q)) }
    fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x))
}
