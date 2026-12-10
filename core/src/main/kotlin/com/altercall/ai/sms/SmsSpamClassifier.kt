package com.altercall.ai.sms

import com.altercall.domain.Sensitivity
import kotlin.math.exp

/** CLEAN and TRANSACTIONAL are "Non-spam"; SUSPICIOUS is shown with a warning; SPAM is filtered. */
enum class SmsLabel { CLEAN, TRANSACTIONAL, SUSPICIOUS, SPAM }

enum class SenderKind { CONTACT, PHONE_NUMBER, SHORT_CODE, ALPHANUMERIC, EMAIL, UNKNOWN }

/** User rule that matched the sender, if any (allow/block rules from the Rules tab). */
enum class SmsRuleVerdict { NONE, ALLOW, BLOCK }

data class SmsSignals(
    val sender: String,
    val body: String,
    val isContact: Boolean,
    /** The user has written to this thread before: a real conversation, never auto-spam. */
    val userHasReplied: Boolean = false,
    val rule: SmsRuleVerdict = SmsRuleVerdict.NONE,
)

data class SmsVerdict(val label: SmsLabel, val score: Double, val reasons: List<String>) {
    val topReason get() = reasons.firstOrNull() ?: "No risk signals"
}

/**
 * Offline SMS spam/smishing scorer. Deterministic log-odds evidence fusion over interpretable
 * features (same style as SpamRiskEngine for calls), so every verdict has human-readable reasons.
 *
 * Financial / OTP messages are labelled TRANSACTIONAL and are never auto-filed as spam unless they
 * also carry a strong phishing signal (shortened or raw-IP link + lure). They stay on-device like
 * everything else; the notification layer hides their content on the lock screen.
 */
class SmsSpamClassifier {

    fun classify(s: SmsSignals, sensitivity: Sensitivity = Sensitivity.BALANCED): SmsVerdict {
        when (s.rule) {
            SmsRuleVerdict.BLOCK -> return SmsVerdict(SmsLabel.SPAM, 1.0, listOf("Blocked by your rule"))
            SmsRuleVerdict.ALLOW -> return SmsVerdict(SmsLabel.CLEAN, 0.0, listOf("Allowed by your rule"))
            SmsRuleVerdict.NONE -> Unit
        }
        val text = s.body.lowercase()
        val kind = senderKind(s.sender, s.isContact)
        val ev = mutableListOf<Pair<Double, String>>()

        val urls = URL.findAll(s.body).map { it.value.lowercase() }.toList()
        val shortened = urls.any { u -> SHORTENERS.any { u.contains(it) } }
        val rawIp = urls.any { RAW_IP.containsMatchIn(it) }
        val riskyTld = urls.any { u -> RISKY_TLDS.any { t -> HOST.find(u)?.groupValues?.get(1)?.endsWith(t) == true } }
        val lures = LURES.filter { text.contains(it) }
        val money = MONEY.any { text.contains(it) }
        val transactional = TRANSACTIONAL.count { text.contains(it) } >= 1 || OTP.containsMatchIn(text)

        if (urls.isNotEmpty()) ev += 0.9 to "Contains a link"
        if (shortened) ev += 1.6 to "Shortened link hides the destination"
        if (rawIp) ev += 2.2 to "Link points to a raw IP address"
        if (riskyTld) ev += 1.0 to "Link uses a domain type common in scams"
        if (lures.isNotEmpty()) ev += (0.9 * lures.size.coerceAtMost(3)) to "Pressure / lure wording (\"${lures.first()}\")"
        if (money && lures.isNotEmpty()) ev += 0.6 to "Money mentioned alongside pressure wording"
        if (CAPS_RATIO(s.body) > 0.45 && s.body.length > 20) ev += 0.5 to "Shouting (mostly capitals)"
        when (kind) {
            SenderKind.CONTACT -> ev += -4.0 to "Sender is in your contacts"
            SenderKind.EMAIL -> ev += 1.2 to "Sent from an e-mail gateway"
            SenderKind.PHONE_NUMBER -> if (urls.isNotEmpty()) ev += 0.6 to "Unknown number sending a link"
            SenderKind.ALPHANUMERIC, SenderKind.SHORT_CODE -> ev += -0.6 to "Registered business sender ID"
            SenderKind.UNKNOWN -> ev += 0.3 to "Hidden sender"
        }
        if (s.userHasReplied) ev += -3.0 to "You've replied in this conversation"

        val logit = PRIOR + ev.sumOf { it.first }
        val score = 1.0 / (1.0 + exp(-logit))
        val reasons = ev.filter { it.first > 0 }.sortedByDescending { it.first }.map { it.second }
            .ifEmpty { ev.sortedBy { it.first }.map { it.second } }

        val strongPhish = (shortened || rawIp) && lures.isNotEmpty()
        val (spamAt, suspiciousAt) = when (sensitivity) {
            Sensitivity.STRICT -> 0.55 to 0.35
            Sensitivity.BALANCED -> 0.75 to 0.5
            Sensitivity.CONTACTS_ONLY -> if (kind == SenderKind.CONTACT) 0.9 to 0.75 else 0.5 to 0.3
        }
        val label = when {
            transactional && !strongPhish && kind != SenderKind.CONTACT -> SmsLabel.TRANSACTIONAL
            score >= spamAt -> SmsLabel.SPAM
            score >= suspiciousAt -> SmsLabel.SUSPICIOUS
            else -> SmsLabel.CLEAN
        }
        val finalReasons = if (label == SmsLabel.TRANSACTIONAL) listOf("Looks like a bank / OTP / delivery alert") + reasons else reasons
        return SmsVerdict(label, score, finalReasons)
    }

    companion object {
        private const val PRIOR = -2.0

        fun senderKind(sender: String, isContact: Boolean): SenderKind {
            val t = sender.trim()
            return when {
                isContact -> SenderKind.CONTACT
                t.isEmpty() -> SenderKind.UNKNOWN
                '@' in t -> SenderKind.EMAIL
                t.any { it.isLetter() } -> SenderKind.ALPHANUMERIC
                t.count { it.isDigit() } in 3..6 -> SenderKind.SHORT_CODE
                else -> SenderKind.PHONE_NUMBER
            }
        }

        private val URL = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"]+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|in|io|co|ly|gl|me|xyz|top|click|link|info|live|shop|online|site|icu|vip|cc|tk|ru|cn)(?:/[^\s<>"]*)?)""")
        private val HOST = Regex("""^(?:https?://)?(?:www\.)?([^/:?#\s]+)""")
        private val RAW_IP = Regex("""^(?:https?://)?\d{1,3}(?:\.\d{1,3}){3}""")
        private val SHORTENERS = listOf("bit.ly", "tinyurl.", "t.co/", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "shorturl.", "ow.ly", "rebrand.ly", "s.id/", "t.ly/")
        private val RISKY_TLDS = listOf(".xyz", ".top", ".click", ".link", ".live", ".shop", ".online", ".site", ".icu", ".vip", ".tk")
        private val LURES = listOf(
            "verify your", "account suspended", "account will be", "suspended", "blocked", "kyc", "update your pan",
            "you have won", "you've won", "winner", "prize", "lottery", "claim", "free gift", "gift card", "urgent",
            "act now", "final notice", "last chance", "limited time", "click", "tap the link", "loan approved",
            "pre-approved", "refund", "delivery failed", "redelivery", "customs fee", "unpaid toll", "outstanding toll",
            "reward points", "expire today", "confirm your", "unusual activity", "electricity will be disconnected",
        )
        private val MONEY = listOf("$", "₹", "rs.", "rs ", "inr", "usd", "bitcoin", "crypto", "usdt", "investment", "earn ", "profit")
        private val TRANSACTIONAL = listOf(
            "otp", "one time password", "one-time password", "verification code", "security code", "is your code",
            "debited", "credited", "a/c", "acct", "txn", "avl bal", "available balance", "upi", "neft", "imps",
            "out for delivery", "has been delivered", "order #", "appointment",
        )
        private val OTP = Regex("""\b(code|otp|pin)\b[^0-9]{0,20}\b\d{4,8}\b|\b\d{4,8}\b[^0-9]{0,20}\b(code|otp)\b""")
        private val CAPS_RATIO: (String) -> Double = { b ->
            val letters = b.filter { it.isLetter() }
            if (letters.isEmpty()) 0.0 else letters.count { it.isUpperCase() }.toDouble() / letters.length
        }
    }
}
