package com.altercall.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.altercall.ai.sms.SmsLabel
import kotlinx.coroutines.flow.Flow

/** Where a message sits. Mirrors Telephony.Sms.MESSAGE_TYPE_* where one exists. */
enum class SmsBox { INBOX, SENT, OUTBOX, FAILED, SCHEDULED, MMS_PLACEHOLDER }

/**
 * One SMS, stored ONLY in the SQLCipher-encrypted messages.db (not in Android's shared SMS
 * provider) unless the user explicitly exports. [threadKey] is the E.164 form of the address when
 * it parses as a phone number, otherwise the raw sender (alphanumeric IDs, short codes, e-mail).
 */
@Entity(
    tableName = "sms_messages",
    indices = [
        Index("threadKey"), Index("timestamp"), Index("box"),
        Index(value = ["providerId"], unique = true),
    ],
)
data class SmsMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadKey: String,
    val address: String,
    val body: String,
    val box: SmsBox,
    /** Received / sent time; for SCHEDULED the time it will be sent. */
    val timestamp: Long,
    val read: Boolean,
    val label: SmsLabel = SmsLabel.CLEAN,
    val spamScore: Double = 0.0,
    val spamReason: String? = null,
    val subId: Int = -1,
    val deliveredAt: Long? = null,
    val errorCode: Int? = null,
    /** _id in Telephony.Sms after import/export; unique so re-import never duplicates. */
    val providerId: Long? = null,
)

/** What re-sorting a stored inbound SMS needs. */
data class InboundRow(val id: Long, val threadKey: String, val address: String, val body: String, val label: SmsLabel, val spamReason: String?)

/** One row of the conversation list (latest message per thread + aggregates). */
data class SmsThreadRow(
    val threadKey: String,
    val address: String,
    val snippet: String,
    val lastAt: Long,
    val lastBox: SmsBox,
    val unread: Int,
    val scheduled: Int,
    /** Label of the most recent inbound message; null if the thread has none (outgoing-only). */
    val inboundLabel: SmsLabel?,
    val inboundReason: String?,
)

@Dao
interface SmsDao {
    @Insert suspend fun insert(m: SmsMessageEntity): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertIgnore(list: List<SmsMessageEntity>): List<Long>

    @Query(
        """
        SELECT m.threadKey AS threadKey, m.address AS address, m.body AS snippet, m.timestamp AS lastAt, m.box AS lastBox,
          (SELECT COUNT(*) FROM sms_messages u WHERE u.threadKey = m.threadKey AND u.box = 'INBOX' AND u.read = 0) AS unread,
          (SELECT COUNT(*) FROM sms_messages c WHERE c.threadKey = m.threadKey AND c.box = 'SCHEDULED') AS scheduled,
          (SELECT i.label FROM sms_messages i WHERE i.threadKey = m.threadKey AND i.box IN ('INBOX','MMS_PLACEHOLDER') ORDER BY i.timestamp DESC, i.id DESC LIMIT 1) AS inboundLabel,
          (SELECT i.spamReason FROM sms_messages i WHERE i.threadKey = m.threadKey AND i.box IN ('INBOX','MMS_PLACEHOLDER') ORDER BY i.timestamp DESC, i.id DESC LIMIT 1) AS inboundReason
        FROM sms_messages m
        WHERE m.id = (SELECT x.id FROM sms_messages x WHERE x.threadKey = m.threadKey ORDER BY x.timestamp DESC, x.id DESC LIMIT 1)
        ORDER BY m.timestamp DESC
        """,
    )
    fun observeThreads(): Flow<List<SmsThreadRow>>

    @Query("SELECT * FROM sms_messages WHERE threadKey = :key ORDER BY timestamp ASC, id ASC")
    fun observeThread(key: String): Flow<List<SmsMessageEntity>>

    @Query("SELECT * FROM sms_messages WHERE id = :id") suspend fun get(id: Long): SmsMessageEntity?
    @Query("SELECT * FROM sms_messages WHERE threadKey = :key AND box != 'SCHEDULED' ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recent(key: String, limit: Int): List<SmsMessageEntity>
    @Query("SELECT * FROM sms_messages WHERE threadKey = :key AND box IN ('INBOX','MMS_PLACEHOLDER') ORDER BY timestamp DESC, id DESC LIMIT 1")
    suspend fun latestInbound(key: String): SmsMessageEntity?
    @Query("SELECT COUNT(*) FROM sms_messages WHERE threadKey = :key AND box = 'SENT'") suspend fun sentCount(key: String): Int
    @Query("SELECT * FROM sms_messages WHERE box = 'SCHEDULED' ORDER BY timestamp ASC") suspend fun scheduled(): List<SmsMessageEntity>
    @Query("SELECT * FROM sms_messages WHERE providerId IS NULL AND box IN ('INBOX','SENT') ORDER BY timestamp ASC") suspend fun notExported(): List<SmsMessageEntity>

    @Query("UPDATE sms_messages SET box = :box, timestamp = :at, errorCode = :error WHERE id = :id")
    suspend fun setBox(id: Long, box: SmsBox, at: Long, error: Int?)
    @Query("UPDATE sms_messages SET deliveredAt = :at WHERE id = :id") suspend fun setDelivered(id: Long, at: Long)
    @Query("UPDATE sms_messages SET providerId = :providerId WHERE id = :id") suspend fun setProviderId(id: Long, providerId: Long)
    @Query("UPDATE sms_messages SET read = 1 WHERE threadKey = :key AND read = 0") suspend fun markThreadRead(key: String): Int
    @Query("UPDATE sms_messages SET read = 1 WHERE read = 0") suspend fun markAllRead(): Int
    @Query("UPDATE sms_messages SET label = :label, spamReason = :reason WHERE threadKey = :key AND box IN ('INBOX','MMS_PLACEHOLDER')")
    suspend fun relabelThread(key: String, label: SmsLabel, reason: String)
    @Query("SELECT id, threadKey, address, body, label, spamReason FROM sms_messages WHERE box = 'INBOX'")
    suspend fun inboundForReclassify(): List<InboundRow>
    @Query("UPDATE sms_messages SET label = :label, spamScore = :score, spamReason = :reason WHERE id = :id")
    suspend fun setVerdict(id: Long, label: SmsLabel, score: Double, reason: String)

    @Query("DELETE FROM sms_messages WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM sms_messages WHERE threadKey = :key") suspend fun deleteThread(key: String)
    @Query("DELETE FROM sms_messages WHERE threadKey IN (SELECT DISTINCT threadKey FROM sms_messages WHERE box = 'INBOX' AND label = 'SPAM') AND (SELECT COUNT(*) FROM sms_messages s WHERE s.threadKey = sms_messages.threadKey AND s.box = 'SENT') = 0")
    suspend fun deleteSpamThreads(): Int
    @Query("DELETE FROM sms_messages WHERE label = 'SPAM' AND timestamp < :cutoff") suspend fun purgeSpamOlderThan(cutoff: Long): Int

    @Query("SELECT COUNT(*) FROM sms_messages WHERE box = 'INBOX' AND label = 'SPAM' AND timestamp >= :since")
    fun observeSpamSince(since: Long): Flow<Int>
    @Query("SELECT COUNT(*) FROM sms_messages WHERE box = 'INBOX' AND label = 'SPAM' AND timestamp >= :since")
    suspend fun countSpamSince(since: Long): Int
    @Query("SELECT COUNT(*) FROM sms_messages WHERE box = 'INBOX' AND read = 0 AND label != 'SPAM'")
    fun observeUnread(): Flow<Int>
}

@Database(entities = [SmsMessageEntity::class], version = 1, exportSchema = true)
abstract class MessagesDatabase : RoomDatabase() {
    abstract fun sms(): SmsDao
    companion object { const val NAME = "messages.db" }
}
