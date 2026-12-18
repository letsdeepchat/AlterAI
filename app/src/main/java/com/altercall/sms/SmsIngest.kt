package com.altercall.sms

import kotlinx.coroutines.flow.first
import com.altercall.ai.sms.MmsNotificationInd
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsRuleVerdict
import com.altercall.ai.sms.SmsSignals
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.ai.sms.SmsVerdict
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.guard.GuardAlert
import com.altercall.guard.ScamGuard
import java.util.Calendar

/**
 * Incoming SMS/MMS → offline spam verdict → encrypted store → notification. Runs inside a
 * receiver's goAsync() window (10 s), so everything here is local and bounded: one contacts
 * lookup, an in-memory rules snapshot, a regex/log-odds classifier and one encrypted insert.
 */
class SmsIngest(
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val cc: CountryCodeProvider,
    private val notifications: SmsNotifications,
    /** 1.0.9 OTP-on-call guard; null in tests and imports. */
    private val guard: ScamGuard? = null,
    /** 1.3.0 family guardian over SMS; null in tests and imports. */
    private val guardian: com.altercall.guard.GuardianNotifier? = null,
    private val classifier: SmsSpamClassifier = SmsSpamClassifier(),
    /** 1.4.0 secret vault: texts from private contacts get a notification that names no one; null in tests and imports. */
    private val vault: com.altercall.data.repository.VaultRepository? = null,
) {
    suspend fun onSms(address: String, body: String, timestamp: Long, subId: Int): Long {
        val key = repo.threadKey(address)
        val contactName = contacts.match(address)?.displayName
        val verdict = verdict(key, address, body, contactName != null)
        // A code / UPI request / debit during a call with an unknown number: hide the code and warn full screen.
        val decision = runCatching { guard?.check(body) }.getOrNull()
        val id = repo.insert(SmsMessageEntity(
            threadKey = key, address = address, body = body, box = SmsBox.INBOX, timestamp = timestamp,
            read = false, label = verdict.label, spamScore = verdict.score, spamReason = verdict.topReason, subId = subId,
            guarded = decision != null,
        ))
        notify(key, contactName ?: address, verdict.label)
        if (decision != null) {
            guard?.raise(GuardAlert(decision, contactName ?: address, key, id, body, timestamp))
            guardian?.onGuardAlert(decision, timestamp)
        }
        return id
    }

    /** MMS bodies aren't downloaded yet: keep a visible placeholder so the user knows to check. */
    suspend fun onMmsNotification(ind: MmsNotificationInd, subId: Int): Long {
        val address = ind.from ?: "Unknown sender"
        val key = repo.threadKey(address)
        val contactName = contacts.match(address)?.displayName
        val kb = ind.messageSize?.let { " · ${(it + 1023) / 1024} KB" }.orEmpty()
        val body = "📎 Picture / group message (MMS)$kb" + (ind.subject?.let { " — \"$it\"" } ?: "") +
            "\nCallion can't download MMS yet. Open it in your previous messaging app."
        val verdict = verdict(key, address, ind.subject.orEmpty(), contactName != null)
        val id = repo.insert(SmsMessageEntity(
            threadKey = key, address = address, body = body, box = SmsBox.MMS_PLACEHOLDER, timestamp = System.currentTimeMillis(),
            read = false, label = verdict.label, spamScore = verdict.score, spamReason = verdict.topReason, subId = subId,
        ))
        notify(key, contactName ?: address, verdict.label)
        return id
    }

    /** Also used for imported history so the Spam filter works on old messages too. */
    suspend fun verdict(
        key: String, address: String, body: String, isContact: Boolean,
        replied: Boolean? = null, sticky: Boolean = true,
    ): SmsVerdict {
        val s = settings.current()
        val (rule, userLabel) = ruleFor(key, address, sticky)
        var v = classifier.classify(SmsSignals(address, body, isContact, replied ?: repo.hasReplied(key), rule), s.sensitivity)
        // Keep the user's thread label as the reason, so it still applies to the message after this one.
        if (userLabel != null) v = v.copy(reasons = listOf(userLabel))
        // Master toggle off: only the user's own block rules still apply.
        return if (!s.aiEnabled && v.label == SmsLabel.SPAM && rule != SmsRuleVerdict.BLOCK) v.copy(label = SmsLabel.CLEAN) else v
    }

    /**
     * Re-sorts stored inbound SMS with the current rules (run once per [SmsSpamClassifier.VERSION]),
     * so messages imported before a classifier update move to the right tab. Messages the user (or a
     * rule) labelled keep their label. Returns how many changed tab/label.
     */
    suspend fun reclassifyAll(): Int {
        val contactCache = HashMap<String, Boolean>()
        val repliedCache = HashMap<String, Boolean>()
        var changed = 0
        for (r in repo.inboundForReclassify()) {
            if (SmsRepository.isDecision(r.spamReason)) continue
            val isContact = contactCache.getOrPut(r.address) { contacts.match(r.address) != null }
            val replied = repliedCache.getOrPut(r.threadKey) { repo.hasReplied(r.threadKey) }
            val v = verdict(r.threadKey, r.address, r.body, isContact, replied, sticky = true)
            if (v.label != r.label || v.topReason != r.spamReason) {
                repo.setVerdict(r.id, v.label, v.score, v.topReason)
                if (v.label != r.label) changed++
            }
        }
        return changed
    }

    /** The rule that applies to this sender, and the user's own thread label if that is where it came from. */
    private suspend fun ruleFor(key: String, address: String, sticky: Boolean): Pair<SmsRuleVerdict, String?> {
        val e164 = cc.normalize(address)
        if (e164 != null) {
            val snap = rules.snapshot()
            when {
                snap.isAllowed(e164) -> return SmsRuleVerdict.ALLOW to null
                snap.isBlocked(e164) || snap.blockedPrefix(e164) != null -> return SmsRuleVerdict.BLOCK to null
                snap.allowedPrefix(e164) != null -> return SmsRuleVerdict.ALLOW to null
            }
        }
        // Sticky per-thread label (works for alphanumeric sender IDs, which rules can't express).
        if (!sticky) return SmsRuleVerdict.NONE to null
        return when (val r = repo.latestInbound(key)?.spamReason) {
            SmsRepository.USER_SPAM -> SmsRuleVerdict.BLOCK to r
            SmsRepository.USER_NOT_SPAM -> SmsRuleVerdict.ALLOW to r
            else -> SmsRuleVerdict.NONE to null
        }
    }

    private suspend fun notify(key: String, title: String, label: SmsLabel) {
        if (label == SmsLabel.SPAM) {
            val since = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
            notifications.spamFiled(repo.countSpamSince(since), title)
        } else if (vault?.let { v -> runCatching { v.privateNumbers().first().hides(key) }.getOrDefault(false) } == true) {
            notifications.privateMessage()
        } else {
            notifications.showThread(key, title, repo.recent(key))
        }
    }
}
