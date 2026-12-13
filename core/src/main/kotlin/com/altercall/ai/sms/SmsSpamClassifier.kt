package com.altercall.ai.sms

import com.altercall.domain.Sensitivity
import kotlin.math.exp

/** CLEAN and TRANSACTIONAL are "Non-spam"; SUSPICIOUS is shown with a warning; SPAM is filtered. */
enum class SmsLabel { CLEAN, TRANSACTIONAL, SUSPICIOUS, SPAM }

enum class SenderKind { CONTACT, PHONE_NUMBER, SHORT_CODE, ALPHANUMERIC, EMAIL, UNKNOWN }

/**
 * India's DLT sender-ID category. Commercial SMS arrive from headers like "AD-HDFCBK-S": a 2-letter
 * operator/circle prefix, the registered header, and (TRAI, 2025) a suffix for the message type.
 */
enum class DltCategory { PROMOTIONAL, SERVICE, TRANSACTIONAL, GOVERNMENT, UNSPECIFIED }

/** User rule that matched the sender, if any (allow/block rules from the Rules tab). */
enum class SmsRuleVerdict { NONE, ALLOW, BLOCK }

data class SmsSignals(
    val sender: String,
    val body: String,
    val isContact: Boolean,
    /** The user has written to this thread before: a real conversation, never auto-spam. */
    val userHasReplied: Boolean = false,
    val rule: SmsRuleVerdict = SmsRuleVerdict.NONE,
    /** Text pasted into Check anything: there is no sender, so sender evidence is skipped. */
    val pasted: Boolean = false,
)

data class SmsVerdict(val label: SmsLabel, val score: Double, val reasons: List<String>) {
    val topReason get() = reasons.firstOrNull() ?: "No risk signals"
}

/**
 * Offline SMS spam/smishing scorer. Deterministic log-odds evidence fusion over interpretable
 * features (same style as SpamRiskEngine for calls), so every verdict has human-readable reasons.
 * Runs in microseconds; no model file, nothing leaves the phone.
 *
 * Spam covers both scams (smishing, lures) and unsolicited promotions: the user asked for marketing
 * SMS to be filed away. Tuned for India first:
 *  - DLT headers: "-P" (promotional) is strong spam evidence; "-S"/"-T"/"-G" are strong evidence
 *    of a real service / transactional / government message.
 *  - Promotional copy ("% off", "shop now", "T&C", "STOP to 1909", …) adds up per distinct cue.
 *  - Lures: KYC/PAN blocks, electricity disconnection, lottery/KBC, part-time "task" jobs,
 *    ₹ cashback/scratch-card rewards, UPI "collect request" and "enter your UPI PIN to receive".
 *  - Brand impersonation: PhonePe / SBI / Income Tax … named next to a link that isn't theirs.
 *
 * Bank / UPI / OTP / delivery alerts are labelled TRANSACTIONAL and are never spam unless they also
 * carry a scam signal; "credited" in a lure ("₹100 cashback credited, claim now") no longer counts.
 * 1.0.6 (VERSION 3): money "credited" that must be claimed / collected / unlocked is a lure on its own,
 * with or without a link, unless it comes from a registered -S/-T/-G header.
 */
class SmsSpamClassifier {

    fun classify(s: SmsSignals, sensitivity: Sensitivity = Sensitivity.BALANCED): SmsVerdict {
        when (s.rule) {
            SmsRuleVerdict.BLOCK -> return SmsVerdict(SmsLabel.SPAM, 1.0, listOf("Blocked by your rule"))
            SmsRuleVerdict.ALLOW -> return SmsVerdict(SmsLabel.CLEAN, 0.0, listOf("Allowed by your rule"))
            SmsRuleVerdict.NONE -> Unit
        }
        val text = s.body.lowercase().replace('\n', ' ')
        val kind = senderKind(s.sender, s.isContact)
        val dlt = if (kind == SenderKind.ALPHANUMERIC) dltCategory(s.sender) else null
        val trustedSender = dlt == DltCategory.SERVICE || dlt == DltCategory.TRANSACTIONAL || dlt == DltCategory.GOVERNMENT
        val ev = mutableListOf<Pair<Double, String>>()

        val urls = URL.findAll(s.body).map { it.value.lowercase() }.toList()
        val hosts = urls.mapNotNull { HOST.find(it)?.groupValues?.get(1) }
        val shortened = urls.any { u -> SHORTENERS.any { u.contains(it) } }
        val rawIp = urls.any { RAW_IP.containsMatchIn(it) }
        val riskyTld = hosts.any { h -> RISKY_TLDS.any { h.endsWith(it) } }
        val lures = LURES.filter { text.contains(it) }
        val promos = PROMO.filter { text.contains(it) }
        val optOut = OPT_OUT.containsMatchIn(text)
        val money = MONEY.any { text.contains(it) } || AMOUNT.containsMatchIn(text)
        val upiPinScam = UPI_PIN_SCAM.containsMatchIn(text)
        val collectScam = text.contains("collect request") && (text.contains("approve") || text.contains("accept"))
        val taskScam = TASK_CHANNEL.any { text.contains(it) } && TASK_LURE.any { text.contains(it) }
        val callBack = lures.isNotEmpty() && MOBILE_IN_BODY.containsMatchIn(s.body) && kind == SenderKind.PHONE_NUMBER
        // "₹100 credited to your PhonePe wallet, claim now": money that has to be claimed, collected or
        // unlocked. A real credit or cashback never needs an action from you to arrive.
        val moneyLure = AMOUNT.containsMatchIn(text) && CREDIT_WORDS.any { text.contains(it) } && CLAIM_CUES.any { text.contains(it) }
        // A brand named next to a link that isn't the brand's own domain (and not sent from its header).
        val impersonated = if (trustedSender || hosts.isEmpty()) null else BRANDS.entries.firstOrNull { (_, b) ->
            b.mentions.any { text.contains(it) } &&
                hosts.any { h -> b.domains.none { d -> h == d || h.endsWith(".$d") } } &&
                !(kind == SenderKind.ALPHANUMERIC && s.sender.uppercase().contains(b.header))
        }?.key
        val transactional = TRANSACTIONAL.any { text.contains(it) } || OTP.containsMatchIn(text) || MASKED_ACCOUNT.containsMatchIn(text)
        // 1.3.0: named Indian scam scripts. Awareness texts ("TRAI never calls to disconnect…") share their words, so
        // they count for half and never as a hard scam signal.
        val awareness = AWARENESS.containsMatchIn(text)
        val callBackNumber = MOBILE_IN_BODY.containsMatchIn(s.body) && kind != SenderKind.CONTACT
        val scripts = SCAM_SCRIPTS.filter { it.matches(text, hosts, callBackNumber) }
        val apk = APK.containsMatchIn(text)

        if (apk && !awareness) ev += 3.5 to "Asks you to install an app file (.apk). Banks, RTO and police never send apps by SMS"
        scripts.forEach { ev += (if (awareness) it.weight / 2 else it.weight) to it.reason }
        if (urls.isNotEmpty()) ev += 0.9 to "Contains a link"
        if (shortened) ev += 1.6 to "Shortened link hides the destination"
        if (rawIp) ev += 2.2 to "Link points to a raw IP address"
        if (riskyTld) ev += 1.0 to "Link uses a domain type common in scams"
        if (impersonated != null) ev += 1.5 to "Uses $impersonated's name but links to another site"
        if (lures.isNotEmpty()) ev += (0.9 * lures.size.coerceAtMost(3)) to "Pressure / lure wording (\"${lures.first()}\")"
        if (money && lures.isNotEmpty()) ev += 0.6 to "Money mentioned alongside pressure wording"
        if (upiPinScam) ev += 4.0 to "Asks for your UPI PIN to receive money (a PIN is only ever needed to pay)"
        if (collectScam) ev += 2.5 to "Asks you to approve a UPI collect request (that sends money out)"
        if (taskScam) ev += 1.0 to "Work-from-home / task job pitched over WhatsApp or Telegram"
        if (callBack) ev += 1.0 to "Urges you to call a mobile number"
        if (moneyLure) ev += 2.5 to "Says money was credited but asks you to claim or collect it (real credits need no action)"
        if (promos.isNotEmpty()) ev += (0.7 * promos.size.coerceAtMost(4)) to "Promotional wording (\"${promos.first().trim()}\")"
        if (promos.size >= 3) ev += 0.8 to "Reads like an advertisement (${promos.size} sales phrases)"
        if (optOut) ev += 1.5 to "Marketing opt-out line (STOP / unsubscribe)"
        if (CAPS_RATIO(s.body) > 0.45 && s.body.length > 20) ev += 0.5 to "Shouting (mostly capitals)"
        if (!s.pasted) when (kind) {
            SenderKind.CONTACT -> ev += -4.0 to "Sender is in your contacts"
            SenderKind.EMAIL -> ev += 1.2 to "Sent from an e-mail gateway"
            SenderKind.PHONE_NUMBER -> {
                if (urls.isNotEmpty()) ev += 0.6 to "Unknown number sending a link"
                // Indian businesses must send from registered headers; ads from a mobile number aren't registered.
                if (promos.size >= 2) ev += 0.8 to "Advertising from a personal number"
            }
            SenderKind.ALPHANUMERIC -> when (dlt) {
                DltCategory.PROMOTIONAL -> ev += 3.5 to "Promotional sender (\"-P\" header)"
                DltCategory.SERVICE, DltCategory.TRANSACTIONAL -> ev += -2.5 to "Registered service / transactional sender"
                DltCategory.GOVERNMENT -> ev += -3.0 to "Registered government sender"
                DltCategory.UNSPECIFIED, null -> ev += -0.3 to "Registered business sender ID"
            }
            SenderKind.SHORT_CODE -> ev += -0.3 to "Short code"
            SenderKind.UNKNOWN -> ev += 0.3 to "Hidden sender"
        }
        if (s.userHasReplied) ev += -3.0 to "You've replied in this conversation"

        val logit = PRIOR + ev.sumOf { it.first }
        val score = 1.0 / (1.0 + exp(-logit))
        val reasons = ev.filter { it.first > 0 }.sortedByDescending { it.first }.map { it.second }
            .ifEmpty { ev.sortedBy { it.first }.map { it.second } }

        // A scam signal disqualifies the "Bank · OTP" label, whatever banking words the message uses.
        val scam = upiPinScam || collectScam || impersonated != null || ((shortened || rawIp) && lures.isNotEmpty()) ||
            (moneyLure && !trustedSender) || (apk && !awareness) ||
            (!trustedSender && !awareness && scripts.any { it.hard }) ||
            (lures.isNotEmpty() && !trustedSender && (urls.isNotEmpty() || kind == SenderKind.PHONE_NUMBER || kind == SenderKind.EMAIL || kind == SenderKind.UNKNOWN))
        val promotional = dlt == DltCategory.PROMOTIONAL || optOut || promos.size >= 2
        // A named scam script (TRAI disconnection, digital arrest, AnyDesk, an .apk…) from a sender that isn't a contact,
        // a conversation or a registered service header is spam even without a link: these scripts work by phone call.
        val knownScript = (apk || scripts.any { it.hard }) && !awareness && !trustedSender &&
            kind != SenderKind.CONTACT && !s.userHasReplied
        // An advert from a business sender ID (3+ sales phrases, nothing transactional) is filed as spam
        // whatever its score: unsolicited promotions belong in the Spam tab, not in Non-spam.
        val advert = promos.size >= 3 && !transactional && !trustedSender && !s.userHasReplied &&
            (kind == SenderKind.ALPHANUMERIC || kind == SenderKind.SHORT_CODE || kind == SenderKind.EMAIL)
        val (spamAt, suspiciousAt) = when (sensitivity) {
            Sensitivity.STRICT -> 0.55 to 0.35
            Sensitivity.BALANCED -> 0.75 to 0.5
            Sensitivity.CONTACTS_ONLY -> if (kind == SenderKind.CONTACT) 0.9 to 0.75 else 0.5 to 0.3
        }
        val label = when {
            transactional && !scam && !promotional && kind != SenderKind.CONTACT -> SmsLabel.TRANSACTIONAL
            // Service / transactional / government headers carry real alerts: never auto-filed as spam
            // without a hard scam signal (an impersonation or a PIN request).
            trustedSender && !scam -> if (score >= suspiciousAt) SmsLabel.SUSPICIOUS else SmsLabel.CLEAN
            score >= spamAt || advert || knownScript -> SmsLabel.SPAM
            score >= suspiciousAt -> SmsLabel.SUSPICIOUS
            else -> SmsLabel.CLEAN
        }
        val finalReasons = if (label == SmsLabel.TRANSACTIONAL) listOf("Looks like a bank / OTP / delivery alert") + reasons else reasons
        return SmsVerdict(label, score, finalReasons)
    }

    private data class Brand(val mentions: List<String>, val domains: List<String>, val header: String)

    /**
     * A named scam script: every cue group must match (whole words; a trailing `*` matches any ending). With
     * [needsContact] it only counts when the text links to a site outside [official] or gives a mobile number to call.
     */
    private class ScamScript(
        val reason: String,
        val weight: Double,
        cueGroups: List<List<String>>,
        val needsContact: Boolean = false,
        val official: List<String> = emptyList(),
        /** Disqualifies the bank / OTP label and files the text as spam with other evidence. */
        val hard: Boolean = true,
    ) {
        private val groups = cueGroups.map { g ->
            Regex("(?<![a-z0-9])(?:" + g.joinToString("|") { c ->
                if (c.endsWith("*")) Regex.escape(c.dropLast(1)) + "[a-z]*" else Regex.escape(c)
            } + ")(?![a-z0-9])")
        }

        fun matches(text: String, hosts: List<String>, callBackNumber: Boolean): Boolean {
            if (!groups.all { it.containsMatchIn(text) }) return false
            if (!needsContact) return true
            return callBackNumber || hosts.any { h -> official.none { d -> h == d || h.endsWith(".$d") } }
        }
    }

    companion object {
        private const val PRIOR = -2.0
        /** Bump when the rules change: stored messages are re-sorted once with the new rules. */
        const val VERSION = 4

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

        /** "AD-HDFCBK-S" → SERVICE, "VM-HDFCBK" → UNSPECIFIED, anything that isn't a DLT header → null. */
        fun dltCategory(sender: String): DltCategory? {
            val m = DLT.matchEntire(sender.trim().uppercase()) ?: return null
            return when (m.groupValues[1]) {
                "P" -> DltCategory.PROMOTIONAL
                "S" -> DltCategory.SERVICE
                "T" -> DltCategory.TRANSACTIONAL
                "G" -> DltCategory.GOVERNMENT
                else -> DltCategory.UNSPECIFIED
            }
        }

        /** Promotional cues in lower-cased text (used by the inbox's Promotions folder). */
        fun promoCues(lower: String): List<String> = PROMO.filter { lower.contains(it) }
        fun hasOptOut(lower: String): Boolean = OPT_OUT.containsMatchIn(lower)

        private val DLT = Regex("""^[A-Z]{2}-[A-Z0-9]{3,9}(?:-([PSTG]))?$""")
        private val URL = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"]+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|in|io|co|ly|gl|me|gy|it|to|xyz|top|click|link|info|live|shop|online|site|icu|vip|cc|tk|ru|cn)(?:/[^\s<>"]*)?)""")
        private val HOST = Regex("""^(?:https?://)?(?:www\.)?([^/:?#\s]+)""")
        private val RAW_IP = Regex("""^(?:https?://)?\d{1,3}(?:\.\d{1,3}){3}""")
        private val SHORTENERS = listOf("bit.ly", "tinyurl.", "t.co/", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "shorturl.", "ow.ly", "rebrand.ly", "s.id/", "t.ly/")
        private val RISKY_TLDS = listOf(".xyz", ".top", ".click", ".link", ".live", ".shop", ".online", ".site", ".icu", ".vip", ".tk")
        private val LURES = listOf(
            "verify your", "account suspended", "account will be", "suspended", "will be blocked", "blocked today", "kyc",
            "update your pan", "pan card", "aadhaar", "deactivated", "you have won", "you've won", "you won", "winner", "prize",
            "lottery", "kbc", "claim", "free gift", "gift card", "scratch card", "redeem", "reward", "urgent", "act now",
            "final notice", "last chance", "click", "tap the link", "before it expires", "expires soon", "expire soon",
            "scan the qr", "scan qr", "unlock your", "loan approved", "pre-approved", "refund", "delivery failed",
            "redelivery", "customs", "clearance fee", "unpaid toll", "outstanding toll", "expire today", "expiring today",
            "confirm your", "unusual activity", "will be disconnected", "power will be", "bill was not updated", "electricity officer",
            "job offer", "part time", "part-time", "work from home", "earn rs", "earn ₹", "daily income", "per day",
            "investment", "stock tips", "guaranteed return", "double your money",
            // Hinglish and Hindi (1.3.0)
            "inaam", "inam jeet", "jeet gaye", "jeeta hai", "jeete hai", "turant", "band ho jayega", "band ho jaega",
            "band kar diya jayega", "khata band", "kyc update kar", "kyc karwa", "bijli kat", "bijli kaat", "lottery lagi",
            "इनाम", "लॉटरी", "तुरंत", "बंद हो जाएगा", "बंद कर दिया जाएगा", "केवाईसी", "खाता बंद", "कट जाएगा", "क्लिक करें", "जीती है", "जीता है",
        )
        private val PROMO = listOf(
            "% off", "flat ", "sale", "offer", "discount", "cashback", "shop now", "buy now", "order now", "book now", "coupon",
            "use code", "promo code", "deal", "hurry", "valid till", "t&c", "tnc", "download the app", "install now", "best price",
            "lowest price", "exclusive", "up to ", "upto ", "free ", "bonus", "recharge now", "recharge with", "unlimited",
            "apply now", "personal loan", "instant loan", "lifetime free", "limited period", "limited time", "ends tonight",
            "ends today", "today only", "last day", "grab ", "festive", "mega ", "big billion", "new collection",
            "nearest store", "visit our store", "buy 1 get 1", "buy one get one", "play now", "deposit",
        )
        private val OPT_OUT = Regex("""\b(unsubscribe|opt[ -]?out|optout|sms stop|stop to \d{3,6}|to stop (receiving|these)|reply stop)\b""")
        /** Money words. "rs" and "inr" are matched by [AMOUNT] instead: as substrings they hit "hours " and "inrush". */
        private val MONEY = listOf("$", "₹", "usd", "bitcoin", "crypto", "usdt", "investment", "earn ", "profit", "lakh", "crore", "लाख", "करोड़")
        private val TRANSACTIONAL = listOf(
            "otp", "one time password", "one-time password", "verification code", "security code", "is your code",
            "debited", "credited", "a/c", "acct", "txn", "avl bal", "available balance", "upi", "neft", "imps", "rtgs",
            "ref no", "refno", "out for delivery", "has been delivered", "order #", "appointment", "received from",
            "successful", "is due on", "has been processed", "ओटीपी", "डेबिट", "क्रेडिट",
        )
        /** Masked account / card numbers as banks print them: "XX1234", "**1234", "A/C X1234". */
        private val MASKED_ACCOUNT = Regex("""(?i)(?:\b[x]{1,4}|\*{2,4})\d{3,4}\b""")
        private val OTP = Regex("""\b(code|otp|pin)\b[^0-9]{0,20}\b\d{4,8}\b|\b\d{4,8}\b[^0-9]{0,20}\b(code|otp)\b""")
        /** "enter your UPI PIN to receive …" / "to receive the money, enter PIN": receiving never needs a PIN. */
        private val UPI_PIN_SCAM = Regex("""(enter|share|type|use|input)\b.{0,25}\bpin\b.{0,50}\b(receive|get|accept|credit|claim)|\b(receive|get|accept|claim)\b.{0,50}\b(enter|share|type|input)\b.{0,25}\bpin\b""")
        private val TASK_CHANNEL = listOf("whatsapp", "telegram", "t.me/")
        private val TASK_LURE = listOf("job", "earn", "task", "income", "salary", "part time", "part-time", "like videos", "liking")
        /** A money amount: "₹100", "Rs.100", "Rs 1,000", "INR 500". */
        private val AMOUNT = Regex("""(₹|\brs\.?|\binr)\s?\d""")
        private val CREDIT_WORDS = listOf(
            "credited", "credit hua", "received", "cashback", "reward", "has been added", "added to your", "you won", "you have won",
            "you've won", "won ", "prize", "bonus", "deposited",
        )
        /** Actions a lure asks for before the "credited" money is yours. "Check balance" is not one: real alerts say it. */
        private val CLAIM_CUES = listOf(
            "claim", "redeem", "collect it", "collect now", "collect your", "to collect", "accept", "scratch", "unlock", "withdraw",
            "tap to", "tap here", "click", "open the link", "scan the qr", "scan qr", "before it expires", "expires today", "expiring",
        )
        /** An Indian mobile number written in the message body. */
        private val MOBILE_IN_BODY = Regex("""(?<!\d)(?:\+?91[\s-]?)?[6-9]\d{9}(?!\d)""")
        private val BRANDS = mapOf(
            "PhonePe" to Brand(listOf("phonepe", "phone pe"), listOf("phonepe.com"), "PHONPE"),
            "Paytm" to Brand(listOf("paytm"), listOf("paytm.com", "paytm.in", "paytm.me"), "PAYTM"),
            "Google Pay" to Brand(listOf("google pay", "gpay"), listOf("google.com", "pay.google.com", "g.co"), "GPAY"),
            "SBI" to Brand(listOf("sbi ", "sbi.", "state bank"), listOf("sbi.co.in", "onlinesbi.sbi", "sbi.bank.in", "sbicard.com"), "SBI"),
            "HDFC Bank" to Brand(listOf("hdfc"), listOf("hdfcbank.com", "hdfc.bank.in", "hdfcbk.io"), "HDFC"),
            "ICICI Bank" to Brand(listOf("icici"), listOf("icicibank.com", "icici.bank.in"), "ICICI"),
            "Axis Bank" to Brand(listOf("axis bank"), listOf("axisbank.com", "axis.bank.in"), "AXIS"),
            "Income Tax" to Brand(listOf("income tax", "incometax", "itr "), listOf("incometax.gov.in", "gov.in"), "CBDT"),
            "India Post" to Brand(listOf("india post", "indiapost", "speed post"), listOf("indiapost.gov.in", "gov.in"), "INPOST"),
            "Amazon" to Brand(listOf("amazon"), listOf("amazon.in", "amazon.com", "amzn.in", "amzn.to", "amzn.eu"), "AMAZON"),
            "Flipkart" to Brand(listOf("flipkart"), listOf("flipkart.com", "fkrt.it", "fkrt.co", "fkrt.cc"), "FLPKRT"),
            "Airtel" to Brand(listOf("airtel"), listOf("airtel.in", "i.airtel.in"), "AIRTEL"),
            "Jio" to Brand(listOf("jio "), listOf("jio.com", "jio.in"), "JIO"),
            "electricity board" to Brand(listOf("electricity"), listOf("gov.in", "nic.in"), "EB"),
        )
        /** "file.apk", "app.apk", or "download / install the apk". */
        private val APK = Regex("""\.apk\b|\b(download|install)\b.{0,30}\bapk\b|\bapk\b.{0,30}\b(download|install)""")
        /** Warnings from banks, police or TRAI that quote the scam to warn you about it. */
        private val AWARENESS = Regex("""\bnever (ask|asks|call|calls|send|sends|share|disconnect|block|install|arrest|join|pay|click)|\bbeware\b|\bfraud alert\b|\bbe alert\b|\breport (it|such|cyber|fraud|at|on)\b|sancharsaathi|\bchakshu\b|\bsaavdhan\b|सावधान""")
        private val GOV = listOf("gov.in", "nic.in")
        private val BANK_DOMAINS = listOf(
            "sbi.co.in", "onlinesbi.sbi", "sbicard.com", "hdfcbank.com", "icicibank.com", "axisbank.com", "kotak.com",
            "yesbank.in", "indusind.com", "bankofbaroda.in", "pnbindia.in", "americanexpress.com", "bank.in",
        )
        private val SCAM_SCRIPTS = listOf(
            ScamScript(
                "Fake traffic e-challan: real challans are paid only on parivahan.gov.in", 2.2,
                listOf(listOf("challan*", "e-challan*", "traffic fine", "traffic violation", "चालान", "rto")),
                needsContact = true, official = GOV + "parivahan.gov.in",
            ),
            ScamScript(
                "Fake TRAI / DoT disconnection threat: TRAI never disconnects numbers by SMS or call", 2.5,
                listOf(
                    listOf("trai", "department of telecom*", "telecom department", "dot officer", "telecom regulatory"),
                    listOf("disconnect*", "block*", "deactivat*", "suspend*", "band", "बंद", "illegal"),
                ),
            ),
            ScamScript(
                "Digital arrest scam: police, CBI and customs never arrest or settle cases over a call", 2.5,
                listOf(
                    listOf("digital arrest", "arrest warrant", "cbi", "ncb", "narcotics", "enforcement directorate", "cyber crime", "cybercrime",
                        "crime branch", "mumbai police", "delhi police", "money laundering", "customs officer"),
                    listOf("parcel", "courier", "fedex", "dhl", "drugs", "passport*", "aadhaar", "warrant", "video call", "skype", "arrest*", "seized"),
                ),
            ),
            ScamScript(
                "Asks you to install a screen-sharing app (AnyDesk, TeamViewer): it lets them see your OTPs and PIN", 2.5,
                listOf(listOf("anydesk", "any desk", "teamviewer", "team viewer", "quicksupport", "quick support", "rustdesk", "airdroid", "screen sharing", "screen share")),
            ),
            ScamScript(
                "Fake electricity disconnection: boards don't cut power over SMS or ask you to call a mobile", 2.0,
                listOf(
                    listOf("electricity", "bijli", "बिजली", "power supply", "power bill", "light bill", "eb bill"),
                    listOf("disconnect*", "cut", "kat", "kaat", "कट", "tonight", "not updated", "previous month", "आज रात"),
                ),
                needsContact = true, official = GOV,
            ),
            ScamScript(
                "Parcel \"on hold\" / address scam: couriers don't ask for fees or details through a link", 1.8,
                listOf(
                    listOf("parcel", "package", "courier", "shipment", "consignment", "speed post"),
                    listOf("customs", "on hold", "held", "incomplete address", "address is incomplete", "due to incomplete", "undeliver*",
                        "redeliver*", "clearance", "pending fee", "delivery fee", "update your address", "update address"),
                ),
                needsContact = true,
                official = GOV + listOf("indiapost.gov.in", "bluedart.com", "delhivery.com", "dtdc.in", "dtdc.com", "ecomexpress.in", "amazon.in",
                    "amzn.in", "flipkart.com", "xpressbees.com", "shadowfax.in", "ekartlogistics.com"),
            ),
            ScamScript(
                "Reward points \"expiring\" through a link that isn't the bank's: a common card-phishing script", 1.8,
                listOf(listOf("reward points", "rewards points", "reward point", "reward pts"), listOf("expir*", "redeem*", "today", "lapse*")),
                needsContact = true, official = BANK_DOMAINS,
            ),
            ScamScript(
                "Tax refund through a link: refunds go straight to your bank, with nothing to verify", 1.8,
                listOf(listOf("income tax refund", "tax refund", "it refund", "refund approved", "refund has been approved", "refund of rs", "refund of ₹")),
                needsContact = true, official = GOV + "incometax.gov.in",
            ),
            ScamScript(
                "Stock / IPO tips group promising guaranteed returns: the most common investment scam", 1.8,
                listOf(
                    listOf("stock market", "stock tips", "share market", "ipo", "intraday", "trading", "crypto", "forex", "vip group", "block trade"),
                    listOf("guarantee*", "assured", "profit*", "returns", "whatsapp", "telegram"),
                ),
                hard = false,
            ),
            ScamScript(
                "Paid review / like job over WhatsApp or Telegram: the task scam that ends with a \"deposit\"", 1.5,
                listOf(
                    listOf("review*", "rating*", "like video*", "liking", "youtube", "subscribe channel*", "5-star", "5 star"),
                    listOf("earn*", "salary", "income", "per day", "daily", "commission"),
                ),
                hard = false,
            ),
            ScamScript(
                "Loan with no CIBIL check or documents from an unregistered sender: often a predatory loan app", 1.2,
                listOf(listOf("loan"), listOf("no cibil", "without cibil", "cibil free", "no documents", "without documents", "no paperwork")),
                needsContact = true, hard = false,
            ),
            ScamScript(
                "Fake 5G / eSIM upgrade: operators never ask for a code or a link to upgrade a SIM", 2.0,
                listOf(listOf("5g", "esim", "e-sim", "sim upgrade", "sim swap", "sim card upgrade"), listOf("upgrade*", "activate*", "swap"),
                    listOf("code", "otp", "reply", "click", "link")),
                needsContact = true, official = listOf("jio.com", "airtel.in", "myvi.in", "bsnl.co.in"),
            ),
        )
        private val CAPS_RATIO: (String) -> Double = { b ->
            val letters = b.filter { it.isLetter() }
            if (letters.isEmpty()) 0.0 else letters.count { it.isUpperCase() }.toDouble() / letters.length
        }
    }
}
