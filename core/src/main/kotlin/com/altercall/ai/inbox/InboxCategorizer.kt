package com.altercall.ai.inbox

import com.altercall.ai.guard.OtpGuard
import com.altercall.ai.guard.SensitiveKind
import com.altercall.ai.guard.TacticDetector
import com.altercall.ai.guard.TextSource
import com.altercall.ai.sms.DltCategory
import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSpamClassifier

/** Smart folders of the priority inbox. */
enum class InboxCategory(val label: String) {
    PERSONAL("Personal"), TRANSACTIONS("Transactions"), OTP("OTP"), UPDATES("Updates"), PROMOTIONS("Promotions"), SPAM("Spam"),
}

/**
 * Files a conversation into one smart folder from its sender and latest text. Pure and offline.
 *
 *  - Spam keeps the classifier's verdict, except that plain marketing (a "-P" header, or sale copy
 *    with no scam tactic) goes to Promotions, so Spam is left with the dangerous ones.
 *  - A saved contact, or a thread you've replied to, is Personal.
 *  - Codes are OTP; money moved, bills, EMIs and balances are Transactions.
 *  - Other texts from businesses (deliveries, bookings, appointments) are Updates.
 */
object InboxCategorizer {

    fun categorize(sender: String, body: String, isContact: Boolean, label: SmsLabel?, userReplied: Boolean): InboxCategory {
        val lower = body.lowercase()
        val kind = SmsSpamClassifier.senderKind(sender, isContact)
        val business = kind == SenderKind.ALPHANUMERIC || kind == SenderKind.SHORT_CODE
        val dlt = if (kind == SenderKind.ALPHANUMERIC) SmsSpamClassifier.dltCategory(sender) else null
        val promo = dlt == DltCategory.PROMOTIONAL || SmsSpamClassifier.hasOptOut(lower) || SmsSpamClassifier.promoCues(lower).size >= 2

        if (label == SmsLabel.SPAM) {
            val scammy = TacticDetector.detect(body, TextSource.SMS).isNotEmpty()
            return if (promo && !scammy) InboxCategory.PROMOTIONS else InboxCategory.SPAM
        }
        if (isContact || userReplied) return InboxCategory.PERSONAL
        if (OtpGuard.kind(body) == SensitiveKind.OTP) return InboxCategory.OTP
        if (business && (MoneyParser.parse(sender, body) != null || DueParser.looksLikeDue(body) || MONEY_WORDS.any { lower.contains(it) })) {
            return InboxCategory.TRANSACTIONS
        }
        if (promo) return InboxCategory.PROMOTIONS
        return if (business) InboxCategory.UPDATES else InboxCategory.PERSONAL
    }

    private val MONEY_WORDS = listOf(
        "debited", "credited", "a/c", "avl bal", "available balance", "upi", "neft", "imps", "emi", "bill", "statement",
        "premium", "recharge of", "refund", "payment of", "txn", "transaction",
    )
}
