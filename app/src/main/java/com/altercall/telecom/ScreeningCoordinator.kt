package com.altercall.telecom

import com.altercall.ai.LiteRtSpamModel
import com.altercall.ai.SpamRiskEngine
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.HandlingMode
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallSignals
import com.altercall.domain.RiskVerdict
import com.altercall.domain.ScreeningDecision
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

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
) {
    data class Evaluated(val signals: CallSignals, val verdict: RiskVerdict, val contactName: String?)

    private val recent = ConcurrentHashMap<String, Pair<Long, Evaluated>>()

    suspend fun evaluate(signals: CallSignals, contactName: String?): Evaluated {
        model.load()
        val s = settings.current()
        val verdict = if (!s.aiEnabled) {
            // Master toggle off: still honour explicit block rules, otherwise ring normally.
            val v = engine.evaluate(signals, rules.snapshot(), config(s.sensitivity))
            if (v.decision == ScreeningDecision.BLOCK && v.score >= 1.0) v else v.copy(decision = ScreeningDecision.ALLOW)
        } else engine.evaluate(signals, rules.snapshot(), config(s.sensitivity))
        return Evaluated(signals, verdict, contactName).also { e -> key(signals)?.let { recent[it] = System.currentTimeMillis() to e } }
    }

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

    /** E.164 for the call history, or null when [raw] isn't a phone number. */
    fun normalize(raw: String?): String? = cc.normalize(raw)

    suspend fun log(e: Evaluated, mode: HandlingMode, outcome: CallOutcome, durationMs: Long = 0): Long = calls.insert(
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
        ),
    )

    private fun config(sensitivity: com.altercall.domain.Sensitivity) = SpamRiskEngine.Config(
        sensitivity = sensitivity,
        defaultCountryCode = cc.callingCode(),
        localHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
    )

    private fun key(s: CallSignals) = s.e164 ?: s.rawHandle?.takeIf { it.isNotBlank() } ?: "hidden"
}
