package com.altercall.sms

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
    private val classifier: SmsSpamClassifier = SmsSpamClassifier(),
) {
    suspend fun onSms(address: String, body: String, timestamp: Long, subId: Int): Long {
        val key = repo.threadKey(address)
        val contactName = contacts.match(address)?.displayName
        val verdict = verdict(key, address, body, contactName != null)
        val id = repo.insert(SmsMessageEntity(
            threadKey = key, address = address, body = body, box = SmsBox.INBOX, timestamp = timestamp,
            read = false, label = verdict.label, spamScore = verdict.score, spamReason = verdict.topReason, subId = subId,
        ))
        notify(key, contactName ?: address, verdict.label)
        return id
    }

    /** MMS bodies aren't downloaded yet: keep a visible placeholder so the user knows to check. */
    suspend fun onMmsNotification(ind: MmsNotificationInd, subId: Int): Long {
        val address = ind.from ?: "Unknown sender"
        val key = repo.threadKey(address)
        val contactName = contacts.match(address)?.displayName
        val kb = ind.messageSize?.let { " · ${(it + 1023) / 1024} KB" }.orEmpty()
        val body = "📎 Picture / group message (MMS)$kb" + (ind.subject?.let { " — \"$it\"" } ?: "") +
            "\nCallionAI can't download MMS yet. Open it in your previous messaging app."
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
        val rule = ruleFor(key, address, sticky)
        val v = classifier.classify(SmsSignals(address, body, isContact, replied ?: repo.hasReplied(key), rule), s.sensitivity)
        // Master toggle off: only the user's own block rules still apply.
        return if (!s.aiEnabled && v.label == SmsLabel.SPAM && rule != SmsRuleVerdict.BLOCK) v.copy(label = SmsLabel.CLEAN) else v
    }

    private suspend fun ruleFor(key: String, address: String, sticky: Boolean): SmsRuleVerdict {
        val e164 = cc.normalize(address)
        if (e164 != null) {
            val snap = rules.snapshot()
            when {
                snap.isAllowed(e164) -> return SmsRuleVerdict.ALLOW
                snap.isBlocked(e164) || snap.blockedPrefix(e164) != null -> return SmsRuleVerdict.BLOCK
                snap.allowedPrefix(e164) != null -> return SmsRuleVerdict.ALLOW
            }
        }
        // Sticky per-thread label (works for alphanumeric sender IDs, which rules can't express).
        if (!sticky) return SmsRuleVerdict.NONE
        return when (repo.latestInbound(key)?.spamReason) {
            SmsRepository.USER_SPAM -> SmsRuleVerdict.BLOCK
            SmsRepository.USER_NOT_SPAM -> SmsRuleVerdict.ALLOW
            else -> SmsRuleVerdict.NONE
        }
    }

    private suspend fun notify(key: String, title: String, label: SmsLabel) {
        if (label == SmsLabel.SPAM) {
            val since = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
            notifications.spamFiled(repo.countSpamSince(since), title)
        } else {
            notifications.showThread(key, title, repo.recent(key))
        }
    }
}
