package com.altercall.telecom

import com.altercall.ai.copilot.CallCopilot
import com.altercall.ai.copilot.CallSummary
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.domain.CallOutcome
import com.altercall.domain.Speaker

/**
 * Copilot, post-call. When a call you took notes on, or one the AI talked to, ends: make its summary and action items
 * on the phone ([CallCopilot]) and post one quiet "Call summary" notification that opens the call in the history,
 * where the items can go to the calendar or a notes app. Nothing is stored beyond the call row and its transcript:
 * the summary is rebuilt from them whenever it is shown.
 */
class PostCallCopilot(
    private val calls: CallLogRepository,
    private val settings: SettingsRepository,
    private val notifications: CallNotifications,
) {

    /** The summary for a call row and its saved transcript. Also used by the call history's expanded row. */
    fun summarize(record: CallRecordEntity, callerLines: List<String>): CallSummary = CallCopilot.summarize(CallCopilot.Input(
        who = who(record),
        intent = record.intent,
        callerLines = callerLines,
        note = record.note,
        endedAt = record.startedAt + record.durationMs,
        flagged = record.outcome == CallOutcome.AI_REJECTED || record.outcome == CallOutcome.BLOCKED,
    ))

    suspend fun afterCall(recordId: Long, contactName: String?) {
        val st = settings.current()
        if (!st.aiEnabled) return
        val r = calls.get(recordId) ?: return
        if (r.outcome == CallOutcome.AI_REJECTED || r.outcome == CallOutcome.BLOCKED) return // spam needs no follow-up
        // Vault › biometric lock hides transcripts until unlocked; a notification must not show them either.
        val lines = if (st.biometricLock) emptyList()
        else calls.transcript(recordId).filter { it.speaker == Speaker.CALLER }.map { it.text }
        val summary = summarize(r, lines)
        if (summary.isEmpty) return
        val name = contactName ?: who(r) ?: r.e164 ?: "Unknown caller"
        val text = when (summary.actions.size) {
            0 -> summary.bullets.first()
            1 -> "1 action item: " + summary.actions.first().text
            else -> "${summary.actions.size} action items · " + summary.actions.first().text
        }
        notifications.postCallSummary(recordId, "Call summary · $name", text, summary.asText("Call with $name"))
    }

    private fun who(r: CallRecordEntity): String? = r.displayName ?: r.callerStatedName ?: r.networkName
}
