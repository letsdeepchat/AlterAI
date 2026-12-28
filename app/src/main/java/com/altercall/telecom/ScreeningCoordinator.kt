package com.altercall.telecom

import com.altercall.ai.CallPipeline
import com.altercall.ai.IntentPrediction
import com.altercall.ai.IntentPredictor
import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.ai.LiteRtSpamModel
import com.altercall.ai.SpamRiskEngine
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.HandlingMode
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.FamilyRepository
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallSignals
import com.altercall.domain.RiskContribution
import com.altercall.domain.RiskVerdict
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.domain.SignalSource
import com.altercall.domain.VerificationStatus
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Shared decision point for Mode A (CallScreeningService) and Mode B (InCallService).
 * Holds the verdict produced in onScreenCall so onCallAdded (same process, a few ms later)
 * reuses it instead of re-scoring.
 */
class ScreeningCoordinator(
    private val engine: SpamRiskEngine,
    private val model: LiteRtSpamModel,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val contacts: ContactsLookup,
    private val cc: CountryCodeProvider,
    private val calls: CallLogRepository,
    private val sms: SmsRepository,
    private val family: FamilyRepository,
) {
    data class Evaluated(val signals: CallSignals, val verdict: RiskVerdict, val contactName: String?) {
        /** The same verdict with the decision the pipeline actually took, which is what the history and Shield record. */
        fun routed(step: CallPipeline.Step) = copy(verdict = verdict.copy(decision = step.decision))
    }

    private val recent = ConcurrentHashMap<String, Pair<Long, Evaluated>>()

    /**
     * Pipeline step 3: the risk engine's raw verdict from the rules and the on-device model. What happens to the call
     * (ring, decline, AI) is decided by [CallPipeline.route], which also applies the global screening switch.
     */
    suspend fun evaluate(signals: CallSignals, contactName: String?): Evaluated {
        model.load()
        val s = settings.current()
        val verdict = engine.evaluate(signals, rules.snapshot(), config(s.sensitivity))
        return Evaluated(signals, verdict, contactName).also { e -> key(signals)?.let { recent[it] = System.currentTimeMillis() to e } }
    }

    /** Pipeline step 1's question: who is this, for the screening mode in use? */
    suspend fun caller(signals: CallSignals, mode: Sensitivity): CallPipeline.Caller = CallPipeline.Caller(
        isContact = signals.isContact,
        // Looked up only where it can change the answer, so a contact's call never waits for the database to open.
        isFamily = mode != Sensitivity.CONTACTS_ONLY && (mode == Sensitivity.STRICT || !signals.isContact) &&
            runCatching { family.isFamily(signals.e164 ?: signals.rawHandle) }.getOrDefault(false),
        spoofed = signals.verification == VerificationStatus.FAILED,
        emergency = signals.emergency,
    )

    /** Step 1 settled the call by who is calling, so nothing was scored. This is only the call-history row for it. */
    fun identified(signals: CallSignals, contactName: String?, step: CallPipeline.Step): Evaluated = Evaluated(
        signals,
        RiskVerdict(step.decision, 0.0, listOf(RiskContribution(SignalSource.CONTACT, -10.0, step.reason)), null, 0),
        contactName,
    )

    /** Scoring took too long: the AI takes the call knowing only what any unknown number has, the base rate for spam. */
    fun unscored(signals: CallSignals): Evaluated = Evaluated(
        signals,
        RiskVerdict(ScreeningDecision.SCREEN_WITH_AI, SpamRiskEngine.sigmoid(SpamRiskEngine.PRIOR_LOGIT),
            listOf(RiskContribution(SignalSource.ML_MODEL, 0.0, CallPipeline.NOT_SCORED)), null, 0),
        null,
    )

    /** Verdict from the screening pass for this call, if it happened within the last 30 s. */
    fun cached(signals: CallSignals): Evaluated? {
        val k = key(signals) ?: return null
        val (at, e) = recent.remove(k) ?: return null
        return e.takeIf { System.currentTimeMillis() - at < 30_000 }
    }

    fun contactName(raw: String?): String? = contacts.match(raw)?.displayName?.takeIf { it.isNotBlank() }

    /** "Ravi · Delivery": how this number introduced itself to the AI screener on an earlier call, if it ever did. */
    suspend fun lastIntroduction(e164: String?): String? {
        e164 ?: return null
        val r = runCatching { calls.lastIntroduction(e164) }.getOrNull() ?: return null
        return CallerInfo.introduction(r.callerStatedName, r.intent)
    }

    /**
     * Copilot, pre-ring: what this unknown caller is probably calling about, from the number series, the network
     * name, an earlier screened call and recent texts that mention the number. On-device only; null when the clues
     * are too thin or the lookups take longer than [PREDICT_BUDGET_MS] (the call must never wait for a badge).
     */
    suspend fun predictIntent(signals: CallSignals): IntentPrediction? = withTimeoutOrNull(PREDICT_BUDGET_MS) {
        runCatching {
            val e164 = signals.e164
            val national = e164?.filter { it.isDigit() }?.takeLast(10)
            val key = e164?.let(sms::threadKey)
            val texts = if (national == null) emptyList() else sms.inboundSince(System.currentTimeMillis() - 48 * 3_600_000L)
                .filter { it.threadKey != key && IntentPredictor.mentions(it.body, national) }.map { it.body }
            IntentPredictor.predict(IntentPredictor.Clues(
                series = signals.series,
                helplineOrg = VerifiedDirectory.helplineFor(signals.rawHandle)?.org,
                networkName = signals.networkName,
                earlierIntent = e164?.let { calls.lastIntroduction(it)?.intent },
                textsMentioningNumber = texts,
                textsFromNumber = key?.let { sms.inboundCount(it) } ?: 0,
                repliedToNumber = key?.let { sms.hasReplied(it) } ?: false,
                earlierCalls = e164?.let { calls.countFrom(it) - calls.spamFrom(it) } ?: 0,
            ))
        }.getOrNull()
    }

    /** E.164 for the call history, or null when [raw] isn't a phone number. */
    fun normalize(raw: String?): String? = cc.normalize(raw)

    suspend fun log(e: Evaluated, mode: HandlingMode, outcome: CallOutcome, durationMs: Long = 0, note: String? = null): Long = calls.insert(
        CallRecordEntity(
            e164 = e.signals.e164 ?: e.signals.rawHandle?.takeIf { it.isNotBlank() },
            displayName = e.contactName,
            networkName = e.signals.networkName.takeIf { e.contactName == null },
            startedAt = e.signals.timestampMs.takeIf { it > 0 } ?: System.currentTimeMillis(),
            durationMs = durationMs,
            mode = mode,
            decision = e.verdict.decision,
            outcome = outcome,
            riskScore = e.verdict.score,
            modelScore = e.verdict.modelScore,
            topReason = e.verdict.topReason,
            verification = e.signals.verification.name,
            presentation = e.signals.presentation.name,
            note = note,
        ),
    )

    private fun config(sensitivity: Sensitivity) = SpamRiskEngine.Config(
        sensitivity = sensitivity,
        defaultCountryCode = cc.callingCode(),
        localHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    )

    private fun key(s: CallSignals) = s.e164 ?: s.rawHandle?.takeIf { it.isNotBlank() } ?: "hidden"

    private companion object { const val PREDICT_BUDGET_MS = 400L }
}
