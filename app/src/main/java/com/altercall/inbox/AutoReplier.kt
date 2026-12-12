package com.altercall.inbox

import android.util.Log
import com.altercall.ai.inbox.AutoReplyPolicy
import com.altercall.ai.inbox.AutoReplyTrigger
import com.altercall.ai.sms.SmsLabel
import com.altercall.data.local.SmsBox
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.sms.SmsSender
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sends the user's auto-reply ("I'm driving, I'll call you back") to a missed call or a text, during the times the user
 * set. Runs entirely on the phone: the reply is an ordinary SMS from the user's number, sent only while Callion is the
 * default SMS app. [AutoReplyPolicy] keeps it conservative: phone numbers only, contacts only unless the rule says
 * otherwise, never to spam or blocked numbers, and one reply per person every 30 minutes.
 */
@Singleton
class AutoReplier @Inject constructor(
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
    private val rules: RuleRepository,
    private val cc: CountryCodeProvider,
    private val roles: RoleHelper,
    private val sender: SmsSender,
) {
    /** Serialises decisions so a call and a text from the same person a second apart can't both get a reply. */
    private val lock = Mutex()

    /** After [SmsIngest] stored an incoming text with id [messageId]. */
    suspend fun onText(messageId: Long) {
        val m = repo.get(messageId) ?: return
        if (m.box != SmsBox.INBOX) return
        val risky = m.label == SmsLabel.SPAM || m.label == SmsLabel.SUSPICIOUS
        maybeReply(AutoReplyTrigger.TEXT, m.address, risky)
    }

    /** After a call that rang and wasn't answered. [risky] when it was screened or blocked rather than allowed to ring. */
    suspend fun onMissedCall(number: String?, risky: Boolean) {
        if (number.isNullOrBlank()) return
        maybeReply(AutoReplyTrigger.MISSED_CALL, number, risky)
    }

    private suspend fun maybeReply(trigger: AutoReplyTrigger, address: String, risky: Boolean) = runCatching {
        if (!roles.isHeld(AppRole.SMS)) return@runCatching
        val now = System.currentTimeMillis()
        val enabled = repo.enabledAutoReplies().ifEmpty { return@runCatching }
        val rule = enabled.firstOrNull { r ->
            r.message.isNotBlank() && AutoReplyPolicy.isActive(r, now) &&
                (if (trigger == AutoReplyTrigger.TEXT) r.texts else r.missedCalls)
        } ?: return@runCatching
        val e164 = cc.normalize(address)
        val blocked = e164 != null && rules.snapshot().let { it.isBlocked(e164) || it.blockedPrefix(e164) != null }
        val isContact = contacts.match(address) != null
        val key = repo.threadKey(address)
        lock.withLock {
            if (!AutoReplyPolicy.shouldReply(rule, trigger, address, isContact, risky || blocked, repo.lastAutoReply(key), now)) return@withLock
            // Log first: if sending throws, we still don't retry-spam the person.
            repo.logAutoReply(key, now, rule.name)
            sender.send(address, AutoReplyPolicy.text(rule))
        }
    }.onFailure { Log.w(TAG, "auto-reply failed", it) }

    private companion object { const val TAG = "AutoReplier" }
}
