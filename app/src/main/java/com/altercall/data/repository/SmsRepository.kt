package com.altercall.data.repository

import com.altercall.ai.guard.Guardian
import com.altercall.ai.inbox.AutoReplyRule
import com.altercall.data.local.GuardianAlertEntity
import com.altercall.data.local.GuardianEntity
import androidx.room.withTransaction
import com.altercall.ai.sms.SmsLabel
import com.altercall.data.local.AutoReplyLogEntity
import com.altercall.data.local.AutoReplyRuleEntity
import com.altercall.data.local.InboundText
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.MessageGroupEntity
import com.altercall.data.local.ThreadMetaEntity
import com.altercall.data.local.TrashThreadRow
import com.altercall.data.local.MessagesDatabase
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.local.SmsThreadRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Encrypted local message store (messages.db). The single source of truth for the Messages tab. */
@OptIn(ExperimentalCoroutinesApi::class)
class SmsRepository(private val holder: DatabaseHolder, private val cc: CountryCodeProvider) {

    private fun <T> dbFlow(block: suspend (MessagesDatabase) -> Flow<T>): Flow<T> =
        flow { emit(holder.messages()) }.flatMapLatest { block(it) }
    private suspend fun dao() = holder.messages().sms()

    /** E.164 for phone numbers so "+1 415…" and "(415)…" share a thread; raw text for sender IDs. */
    fun threadKey(address: String): String = cc.normalize(address) ?: address.trim()

    fun observeThreads(): Flow<List<SmsThreadRow>> = dbFlow { it.sms().observeThreads() }
    fun observeThread(key: String): Flow<List<SmsMessageEntity>> = dbFlow { it.sms().observeThread(key) }
    fun observeSpamSince(since: Long): Flow<Int> = dbFlow { it.sms().observeSpamSince(since) }
    fun observeUnread(): Flow<Int> = dbFlow { it.sms().observeUnread() }

    suspend fun insert(m: SmsMessageEntity): Long = dao().insert(m)
    suspend fun insertImported(list: List<SmsMessageEntity>): Int = dao().insertIgnore(list).count { it != -1L }
    suspend fun get(id: Long) = dao().get(id)
    suspend fun recent(key: String, limit: Int = 6) = dao().recent(key, limit)
    suspend fun latestInbound(key: String) = dao().latestInbound(key)
    suspend fun hasReplied(key: String) = dao().sentCount(key) > 0
    suspend fun countSpamSince(since: Long) = dao().countSpamSince(since)
    suspend fun scheduled() = dao().scheduled()
    suspend fun notExported() = dao().notExported()

    suspend fun setBox(id: Long, box: SmsBox, at: Long = System.currentTimeMillis(), error: Int? = null) = dao().setBox(id, box, at, error)
    suspend fun setDelivered(id: Long, at: Long = System.currentTimeMillis()) = dao().setDelivered(id, at)
    suspend fun setProviderId(id: Long, providerId: Long) = dao().setProviderId(id, providerId)
    suspend fun markThreadRead(key: String) = dao().markThreadRead(key)
    suspend fun markAllRead() = dao().markAllRead()
    suspend fun relabelThread(key: String, label: SmsLabel, reason: String) = dao().relabelThread(key, label, reason)
    suspend fun inboundForReclassify() = dao().inboundForReclassify()
    suspend fun setVerdict(id: Long, label: SmsLabel, score: Double, reason: String) = dao().setVerdict(id, label, score, reason)
    suspend fun delete(id: Long) = dao().delete(id)
    suspend fun deleteThread(key: String) = dao().deleteThread(key)
    suspend fun deleteSpamThreads() = dao().deleteSpamThreads()
    suspend fun purgeSpamOlderThan(cutoff: Long) = dao().purgeSpamOlderThan(cutoff)

    // ── Edit / Manage, Favourites, Recently deleted, Groups (1.0.6) ──
    suspend fun markThreadUnread(key: String) = dao().markThreadUnread(key)
    /** Moves the conversation to Recently deleted (kept [TRASH_DAYS] days). */
    suspend fun trashThread(key: String) = dao().trashThread(key, System.currentTimeMillis())
    suspend fun restoreThread(key: String) = dao().restoreThread(key)
    suspend fun deleteForever(key: String) = dao().deleteTrashThread(key)
    suspend fun emptyTrash() = dao().emptyTrash()
    suspend fun purgeTrash(now: Long = System.currentTimeMillis()) = dao().purgeTrashOlderThan(now - TRASH_DAYS * 86_400_000L)
    fun observeTrash(): Flow<List<TrashThreadRow>> = dbFlow { it.sms().observeTrash() }

    fun observeFavourites(): Flow<List<ThreadMetaEntity>> = dbFlow { it.sms().observeMeta() }
    suspend fun setFavourite(key: String, favourite: Boolean) = dao().upsertMeta(ThreadMetaEntity(key, favourite))

    fun observeGroups(): Flow<List<MessageGroupEntity>> = dbFlow { it.sms().observeGroups() }
    suspend fun addGroup(name: String, members: List<Pair<String, String>>) = dao().insertGroup(
        MessageGroupEntity(name = name.trim().take(60), members = encodeMembers(members), createdAt = System.currentTimeMillis()),
    )
    suspend fun deleteGroup(id: Long) = dao().deleteGroup(id)

    // ── Scam Guard (1.0.9) ──
    suspend fun unguard(id: Long) = dao().unguard(id)
    suspend fun logReport(target: String, medium: String, subject: String) =
        dao().insertReport(com.altercall.data.local.ScamReportEntity(target = target, medium = medium, subject = subject.trim(), createdAt = System.currentTimeMillis()))
    fun observeReportCount(): Flow<Int> = dbFlow { it.sms().observeReportCount() }
    suspend fun reportsFor(subject: String) = dao().reportsFor(subject.trim())
    suspend fun inboundCount(key: String) = dao().inboundCount(key)
    suspend fun spamCount(key: String) = dao().spamCount(key)

    // ── Smart inbox (1.1.0) ──
    fun observeInboundSince(since: Long): Flow<List<InboundText>> = dbFlow { it.sms().observeInboundSince(since) }
    suspend fun inboundSince(since: Long) = dao().inboundSince(since)
    fun observeAutoReplies(): Flow<List<AutoReplyRule>> = dbFlow { db -> db.sms().observeAutoReplies().map { list -> list.map { it.toRule() } } }
    suspend fun enabledAutoReplies(): List<AutoReplyRule> = dao().enabledAutoReplies().map { it.toRule() }
    suspend fun saveAutoReply(r: AutoReplyRule): Long = dao().upsertAutoReply(r.toEntity())
    suspend fun setAutoReplyEnabled(id: Long, enabled: Boolean) = dao().setAutoReplyEnabled(id, enabled)
    suspend fun deleteAutoReply(id: Long) = dao().deleteAutoReply(id)
    suspend fun lastAutoReply(number: String) = dao().lastAutoReply(number)
    suspend fun logAutoReply(number: String, at: Long, rule: String) = dao().logAutoReply(AutoReplyLogEntity(number, at, rule))
    fun observeAutoRepliesSince(since: Long): Flow<Int> = dbFlow { it.sms().observeAutoRepliesSince(since) }

    // ── Family safety (1.3.0) ──
    fun observeGuardians(): Flow<List<Guardian>> = dbFlow { db -> db.sms().observeGuardians().map { l -> l.map { Guardian(it.number, it.name) } } }
    suspend fun guardians(): List<Guardian> = dao().guardians().map { Guardian(it.number, it.name) }
    suspend fun addGuardian(g: Guardian) = dao().upsertGuardian(GuardianEntity(threadKey(g.number), g.name.trim().ifEmpty { g.number.trim() }, System.currentTimeMillis()))

    /**
     * Saves [list] in one transaction (the multi-select picker): all of them or none. Numbers are stored by their
     * E.164 key, so one already saved in another format isn't added twice. Returns how many were added, or -1 when
     * they would take the list past [GuardianAlerts.MAX_GUARDIANS].
     */
    suspend fun addGuardians(list: List<Guardian>): Int {
        val now = System.currentTimeMillis()
        // addedAt orders the list: keep the order the user picked them in.
        val rows = list.mapIndexed { i, g -> GuardianEntity(threadKey(g.number), g.name.trim().ifEmpty { g.number.trim() }, now + i) }
        return dao().addGuardians(rows, com.altercall.ai.guard.GuardianAlerts.MAX_GUARDIANS)
    }
    suspend fun removeGuardian(number: String) = dao().deleteGuardian(number)
    suspend fun logGuardianAlert(kind: String, sentTo: List<String>, at: Long = System.currentTimeMillis()) =
        dao().insertGuardianAlert(GuardianAlertEntity(at = at, kind = kind, sentTo = sentTo.joinToString(", ")))
    suspend fun guardianAlertsSince(since: Long) = dao().guardianAlertsSince(since)
    fun observeLastGuardianAlert(): Flow<GuardianAlertEntity?> = dbFlow { it.sms().observeLastGuardianAlert() }

    // ── Encrypted backup (1.3.0) ──
    fun observeBackupCounts() = dbFlow { it.sms().observeBackupCounts() }
    suspend fun backupSnapshot() = dao().let { d ->
        BackupSnapshot(d.backupMessages(), d.allMeta(), d.allGroups(), d.guardians(), d.allAutoReplies())
    }

    /**
     * Adds what the backup has and this phone doesn't. Messages already here (same conversation, time, box and text)
     * are skipped, so restoring twice changes nothing. Returns how many messages were added, in how many conversations.
     */
    suspend fun restore(b: BackupSnapshot): Pair<Int, Int> {
        val db = holder.messages()
        return db.withTransaction {
            val d = db.sms()
            val have = d.messageKeys().mapTo(HashSet()) { "${it.threadKey}|${it.timestamp}|${it.box}|${it.body.hashCode()}" }
            val fresh = b.messages.filter { have.add("${it.threadKey}|${it.timestamp}|${it.box}|${it.body.hashCode()}") }
                // ids and Android SMS-store ids belong to the old phone
                .map { it.copy(id = 0, providerId = null) }
            fresh.chunked(500).forEach { d.insertIgnore(it) }
            b.meta.forEach { d.upsertMeta(it) }
            val groupNames = d.allGroups().mapTo(HashSet()) { it.name.lowercase() }
            b.groups.filter { groupNames.add(it.name.lowercase()) }.forEach { d.insertGroup(it.copy(id = 0)) }
            val guardians = d.guardians()
            b.guardians.filter { g -> guardians.none { it.number == g.number } }
                .take((com.altercall.ai.guard.GuardianAlerts.MAX_GUARDIANS - guardians.size).coerceAtLeast(0))
                .forEach { d.upsertGuardian(it) }
            val rules = d.allAutoReplies().mapTo(HashSet()) { it.name.lowercase() }
            b.autoReplies.filter { rules.add(it.name.lowercase()) }.forEach { d.upsertAutoReply(it.copy(id = 0)) }
            fresh.size to fresh.mapTo(HashSet()) { it.threadKey }.size
        }
    }

    companion object {
        const val TRASH_DAYS = 30

        /** Group members as "number<TAB>name" lines; tabs and newlines in names are flattened. */
        fun encodeMembers(members: List<Pair<String, String>>) =
            members.joinToString("\n") { (number, name) -> number.trim() + "\t" + name.replace('\t', ' ').replace('\n', ' ').trim() }

        fun decodeMembers(s: String): List<Pair<String, String>> = s.lines().filter { it.isNotBlank() }.map { line ->
            val number = line.substringBefore('\t').trim()
            number to line.substringAfter('\t', "").trim().ifEmpty { number }
        }

        /** spamReason values written when the user labels a thread; they act as sticky per-sender rules. */
        const val USER_SPAM = "Marked as spam by you"
        const val USER_NOT_SPAM = "Marked as not spam by you"
        /** Reasons that record a decision (the user's or a rule's): re-sorting never overrides them. */
        fun isDecision(reason: String?) = reason == USER_SPAM || reason == USER_NOT_SPAM ||
            reason == "Blocked by your rule" || reason == "Allowed by your rule"

        fun AutoReplyRuleEntity.toRule() = AutoReplyRule(id, name, message, startMinute, endMinute, days, missedCalls, texts, contactsOnly, enabled)
        fun AutoReplyRule.toEntity() = AutoReplyRuleEntity(id, name.trim(), message.trim(), startMinute, endMinute, days, missedCalls, texts, contactsOnly, enabled)
    }
}

/** Everything an encrypted backup carries from the messages store. */
data class BackupSnapshot(
    val messages: List<SmsMessageEntity>,
    val meta: List<ThreadMetaEntity>,
    val groups: List<MessageGroupEntity>,
    val guardians: List<GuardianEntity>,
    val autoReplies: List<AutoReplyRuleEntity>,
)
