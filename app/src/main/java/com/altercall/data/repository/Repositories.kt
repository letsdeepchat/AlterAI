package com.altercall.data.repository

import androidx.room.withTransaction
import com.altercall.data.local.CallRecordEntity
import com.altercall.ai.voicenote.MuLaw
import com.altercall.ai.voicenote.RecordedNote
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.ScreeningRuleEntity
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.data.local.VoiceNoteEntity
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
            // "Recordings" = AI-screened calls, which carry an on-device transcript and maybe the caller's voice note.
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

    private val writes = Mutex()

    /**
     * Changes one call's row. A call is written from several places at once (the AI's result, a note being typed, a
     * voice note arriving after the caller hung up, the end of the call), so each change reads the row and writes it
     * back under one lock, and none of them undoes another.
     */
    suspend fun edit(id: Long, change: (CallRecordEntity) -> CallRecordEntity) = writes.withLock {
        val dao = holder.db().calls()
        dao.get(id)?.let { dao.update(change(it)) }
    }

    /** Ends a call's row, keeping "Voice note" as its result when the caller left one, whichever was written first. */
    suspend fun finish(id: Long, change: (CallRecordEntity) -> CallRecordEntity) = writes.withLock {
        val db = holder.db()
        db.calls().get(id)?.let { r ->
            val done = change(r)
            db.calls().update(if (db.voiceNotes().exists(id)) done.copy(outcome = done.outcome.withVoiceNote()) else done)
        }
    }

    // ── Notes typed during a call ──
    fun observeNotes() = dbFlow { it.calls().observeNotes() }

    // ── Voice notes left with the AI (1.5.0) ──
    fun observeVoiceNotes() = dbFlow { it.voiceNotes().observeAll() }
    suspend fun voiceNote(callId: Long) = holder.db().voiceNotes().get(callId)
    /** The recording itself, ready to play. */
    suspend fun voiceNoteAudio(callId: Long): RecordedNote? =
        voiceNote(callId)?.let { RecordedNote(MuLaw.decode(it.audio), it.sampleRate) }
    suspend fun markVoiceNoteHeard(callId: Long) = holder.db().voiceNotes().markHeard(callId, System.currentTimeMillis())

    /** Stores the recording with its call. False when that call is gone from the history (cleared meanwhile). */
    suspend fun saveVoiceNote(note: VoiceNoteEntity): Boolean = writes.withLock {
        val db = holder.db()
        db.withTransaction {
            val r = db.calls().get(note.callId) ?: return@withTransaction false
            db.voiceNotes().upsert(note)
            db.calls().update(r.copy(outcome = r.outcome.withVoiceNote()))
            true
        }
    }
    suspend fun appendTurn(turn: TranscriptTurnEntity) = holder.db().transcripts().insert(turn)
    /**
     * Settings › Delete transcripts and voice notes after. Calls older than [cutoff] go completely, except the ones with
     * a note the user typed: those keep the note and lose what the caller said.
     */
    suspend fun purgeOlderThan(cutoff: Long) = holder.db().withTransaction {
        val calls = holder.db().calls()
        calls.deleteTranscriptsOlderThan(cutoff)
        calls.deleteVoiceNotesOlderThan(cutoff)
        calls.clearSummariesOlderThan(cutoff)
        calls.deleteOlderThan(cutoff)
    }
    suspend fun countFrom(e164: String) = holder.db().calls().countFrom(e164)
    suspend fun spamFrom(e164: String) = holder.db().calls().spamFrom(e164)
}
