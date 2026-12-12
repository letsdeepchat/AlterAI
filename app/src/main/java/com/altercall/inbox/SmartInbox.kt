package com.altercall.inbox

import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.ai.inbox.DueInThread
import com.altercall.ai.inbox.DueParser
import com.altercall.ai.inbox.InboxCategorizer
import com.altercall.ai.inbox.InboxCategory
import com.altercall.ai.inbox.MoneyDedupe
import com.altercall.ai.inbox.MoneyParser
import com.altercall.ai.inbox.MoneyTxn
import com.altercall.ai.inbox.Nudge
import com.altercall.ai.inbox.NudgeEngine
import com.altercall.ai.inbox.NudgeThread
import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.data.local.InboundText
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsThreadRow
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.SmsRepository
import kotlinx.coroutines.flow.first
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** A debit or credit read from a stored text, with where it came from. */
data class MoneyItem(val messageId: Long, val threadKey: String, val sender: String, val at: Long, val txn: MoneyTxn)

/**
 * The 1.1.0 smart inbox, on the phone: smart folders, the money inbox and the "Needs you" nudges, all computed from the
 * encrypted messages.db by the pure parsers in :core. Nothing leaves the device.
 */
@Singleton
class SmartInbox @Inject constructor(
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
) {
    private data class Cached(val signature: String, val category: InboxCategory)
    private val categories = ConcurrentHashMap<String, Cached>()
    private val money = ConcurrentHashMap<Long, MoneyTxn>()
    private val notMoney: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** Files one conversation; cached until its latest inbound text, label, contact or reply state changes. */
    fun category(row: SmsThreadRow, contactName: String?): InboxCategory {
        val body = row.inboundBody ?: row.snippet
        val replied = row.sent > 0
        val sig = "${row.inboundAt}|${row.inboundLabel}|${contactName != null}|$replied|${body.hashCode()}"
        categories[row.threadKey]?.takeIf { it.signature == sig }?.let { return it.category }
        val c = InboxCategorizer.categorize(row.address, body, contactName != null, row.inboundLabel, replied)
        categories[row.threadKey] = Cached(sig, c)
        return c
    }

    /** Money moved, newest first, from texts sent by banks, cards, UPI apps and wallets; a bank alert and a UPI app's note for one payment count once. */
    fun moneyFrom(inbound: List<InboundText>): List<MoneyItem> {
        val items = inbound.mapNotNull { m ->
            if (m.label == SmsLabel.SPAM) return@mapNotNull null
            // ConcurrentHashMap can't hold null: remember "not a transaction" as an absent parse result instead.
            val txn = if (m.id in notMoney) null else money[m.id] ?: MoneyParser.parse(m.address, m.body).also { t ->
                if (t == null) notMoney += m.id else money[m.id] = t
            }
            txn?.let { MoneyItem(m.id, m.threadKey, m.address, m.timestamp, it) }
        }
        return MoneyDedupe.dedupe(items, { it.at }, { it.threadKey }, { it.txn }).sortedByDescending { it.at }
    }

    /** "Needs you": bills due in the next few days and personal texts still waiting for a reply. */
    fun nudgesFrom(threads: List<SmsThreadRow>, inbound: List<InboundText>, now: Long, tz: TimeZone = TimeZone.getDefault(), limit: Int = 5): List<Nudge> {
        val nudgeThreads = threads.filter { it.inboundLabel != SmsLabel.SPAM && it.inboundLabel != SmsLabel.SUSPICIOUS }.map { t ->
            val name = contacts.match(t.address)?.displayName
            val phone = SmsSpamClassifier.senderKind(t.address, name != null) == SenderKind.PHONE_NUMBER || name != null
            NudgeThread(
                threadKey = t.threadKey, name = name ?: t.address,
                personal = phone && (name != null || t.sent > 0),
                lastInbound = t.lastBox == SmsBox.INBOX, lastAt = t.lastAt, lastBody = t.snippet,
            )
        }
        val dues = inbound.asSequence()
            .filter { it.label != SmsLabel.SPAM && it.label != SmsLabel.SUSPICIOUS }
            .filter { SmsSpamClassifier.senderKind(it.address, false).let { k -> k == SenderKind.ALPHANUMERIC || k == SenderKind.SHORT_CODE } }
            .mapNotNull { m -> DueParser.parse(m.body, m.timestamp, tz)?.let { DueInThread(m.threadKey, senderName(m.address, m.body), it, m.timestamp) } }
            .toList()
        return NudgeEngine.compute(now, nudgeThreads, dues, tz, limit)
    }

    /** Reads the store once (for the morning reminder, which runs without the UI). */
    suspend fun nudgesNow(now: Long = System.currentTimeMillis()): List<Nudge> =
        nudgesFrom(repo.observeThreads().first(), repo.inboundSince(now - DUE_LOOKBACK_MS), now)

    companion object {
        /** Bill reminders usually come one to three weeks ahead; look back a little further. */
        const val DUE_LOOKBACK_MS = 35L * 86_400_000L

        /** "HDFC Bank" for HDFCBK headers, else the sender ID without its DLT prefix and suffix. */
        fun senderName(address: String, body: String): String =
            VerifiedDirectory.senderFor(address)?.name
                ?: Regex("^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[PSTG])?$").find(address.trim().uppercase())?.groupValues?.get(1)
                ?: VerifiedDirectory.claimedOrg(body)?.name.takeIf { SmsSpamClassifier.senderKind(address, false) != SenderKind.PHONE_NUMBER }
                ?: address
    }
}
