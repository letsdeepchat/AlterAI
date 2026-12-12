package com.altercall.ai.guard

/**
 * Manipulation tactics that scams use, whatever number they come from. Fresh SIMs beat number databases;
 * the script doesn't change: an authority, a threat, a deadline, a secret, a payment.
 *
 * [weight] is the log-odds a tactic adds in [RiskExplainer]. Combinations add more (see there).
 */
enum class ScamTactic(val label: String, val weight: Double) {
    AUTHORITY("Authority claim", 1.3),
    THREAT("Threat", 1.2),
    URGENCY("Urgency", 0.8),
    SECRET_REQUEST("Secret request", 2.4),
    ISOLATION("Isolation", 1.6),
    MONEY_REQUEST("Money request", 1.3),
    REMOTE_ACCESS("Remote-access app", 2.2),
    REWARD("Too-good reward", 0.9),
    IMPERSONATION("Impersonation", 0.8),
}

/** Where the text came from. A real OTP text says "OTP" too, so texts need a request ("share the OTP"), speech doesn't. */
enum class TextSource { SMS, SPEECH, PASTED }

/** One detected tactic and the words that triggered it. [detail] narrows the label, e.g. "OTP" for a secret request. */
data class TacticHit(val tactic: ScamTactic, val cue: String, val detail: String? = null) {
    val label: String get() = if (detail != null) "${tactic.label} ($detail)" else tactic.label
}

/**
 * Lexicon-based tactic detector for English, romanised Hindi (Hinglish) and Devanagari Hindi.
 * Deterministic and explainable: every hit carries the phrase that matched. Runs in microseconds.
 */
object TacticDetector {

    private class Cue(val phrase: String, val speechOnly: Boolean = false, val detail: String? = null) {
        val regex: Regex? = if (phrase.any { it in 'a'..'z' }) Regex("(?<![a-z0-9])" + Regex.escape(phrase) + "(?![a-z0-9])") else null
        fun find(text: String): Boolean = regex?.containsMatchIn(text) ?: text.contains(phrase)
    }

    private fun cues(vararg p: String) = p.map { Cue(it) }
    private fun speech(vararg p: String) = p.map { Cue(it, speechOnly = true) }

    private val LEXICON: Map<ScamTactic, List<Cue>> = mapOf(
        ScamTactic.AUTHORITY to cues(
            "police", "cbi", "crime branch", "cyber cell", "cyber crime department", "narcotics", "ncb", "customs officer",
            "customs department", "enforcement directorate", "ed officer", "income tax officer", "income tax department",
            "reserve bank", "rbi officer", "rbi department", "trai", "department of telecom", "dot officer", "telecom department",
            "court", "judge", "magistrate", "supreme court", "high court", "inspector", "government officer", "ministry",
            "senior officer", "investigation officer", "ips officer", "interpol", "headquarters",
            // Hinglish
            "police station se", "thane se", "thana", "adhikari", "sarkari officer", "court se",
            // Devanagari
            "पुलिस", "सीबीआई", "अधिकारी", "कोर्ट", "थाना", "थाने", "इंस्पेक्टर",
        ),
        ScamTactic.THREAT to cues(
            "arrest", "arrested", "arrest warrant", "warrant", "digital arrest", "legal action", "fir", "case registered",
            "case against you", "jail", "prison", "account will be blocked", "account has been blocked", "account blocked",
            "account will be suspended", "account suspended", "sim will be blocked", "number will be blocked",
            "number will be disconnected", "will be disconnected", "power will be cut", "electricity will be cut", "penalty",
            "money laundering", "drugs found", "illegal parcel", "parcel contains", "seized", "blacklisted",
            // Hinglish
            "giraftaar", "giraftar", "girftar", "jail ho", "band ho jayega", "block ho jayega", "block kar diya jayega",
            "case darj", "kanooni karyawahi", "bijli kat",
            // Devanagari
            "गिरफ्तार", "जेल", "बंद हो जाएगा", "ब्लॉक हो जाएगा", "कानूनी कार्रवाई", "मुकदमा",
        ),
        ScamTactic.URGENCY to cues(
            "immediately", "urgent", "urgently", "right now", "within 24 hours", "within 2 hours", "within one hour",
            "within 1 hour", "within 30 minutes", "within 10 minutes", "today itself", "last chance", "final notice",
            "final warning", "expires today", "expiring today", "before it expires", "act now", "asap", "hurry",
            "don't delay", "do not delay", "in 10 minutes", "tonight", "before 9 pm",
            // Hinglish
            "turant", "jaldi", "abhi ke abhi", "aaj hi", "foran", "fauran",
            // Devanagari
            "तुरंत", "जल्दी", "अभी के अभी", "आज ही", "फौरन",
        ),
        ScamTactic.SECRET_REQUEST to listOf(
            // Texts: only an explicit request counts (bank OTP texts say "OTP" and "do not share").
            Cue("share the otp", detail = "OTP"), Cue("share otp", detail = "OTP"), Cue("send the otp", detail = "OTP"),
            Cue("send otp", detail = "OTP"), Cue("tell the otp", detail = "OTP"), Cue("reply with the otp", detail = "OTP"),
            Cue("forward the otp", detail = "OTP"), Cue("give the otp", detail = "OTP"), Cue("read out the code", detail = "OTP"),
            Cue("tell me the code", detail = "OTP"), Cue("share the code", detail = "OTP"), Cue("send the code", detail = "OTP"),
            Cue("share your pin", detail = "PIN"), Cue("enter your upi pin", detail = "PIN"), Cue("share your upi pin", detail = "PIN"),
            Cue("share your cvv", detail = "CVV"), Cue("share card details", detail = "card details"),
            Cue("share your password", detail = "password"), Cue("confirm your password", detail = "password"),
            Cue("otp bata", detail = "OTP"), Cue("otp batao", detail = "OTP"), Cue("otp bataiye", detail = "OTP"),
            Cue("otp bhejo", detail = "OTP"), Cue("otp share karo", detail = "OTP"), Cue("otp share kijiye", detail = "OTP"),
            Cue("code bata", detail = "OTP"), Cue("code batao", detail = "OTP"), Cue("pin bata", detail = "PIN"),
            Cue("ओटीपी बताइए", detail = "OTP"), Cue("ओटीपी बताओ", detail = "OTP"), Cue("ओटीपी भेजो", detail = "OTP"),
            Cue("कोड बताइए", detail = "OTP"), Cue("पिन बताइए", detail = "PIN"),
            // Speech: a caller who mentions any of these is asking for them.
            Cue("otp", speechOnly = true, detail = "OTP"), Cue("one time password", speechOnly = true, detail = "OTP"),
            Cue("verification code", speechOnly = true, detail = "OTP"), Cue("upi pin", speechOnly = true, detail = "PIN"),
            Cue("atm pin", speechOnly = true, detail = "PIN"), Cue("mpin", speechOnly = true, detail = "PIN"),
            Cue("pin number", speechOnly = true, detail = "PIN"), Cue("cvv", speechOnly = true, detail = "CVV"),
            Cue("card number", speechOnly = true, detail = "card details"), Cue("expiry date", speechOnly = true, detail = "card details"),
            Cue("password", speechOnly = true, detail = "password"), Cue("ओटीपी", speechOnly = true, detail = "OTP"),
        ),
        ScamTactic.ISOLATION to cues(
            "don't tell anyone", "do not tell anyone", "don't tell your family", "do not tell your family", "don't inform",
            "do not inform", "keep this confidential", "keep it confidential", "keep this secret", "keep it secret",
            "don't disconnect", "do not disconnect", "stay on the line", "stay on video", "stay on the call", "don't hang up",
            "do not hang up", "don't go to the bank", "don't contact the police", "don't call anyone", "confidential matter",
            "national security matter", "sit in a closed room", "lock the door",
            // Hinglish
            "kisi ko mat batana", "kisiko mat batana", "kisi ko mat batao", "ghar walon ko mat", "phone mat kaatna",
            "phone mat katna", "call mat kaatna", "call cut mat", "call mat kaato",
            // Devanagari
            "किसी को मत बताना", "किसी को मत बताओ", "फोन मत काटना", "कॉल मत काटना", "घर वालों को मत",
        ),
        ScamTactic.MONEY_REQUEST to cues(
            "send money", "transfer the money", "transfer money", "transfer the amount", "pay now", "pay the fine", "pay the fee",
            "pay rs", "pay ₹", "security deposit", "processing fee", "registration fee", "clearance fee", "refundable deposit",
            "verification amount", "safe account", "rbi account", "secure account", "escrow", "gift card", "google play card",
            "amazon pay card", "bitcoin", "usdt", "scan the qr", "scan this qr", "scan qr", "collect request", "approve the request",
            "accept the request", "pay via upi",
            // Hinglish
            "paise bhejo", "paisa bhejo", "paise transfer", "paisa transfer", "payment karo", "payment kijiye", "jama karo",
            "jama kijiye", "fees bharo", "fine bharo",
            // Devanagari
            "पैसे भेजो", "पैसे भेजिए", "भुगतान करें", "जमा करें", "जमा कीजिए", "फीस भरें",
        ) + speech("transfer", "deposit", "payment", "pay", "upi id", "account number"),
        ScamTactic.REMOTE_ACCESS to cues(
            "anydesk", "any desk", "teamviewer", "team viewer", "quicksupport", "quick support", "rustdesk", "airdroid",
            "screen share", "screen sharing", "share your screen", "share screen", "install this app", "download this app",
            "install the app", "download the app from this link", "apk", "remote access",
            // Hinglish
            "app download karo", "app install karo", "app download kijiye", "app install kijiye",
            // Devanagari
            "ऐप डाउनलोड", "ऐप इंस्टॉल",
        ),
        ScamTactic.REWARD to cues(
            "you have won", "you've won", "you won", "winner", "lottery", "lucky draw", "kbc", "prize", "jackpot",
            "free gift", "guaranteed return", "guaranteed returns", "double your money", "high returns", "earn ₹", "earn rs",
            "part time job", "part-time job", "work from home", "daily income", "like videos and earn", "task based job",
            // Hinglish
            "inaam", "lottery lagi", "jeet gaye", "jeet gayi",
            // Devanagari
            "इनाम", "लॉटरी", "जीत गए", "जीत गई",
        ),
        ScamTactic.IMPERSONATION to cues(
            "customer care", "customer support", "bank manager", "from sbi", "from hdfc", "from icici", "from axis",
            "from kotak", "kyc department", "kyc update", "kyc verification", "electricity department", "electricity board",
            "electricity office", "courier company", "fedex", "dhl", "blue dart", "from amazon", "from flipkart",
            "telecom company", "from jio", "from airtel", "from your bank", "bank se", "bank ki taraf se",
            "बैंक से", "कस्टमर केयर",
        ),
    )

    fun detect(text: String?, source: TextSource): List<TacticHit> {
        if (text.isNullOrBlank()) return emptyList()
        val t = normalize(text)
        val hits = mutableListOf<TacticHit>()
        for ((tactic, cues) in LEXICON) {
            val hit = cues.firstOrNull { c -> (source == TextSource.SPEECH || !c.speechOnly) && c.find(t) && !negated(t, c.phrase) }
            if (hit != null) hits += TacticHit(tactic, hit.phrase, hit.detail)
        }
        return hits.sortedByDescending { it.tactic.weight }
    }

    /** "never share your OTP", "do not share the code": a warning, not a request. */
    private fun negated(t: String, phrase: String): Boolean {
        val i = t.indexOf(phrase)
        if (i < 0) return false
        val before = t.substring((i - 14).coerceAtLeast(0), i)
        return NEGATIONS.any { before.contains(it) }
    }

    private val NEGATIONS = listOf("never ", "not ", "don't ", "dont ", "do not ", "no one", "mat ", "na kare", "kabhi", "मत ", "न करें")

    fun normalize(text: String): String =
        text.lowercase().replace('’', '\'').replace(Regex("[\\n\\t]+"), " ").replace(Regex("\\s+"), " ").trim()
}
