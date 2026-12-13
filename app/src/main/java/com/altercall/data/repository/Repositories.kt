package com.altercall.data.repository

import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.ScreeningRuleEntity
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.domain.CallOutcome
import com.altercall.domain.RuleSnapshot
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.ScreeningRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch

/**
 * Rules with a hot in-memory [RuleSnapshot] so the screening path does zero DB I/O after
 * warm-up. The snapshot is rebuilt whenever the table changes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RuleRepository(private val holder: DatabaseHolder, appScope: CoroutineScope) {

    private val _snapshot = MutableStateFlow<RuleSnapshot?>(null)

    val rules: Flow<List<ScreeningRuleEntity>> = flow { emit(holder.db()) }.flatMapLatest { it.rules().observeAll() }

    init {
        appScope.launch {
            rules.collect { list -> _snapshot.value = RuleSnapshot.of(list.map { it.toDomain() }) }
        }
    }

    /** Fast path; falls back to a direct read on cold start (first call after process birth). */
    suspend fun snapshot(): RuleSnapshot =
        _snapshot.value ?: RuleSnapshot.of(holder.db().rules().getAll().map { it.toDomain() }).also { _snapshot.value = it }

    val snapshotFlow: StateFlow<RuleSnapshot?> = _snapshot

    suspend fun add(type: RuleType, pattern: String, label: String?) {
        holder.db().rules().upsert(ScreeningRuleEntity(type = type, pattern = pattern, label = label, createdAt = System.currentTimeMillis()))
    }

    suspend fun remove(id: Long) = holder.db().rules().delete(id)
    suspend fun remove(type: RuleType, pattern: String) = holder.db().rules().delete(type.name, pattern)

    private fun ScreeningRuleEntity.toDomain() = ScreeningRule(id, type, pattern, label)
}

enum class ActivityFilter { ALL, NON_SPAM, SPAM, RECORDINGS }

@OptIn(ExperimentalCoroutinesApi::class)
class CallLogRepository(private val holder: DatabaseHolder) {

    private fun <T> dbFlow(block: suspend (com.altercall.data.local.AlterCallDatabase) -> Flow<T>): Flow<T> =
        flow { emit(holder.db()) }.flatMapLatest { block(it) }

    fun observe(filter: ActivityFilter): Flow<List<CallRecordEntity>> = dbFlow { db ->
        when (filter) {
            ActivityFilter.ALL -> db.calls().observeRecent()
            // "Recordings" = AI-screened calls, which carry an on-device transcript (no audio is recorded).
            ActivityFilter.RECORDINGS -> db.calls().observeByDecision(ScreeningDecision.SCREEN_WITH_AI)
            ActivityFilter.SPAM -> db.calls().observeByOutcomes(listOf(CallOutcome.BLOCKED, CallOutcome.AI_REJECTED))
            ActivityFilter.NON_SPAM -> db.calls().observeByOutcomes(
                listOf(CallOutcome.ALLOWED, CallOutcome.AI_ESCALATED, CallOutcome.USER_TOOK_OVER, CallOutcome.FAILED_OPEN, CallOutcome.AI_REPLIED),
            )
        }
    }

    /** The whole history (newest first); the Dialer filters it in memory with matchesCallFilter. */
    fun observeAll(): Flow<List<CallRecordEntity>> = dbFlow { it.calls().observeRecent() }
    fun observeCount(): Flow<Int> = dbFlow { it.calls().observeCount() }
    suspend fun clearAll() = holder.db().calls().deleteAll()
    suspend fun transcript(callId: Long) = holder.db().transcripts().getForCall(callId)

    fun observeCall(id: Long) = dbFlow { it.calls().observe(id) }
    fun observeTranscript(callId: Long) = dbFlow { it.transcripts().observeForCall(callId) }
    fun blockedSince(since: Long) = dbFlow { it.calls().observeBlockedSince(since) }
    fun screenedSince(since: Long) = dbFlow { it.calls().observeScreenedSince(since) }
    fun totalSince(since: Long) = dbFlow { it.calls().observeTotalSince(since) }

    suspend fun insert(record: CallRecordEntity): Long = holder.db().calls().insert(record)
    suspend fun get(id: Long) = holder.db().calls().get(id)
    suspend fun lastIntroduction(e164: String) = holder.db().calls().lastIntroduction(e164)
    suspend fun update(record: CallRecordEntity) = holder.db().calls().update(record)
    suspend fun appendTurn(turn: TranscriptTurnEntity) = holder.db().transcripts().insert(turn)
    suspend fun purgeOlderThan(cutoff: Long) = holder.db().calls().deleteOlderThan(cutoff)
    suspend fun countFrom(e164: String) = holder.db().calls().countFrom(e164)
    suspend fun spamFrom(e164: String) = holder.db().calls().spamFrom(e164)
}
