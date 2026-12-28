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
    /** An emergency number, or the network says this is an emergency service (calling back). */
    val emergency: Boolean = false,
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

/**
 * Shield › Sensitivity: which callers ring directly while call screening is on. [com.altercall.ai.CallPipeline] holds
 * the full table. Also used by the SMS filter, which reads it as how hard to filter texts.
 */
enum class Sensitivity {
    /** Only verified family rings directly. The AI answers everyone else, saved contacts included. */
    STRICT,
    /** Default. Saved contacts ring; the AI answers unknown callers and connects them by intent and spam risk. */
    BALANCED,
    /** Only saved contacts ring directly. The AI answers everyone else, family that isn't saved included. */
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
 * MESSAGE_TAKEN is a caller who left a voice note with the AI.
 * Stored by name in the call history, so values may be added but never renamed.
 */
enum class CallOutcome { ALLOWED, BLOCKED, AI_REJECTED, AI_ESCALATED, USER_TOOK_OVER, MESSAGE_TAKEN, MISSED, FAILED_OPEN, DECLINED, AI_REPLIED;

    /** The result of a call whose caller left a voice note. A call the user ended up talking on keeps its own result. */
    fun withVoiceNote(): CallOutcome = if (this == USER_TOOK_OVER || this == ALLOWED) this else MESSAGE_TAKEN
}

enum class Speaker { AI, CALLER, SYSTEM }
