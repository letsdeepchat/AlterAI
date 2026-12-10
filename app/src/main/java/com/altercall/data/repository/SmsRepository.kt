package com.altercall.data.repository

import com.altercall.ai.sms.SmsLabel
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.local.MessagesDatabase
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.local.SmsThreadRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow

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

    companion object {
        /** spamReason values written when the user labels a thread; they act as sticky per-sender rules. */
        const val USER_SPAM = "Marked as spam by you"
        const val USER_NOT_SPAM = "Marked as not spam by you"
        /** Reasons that record a decision (the user's or a rule's): re-sorting never overrides them. */
        fun isDecision(reason: String?) = reason == USER_SPAM || reason == USER_NOT_SPAM ||
            reason == "Blocked by your rule" || reason == "Allowed by your rule"
    }
}
