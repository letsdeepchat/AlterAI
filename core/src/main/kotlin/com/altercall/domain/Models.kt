package com.altercall.domain

/** STIR/SHAKEN result, mirrors Connection.VERIFICATION_STATUS_* without importing Android. */
enum class VerificationStatus { NOT_VERIFIED, PASSED, FAILED }

/** Mirrors TelecomManager.PRESENTATION_* */
enum class Presentation { ALLOWED, RESTRICTED, UNKNOWN, PAYPHONE, UNAVAILABLE }

enum class CallDirection { INCOMING, OUTGOING, UNKNOWN }

/** Raw, platform-neutral signals collected from Call.Details within the screening deadline. */
data class CallSignals(
    val rawHandle: String?,
    val e164: String?,
    val presentation: Presentation,
    val verification: VerificationStatus,
    val direction: CallDirection,
    val isContact: Boolean,
    val timestampMs: Long,
    /** The caller's name as the network presents it (CNAP), when the caller allows it. Display only, never a trust signal. */
    val networkName: String? = null,
) {
    /** India's regulated 1600 / 1601 / 140 series, from the number as received. */
    val series: NumberSeries? get() = NumberSeries.classify(rawHandle ?: e164)
}

enum class RuleType { ALLOW, BLOCK, PREFIX_BLOCK, PREFIX_ALLOW }

data class ScreeningRule(
    val id: Long = 0,
    val type: RuleType,
    /** E.164 for ALLOW/BLOCK; E.164 prefix (e.g. "+91140") for PREFIX_* */
    val pattern: String,
    val label: String? = null,
)

enum class Sensitivity {
    /** Screen (or block) anything even slightly risky: unknown numbers are screened unless the carrier verified them and the model rates them clean. */
    STRICT,
    /** Default; ML + signals decide. */
    BALANCED,
    /** Only contacts/allowlist ring directly; everyone else is AI-screened. */
    CONTACTS_ONLY,
}

/** Final routing decision produced by [com.altercall.ai.SpamRiskEngine]. */
enum class ScreeningDecision { ALLOW, SCREEN_WITH_AI, BLOCK }

enum class SignalSource { CONTACT, ALLOWLIST, BLOCKLIST, PREFIX_RULE, STIR_SHAKEN, PRESENTATION, BURST, ML_MODEL, SENSITIVITY, NUMBER_SERIES }

data class RiskContribution(val source: SignalSource, val delta: Double, val reason: String)

data class RiskVerdict(
    val decision: ScreeningDecision,
    /** 0.0 (trusted) .. 1.0 (certain spam) */
    val score: Double,
    val contributions: List<RiskContribution>,
    val modelScore: Double?,
    val elapsedMs: Long,
) {
    val topReason: String get() = contributions.maxByOrNull { kotlin.math.abs(it.delta) }?.reason ?: "No signals"
}

/** Caller intents recognised by the screening conversation. */
enum class CallerIntent { DELIVERY, BANK_VERIFIED, PERSONAL, TELEMARKETING, SCAM_URGENCY, SILENCE, UNKNOWN }

data class IntentResult(
    val intent: CallerIntent,
    val confidence: Double,
    val matchedTerms: List<String> = emptyList(),
    val extractedName: String? = null,
)

/**
 * How a call ended up. ALLOWED is also an answered incoming call or a placed outgoing one; MISSED is an
 * incoming call that rang (or was screened) and was never answered; DECLINED is one the user rejected.
 * Stored by name in the call history, so values may be added but never renamed.
 */
enum class CallOutcome { ALLOWED, BLOCKED, AI_REJECTED, AI_ESCALATED, USER_TOOK_OVER, MESSAGE_TAKEN, MISSED, FAILED_OPEN, DECLINED, AI_REPLIED }

enum class Speaker { AI, CALLER, SYSTEM }
