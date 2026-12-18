package com.altercall.data.local

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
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
    /**
     * Schema 3 (1.0.9): arrived during a call with an unknown number and holds a code or a payment request, so the
     * OTP-on-call guard hides the code in notifications and in the conversation until the user reveals it.
     */
    @ColumnInfo(defaultValue = "0") val guarded: Boolean = false,
)

/**
 * Messages › Recently deleted (schema 2, 1.0.6). A deleted message is moved here with its original id
 * (AUTOINCREMENT ids are never reused, so restoring it can't collide) and purged after 30 days.
 */
@Entity(tableName = "sms_trash", indices = [Index("threadKey"), Index("deletedAt")])
data class SmsTrashEntity(
    @PrimaryKey val id: Long,
    val threadKey: String,
    val address: String,
    val body: String,
    val box: SmsBox,
    val timestamp: Long,
    val read: Boolean,
    val label: SmsLabel,
    val spamScore: Double,
    val spamReason: String?,
    val subId: Int,
    val deliveredAt: Long?,
    val errorCode: Int?,
    val providerId: Long?,
    val deletedAt: Long,
) {
    fun restored() = SmsMessageEntity(id, threadKey, address, body, box, timestamp, read, label, spamScore, spamReason, subId, deliveredAt, errorCode, providerId)

    companion object {
        fun of(m: SmsMessageEntity, at: Long) = SmsTrashEntity(
            m.id, m.threadKey, m.address, m.body, m.box, m.timestamp, m.read, m.label, m.spamScore, m.spamReason, m.subId,
            m.deliveredAt, m.errorCode, m.providerId, at,
        )
    }
}

/** Per-conversation flags (schema 2): Messages › Favourites. */
@Entity(tableName = "thread_meta")
data class ThreadMetaEntity(
    @PrimaryKey val threadKey: String,
    @ColumnInfo(defaultValue = "0") val favourite: Boolean = false,
)

/**
 * A bulk-messaging group created in Callion (schema 2). [members] holds one "number<TAB>name" per line.
 * It is stored only in this encrypted file, like the messages themselves.
 */
@Entity(tableName = "message_groups")
data class MessageGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val members: String,
    val createdAt: Long,
)

/** Where a one-tap report went (schema 3, 1.0.9). Kept only on this phone, as the user's own record. */
@Entity(tableName = "scam_reports", indices = [Index("createdAt")])
data class ScamReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** ReportTarget name: TRAI_1909, CHAKSHU, CYBER_1930. */
    val target: String,
    /** ReportMedium name: SMS or CALL. */
    val medium: String,
    /** The number or sender ID reported. */
    val subject: String,
    val createdAt: Long,
)

/** One row of Recently deleted: a deleted conversation (or the deleted part of one). */
data class TrashThreadRow(val threadKey: String, val address: String, val snippet: String, val count: Int, val deletedAt: Long)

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
    /** 1.1.0: how many messages the user has sent in this thread (a reply makes it Personal). */
    val sent: Int = 0,
    /** 1.1.0: body of the most recent inbound message, for the smart folders and the reply nudge. */
    val inboundBody: String? = null,
    /** 1.1.0: time of the most recent inbound message. */
    val inboundAt: Long? = null,
)

/** An inbound message read for the money inbox and the bill reminders (1.1.0). */
data class InboundText(val id: Long, val threadKey: String, val address: String, val body: String, val timestamp: Long, val label: SmsLabel)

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
          (SELECT i.spamReason FROM sms_messages i WHERE i.threadKey = m.threadKey AND i.box IN ('INBOX','MMS_PLACEHOLDER') ORDER BY i.timestamp DESC, i.id DESC LIMIT 1) AS inboundReason,
          (SELECT COUNT(*) FROM sms_messages s WHERE s.threadKey = m.threadKey AND s.box = 'SENT') AS sent,
          (SELECT i.body FROM sms_messages i WHERE i.threadKey = m.threadKey AND i.box = 'INBOX' ORDER BY i.timestamp DESC, i.id DESC LIMIT 1) AS inboundBody,
          (SELECT i.timestamp FROM sms_messages i WHERE i.threadKey = m.threadKey AND i.box = 'INBOX' ORDER BY i.timestamp DESC, i.id DESC LIMIT 1) AS inboundAt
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

    // ── Edit / Manage: mark unread ──
    @Query("UPDATE sms_messages SET read = 0 WHERE id = (SELECT id FROM sms_messages WHERE threadKey = :key AND box = 'INBOX' ORDER BY timestamp DESC, id DESC LIMIT 1)")
    suspend fun markThreadUnread(key: String): Int

    // ── Recently deleted ──
    @Query("SELECT * FROM sms_messages WHERE threadKey = :key") suspend fun allInThread(key: String): List<SmsMessageEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertTrash(list: List<SmsTrashEntity>)
    @Query("SELECT * FROM sms_trash WHERE threadKey = :key") suspend fun trashInThread(key: String): List<SmsTrashEntity>
    @Query("DELETE FROM sms_trash WHERE threadKey = :key") suspend fun deleteTrashThread(key: String): Int
    @Query("DELETE FROM sms_trash") suspend fun emptyTrash(): Int
    @Query("DELETE FROM sms_trash WHERE deletedAt < :cutoff") suspend fun purgeTrashOlderThan(cutoff: Long): Int
    @Query(
        """
        SELECT t.threadKey AS threadKey, t.address AS address, t.body AS snippet,
          (SELECT COUNT(*) FROM sms_trash c WHERE c.threadKey = t.threadKey) AS count,
          (SELECT MAX(d.deletedAt) FROM sms_trash d WHERE d.threadKey = t.threadKey) AS deletedAt
        FROM sms_trash t
        WHERE t.id = (SELECT x.id FROM sms_trash x WHERE x.threadKey = t.threadKey ORDER BY x.timestamp DESC, x.id DESC LIMIT 1)
        ORDER BY deletedAt DESC
        """,
    )
    fun observeTrash(): Flow<List<TrashThreadRow>>

    /** Moves a whole conversation into Recently deleted in one transaction. */
    @Transaction
    suspend fun trashThread(key: String, at: Long): Int {
        val rows = allInThread(key)
        if (rows.isEmpty()) return 0
        insertTrash(rows.map { SmsTrashEntity.of(it, at) })
        deleteThread(key)
        return rows.size
    }

    /** Puts a deleted conversation back; rows whose providerId was re-imported meanwhile are skipped. */
    @Transaction
    suspend fun restoreThread(key: String): Int {
        val rows = trashInThread(key)
        val n = insertIgnore(rows.map { it.restored() }).count { it != -1L }
        deleteTrashThread(key)
        return n
    }

    // ── Favourites ──
    @Query("SELECT * FROM thread_meta") fun observeMeta(): Flow<List<ThreadMetaEntity>>
    @Upsert suspend fun upsertMeta(m: ThreadMetaEntity)

    // ── Groups ──
    @Query("SELECT * FROM message_groups ORDER BY name COLLATE NOCASE") fun observeGroups(): Flow<List<MessageGroupEntity>>
    @Insert suspend fun insertGroup(g: MessageGroupEntity): Long
    @Query("DELETE FROM message_groups WHERE id = :id") suspend fun deleteGroup(id: Long)

    // ── Scam Guard (schema 3) ──
    @Query("UPDATE sms_messages SET guarded = 0 WHERE id = :id") suspend fun unguard(id: Long)
    @Insert suspend fun insertReport(r: ScamReportEntity): Long
    @Query("SELECT COUNT(*) FROM scam_reports") fun observeReportCount(): Flow<Int>
    @Query("SELECT COUNT(*) FROM scam_reports WHERE subject = :subject") suspend fun reportsFor(subject: String): Int
    @Query("SELECT COUNT(*) FROM sms_messages WHERE threadKey = :key AND box = 'INBOX'") suspend fun inboundCount(key: String): Int
    @Query("SELECT COUNT(*) FROM sms_messages WHERE threadKey = :key AND box = 'INBOX' AND label = 'SPAM'") suspend fun spamCount(key: String): Int

    // ── Smart inbox (schema 4) ──
    @Query("SELECT id, threadKey, address, body, timestamp, label FROM sms_messages WHERE box = 'INBOX' AND timestamp >= :since AND label != 'SPAM' ORDER BY timestamp DESC")
    fun observeInboundSince(since: Long): Flow<List<InboundText>>
    @Query("SELECT id, threadKey, address, body, timestamp, label FROM sms_messages WHERE box = 'INBOX' AND timestamp >= :since AND label != 'SPAM' ORDER BY timestamp DESC")
    suspend fun inboundSince(since: Long): List<InboundText>
    @Query("SELECT * FROM auto_reply_rules ORDER BY startMinute, id") fun observeAutoReplies(): Flow<List<AutoReplyRuleEntity>>
    @Query("SELECT * FROM auto_reply_rules WHERE enabled = 1 ORDER BY id") suspend fun enabledAutoReplies(): List<AutoReplyRuleEntity>
    @Upsert suspend fun upsertAutoReply(r: AutoReplyRuleEntity): Long
    @Query("UPDATE auto_reply_rules SET enabled = :enabled WHERE id = :id") suspend fun setAutoReplyEnabled(id: Long, enabled: Boolean)
    @Query("DELETE FROM auto_reply_rules WHERE id = :id") suspend fun deleteAutoReply(id: Long)
    @Query("SELECT lastAt FROM auto_reply_log WHERE number = :number") suspend fun lastAutoReply(number: String): Long?
    @Upsert suspend fun logAutoReply(e: AutoReplyLogEntity)
    @Query("SELECT COUNT(*) FROM auto_reply_log WHERE lastAt >= :since") fun observeAutoRepliesSince(since: Long): Flow<Int>

    // ── Family safety (schema 5) ──
    @Query("SELECT * FROM guardians ORDER BY addedAt") fun observeGuardians(): Flow<List<GuardianEntity>>
    @Query("SELECT * FROM guardians ORDER BY addedAt") suspend fun guardians(): List<GuardianEntity>
    @Upsert suspend fun upsertGuardian(g: GuardianEntity)
    @Upsert suspend fun upsertGuardians(list: List<GuardianEntity>)

    /**
     * Adds every guardian in [list] that isn't one already, all or nothing (1.4.0, the multi-select picker). Returns
     * how many were added, or -1 when they wouldn't fit under [max] and nothing was saved.
     */
    @Transaction
    suspend fun addGuardians(list: List<GuardianEntity>, max: Int): Int {
        val existing = guardians().mapTo(HashSet()) { it.number }
        val fresh = list.filter { it.number !in existing }.distinctBy { it.number }
        if (existing.size + fresh.size > max) return -1
        if (fresh.isNotEmpty()) upsertGuardians(fresh)
        return fresh.size
    }
    @Query("DELETE FROM guardians WHERE number = :number") suspend fun deleteGuardian(number: String)
    @Insert suspend fun insertGuardianAlert(a: GuardianAlertEntity): Long
    // ── Encrypted backup (1.3.0) ──
    @Query("SELECT * FROM sms_messages WHERE box IN ('INBOX','SENT','FAILED') ORDER BY id") suspend fun backupMessages(): List<SmsMessageEntity>
    @Query("SELECT threadKey, timestamp, box, body FROM sms_messages") suspend fun messageKeys(): List<MessageKey>
    @Query("SELECT COUNT(*) AS texts, COUNT(DISTINCT threadKey) AS conversations FROM sms_messages WHERE box IN ('INBOX','SENT','FAILED')")
    fun observeBackupCounts(): Flow<BackupCounts>
    @Query("SELECT * FROM thread_meta") suspend fun allMeta(): List<ThreadMetaEntity>
    @Query("SELECT * FROM message_groups") suspend fun allGroups(): List<MessageGroupEntity>
    @Query("SELECT * FROM auto_reply_rules") suspend fun allAutoReplies(): List<AutoReplyRuleEntity>
    @Query("SELECT at FROM guardian_alerts WHERE at >= :since AND kind != 'TEST' ORDER BY at DESC") suspend fun guardianAlertsSince(since: Long): List<Long>
    @Query("SELECT * FROM guardian_alerts ORDER BY at DESC LIMIT 1") fun observeLastGuardianAlert(): Flow<GuardianAlertEntity?>
}

data class BackupCounts(val texts: Int, val conversations: Int)

/** Identity of a stored message, for skipping duplicates on restore. */
data class MessageKey(val threadKey: String, val timestamp: Long, val box: SmsBox, val body: String)

/** A family guardian (schema 5, 1.3.0): texted when Scam Guard steps in. Kept only in this encrypted file. */
@Entity(tableName = "guardians")
data class GuardianEntity(
    @PrimaryKey val number: String,
    val name: String,
    val addedAt: Long,
)

/** One alert sent to the guardians (schema 5), for the rate limit and the "last alert" line. No message content. */
@Entity(tableName = "guardian_alerts", indices = [Index("at")])
data class GuardianAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    /** SensitiveKind name, or "TEST" for the invite. */
    val kind: String,
    /** Guardian names it went to, comma-separated. */
    val sentTo: String,
)

/**
 * An auto-reply rule (schema 4, 1.1.0), e.g. "Driving" on weekdays from 6 to 7 PM. Minutes are counted from midnight;
 * [days] is a bit mask with Monday = 1 … Sunday = 64. Kept only in this encrypted file.
 */
@Entity(tableName = "auto_reply_rules")
data class AutoReplyRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val message: String,
    val startMinute: Int,
    val endMinute: Int,
    val days: Int,
    val missedCalls: Boolean,
    val texts: Boolean,
    val contactsOnly: Boolean,
    val enabled: Boolean,
)

/** When Callion last auto-replied to a number (schema 4), so one person gets at most one reply every 30 minutes. */
@Entity(tableName = "auto_reply_log")
data class AutoReplyLogEntity(
    @PrimaryKey val number: String,
    val lastAt: Long,
    val ruleName: String,
)

@Database(
    entities = [
        SmsMessageEntity::class, SmsTrashEntity::class, ThreadMetaEntity::class, MessageGroupEntity::class, ScamReportEntity::class,
        AutoReplyRuleEntity::class, AutoReplyLogEntity::class, GuardianEntity::class, GuardianAlertEntity::class,
    ],
    version = 5,
    exportSchema = true,
    // 1 → 2 (1.0.6): Recently deleted, favourites and groups (new tables only).
    // 2 → 3 (1.0.9): sms_messages.guarded (default 0) and the scam_reports table.
    // 3 → 4 (1.1.0): auto_reply_rules and auto_reply_log (new tables only).
    // 4 → 5 (1.3.0): guardians and guardian_alerts (new tables only).
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
    ],
)
abstract class MessagesDatabase : RoomDatabase() {
    abstract fun sms(): SmsDao
    companion object { const val NAME = "messages.db" }
}
