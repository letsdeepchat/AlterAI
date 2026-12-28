package com.altercall.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import kotlinx.coroutines.flow.Flow

@Dao
interface CallRecordDao {
    @Insert suspend fun insert(record: CallRecordEntity): Long
    @Update suspend fun update(record: CallRecordEntity)

    @Query("SELECT * FROM call_records WHERE id = :id") suspend fun get(id: Long): CallRecordEntity?
    @Query("SELECT * FROM call_records WHERE id = :id") fun observe(id: Long): Flow<CallRecordEntity?>

    @Query("SELECT * FROM call_records ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 1000): Flow<List<CallRecordEntity>>

    @Query("SELECT COUNT(*) FROM call_records") fun observeCount(): Flow<Int>

    /** The newest call from [e164] where the caller told the AI screener who they are. */
    @Query("SELECT * FROM call_records WHERE e164 = :e164 AND callerStatedName IS NOT NULL AND TRIM(callerStatedName) != '' ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastIntroduction(e164: String): CallRecordEntity?

    @Query("SELECT * FROM call_records WHERE decision = :decision ORDER BY startedAt DESC LIMIT :limit")
    fun observeByDecision(decision: ScreeningDecision, limit: Int = 500): Flow<List<CallRecordEntity>>

    @Query("SELECT * FROM call_records WHERE outcome IN (:outcomes) ORDER BY startedAt DESC LIMIT :limit")
    fun observeByOutcomes(outcomes: List<CallOutcome>, limit: Int = 500): Flow<List<CallRecordEntity>>

    @Query("SELECT COUNT(*) FROM call_records WHERE startedAt >= :since AND outcome IN ('BLOCKED','AI_REJECTED')")
    fun observeBlockedSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_records WHERE startedAt >= :since AND decision = 'SCREEN_WITH_AI'")
    fun observeScreenedSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_records WHERE startedAt >= :since") fun observeTotalSince(since: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_records WHERE e164 = :e164") suspend fun countFrom(e164: String): Int
    @Query("SELECT COUNT(*) FROM call_records WHERE e164 = :e164 AND outcome IN ('BLOCKED','AI_REJECTED')") suspend fun spamFrom(e164: String): Int

    /** Notes typed during calls, newest first, for the call screen's Recent notes. */
    @Query("SELECT id, displayName, networkName, e164, startedAt, note FROM call_records WHERE note IS NOT NULL AND TRIM(note) != '' ORDER BY startedAt DESC LIMIT :limit")
    fun observeNotes(limit: Int = 50): Flow<List<CallNote>>

    // The daily purge (CallLogRepository.purgeOlderThan): a call with a note of the user's own stays, without what the caller said.
    @Query("DELETE FROM transcript_turns WHERE callId IN (SELECT id FROM call_records WHERE startedAt < :cutoff)") suspend fun deleteTranscriptsOlderThan(cutoff: Long)
    @Query("DELETE FROM voice_notes WHERE callId IN (SELECT id FROM call_records WHERE startedAt < :cutoff)") suspend fun deleteVoiceNotesOlderThan(cutoff: Long)
    @Query("UPDATE call_records SET summary = NULL WHERE startedAt < :cutoff AND summary IS NOT NULL") suspend fun clearSummariesOlderThan(cutoff: Long)
    @Query("DELETE FROM call_records WHERE startedAt < :cutoff AND (note IS NULL OR TRIM(note) = '')") suspend fun deleteOlderThan(cutoff: Long): Int
    @Query("DELETE FROM call_records") suspend fun deleteAll()
}

@Dao
interface ScreeningRuleDao {
    @Query("SELECT * FROM screening_rules ORDER BY createdAt DESC") fun observeAll(): Flow<List<ScreeningRuleEntity>>
    @Query("SELECT * FROM screening_rules") suspend fun getAll(): List<ScreeningRuleEntity>
    @Upsert suspend fun upsert(rule: ScreeningRuleEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIgnore(rule: ScreeningRuleEntity): Long
    @Query("DELETE FROM screening_rules WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM screening_rules WHERE type = :type AND pattern = :pattern") suspend fun delete(type: String, pattern: String)
}

@Dao
interface TranscriptDao {
    @Insert suspend fun insert(turn: TranscriptTurnEntity): Long
    @Query("SELECT * FROM transcript_turns WHERE callId = :callId ORDER BY atMs ASC")
    fun observeForCall(callId: Long): Flow<List<TranscriptTurnEntity>>
    @Query("SELECT * FROM transcript_turns WHERE callId = :callId ORDER BY atMs ASC")
    suspend fun getForCall(callId: Long): List<TranscriptTurnEntity>
}

/** Voice notes callers left with the AI (1.5.0). */
@Dao
interface VoiceNoteDao {
    @Upsert suspend fun upsert(note: VoiceNoteEntity)
    @Query("SELECT * FROM voice_notes WHERE callId = :callId") suspend fun get(callId: Long): VoiceNoteEntity?
    @Query("SELECT EXISTS(SELECT 1 FROM voice_notes WHERE callId = :callId)") suspend fun exists(callId: Long): Boolean
    /** Without the audio, so the call history never loads it. */
    @Query("SELECT callId, durationMs, heardAt FROM voice_notes") fun observeAll(): Flow<List<VoiceNoteInfo>>
    @Query("UPDATE voice_notes SET heardAt = :at WHERE callId = :callId AND heardAt IS NULL") suspend fun markHeard(callId: Long, at: Long)
}

/** Family who ring straight through in Strict mode (1.5.0). */
@Dao
interface FamilyDao {
    @Query("SELECT * FROM family_members ORDER BY addedAt") fun observeAll(): Flow<List<FamilyMemberEntity>>
    @Query("SELECT * FROM family_members ORDER BY addedAt") suspend fun getAll(): List<FamilyMemberEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAll(list: List<FamilyMemberEntity>): List<Long>
    @Query("DELETE FROM family_members WHERE number = :number") suspend fun delete(number: String)

    /** Adds everyone in [list] who isn't there yet, or nobody (-1) when that would pass [max]. */
    @Transaction
    suspend fun add(list: List<FamilyMemberEntity>, max: Int): Int {
        val have = getAll().mapTo(HashSet()) { it.number }
        val fresh = list.distinctBy { it.number }.filterNot { it.number in have }
        if (have.size + fresh.size > max) return -1
        insertAll(fresh)
        return fresh.size
    }
}

/** Secret vault (1.4.0). */
@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_numbers ORDER BY name COLLATE NOCASE") fun observeNumbers(): Flow<List<VaultNumberEntity>>
    @Upsert suspend fun upsertNumber(n: VaultNumberEntity)
    @Query("DELETE FROM vault_numbers WHERE number = :number") suspend fun deleteNumber(number: String)

    @Query("SELECT * FROM vault_notes ORDER BY updatedAt DESC") fun observeNotes(): Flow<List<VaultNoteEntity>>
    @Upsert suspend fun upsertNote(n: VaultNoteEntity): Long
    @Query("DELETE FROM vault_notes WHERE id = :id") suspend fun deleteNote(id: Long)

    @Query("SELECT * FROM vault_apps ORDER BY label COLLATE NOCASE") fun observeApps(): Flow<List<VaultAppEntity>>
    @Upsert suspend fun upsertApp(a: VaultAppEntity)
    @Query("DELETE FROM vault_apps WHERE packageName = :pkg") suspend fun deleteApp(pkg: String)

    @Query("DELETE FROM vault_numbers") suspend fun deleteAllNumbers()
    @Query("DELETE FROM vault_notes") suspend fun deleteAllNotes()
    @Query("DELETE FROM vault_apps") suspend fun deleteAllApps()

    /** Turning the vault off: private contacts go back to the normal tabs; notes and shortcuts are deleted. */
    @Transaction
    suspend fun clearAll() { deleteAllNumbers(); deleteAllNotes(); deleteAllApps() }
}
