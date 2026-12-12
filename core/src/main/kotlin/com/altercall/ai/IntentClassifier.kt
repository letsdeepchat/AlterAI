package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import kotlin.math.exp

/**
 * Optional learned text scorer (e.g. a tiny LiteRT bag-of-words model). Returns a logit
 * per [CallerIntent] ordinal, or null when unavailable. The lexicon below is always
 * applied, so the classifier is deterministic and works with no model at all.
 */
fun interface TextIntentModel {
    fun logits(normalizedText: String): DoubleArray?
}

/**
 * Hybrid keyword + ML intent classifier for caller utterances.
 *
 * Scoring: for each intent, sum weights of matched lexicon phrases (phrase-level, word
 * boundary aware), add optional model logits, softmax over intents with a fixed UNKNOWN
 * logit acting as the rejection class. SILENCE is decided upstream from VAD/empty
 * transcript and is never inferred from text.
 */
class IntentClassifier(private val model: TextIntentModel? = null) {

    private data class Cue(val phrase: String, val weight: Double, val regex: Regex)

    private val lexicon: Map<CallerIntent, List<Cue>> = mapOf(
        CallerIntent.DELIVERY to cues(
            "delivery" to 2.5, "courier" to 2.5, "parcel" to 2.5, "package" to 2.0, "order" to 1.2,
            "amazon" to 1.5, "flipkart" to 1.5, "fedex" to 2.0, "dhl" to 2.0, "ups" to 1.5, "swiggy" to 1.8,
            "zomato" to 1.8, "outside your" to 1.5, "at your door" to 2.0, "gate" to 1.0, "address" to 1.0,
            "drop off" to 1.8, "pick up" to 1.0, "otp for delivery" to 1.0,
            // Hinglish and Hindi (1.3.0)
            "delivery boy" to 2.0, "aapka order" to 2.0, "aapka parcel" to 2.5, "order aaya" to 2.0, "parcel aaya" to 2.5,
            "gate pe" to 1.5, "gate par" to 1.5, "neeche aao" to 1.5, "niche aao" to 1.5, "neeche aaiye" to 1.5, "ghar ke bahar" to 1.5,
            "location bhejo" to 1.2, "डिलीवरी" to 2.5, "कूरियर" to 2.5, "पार्सल" to 2.5, "ऑर्डर" to 1.2, "गेट पर" to 1.5,
            "नीचे आइए" to 1.5, "नीचे आओ" to 1.5, "घर के बाहर" to 1.5,
        ),
        CallerIntent.BANK_VERIFIED to cues(
            "bank" to 1.5, "branch" to 1.5, "account manager" to 2.0, "relationship manager" to 2.5,
            "loan application" to 1.5, "your application" to 1.2, "appointment" to 1.5, "clinic" to 2.0,
            "hospital" to 2.0, "doctor" to 1.8, "school" to 1.8, "office" to 1.0, "regarding your" to 1.0,
            "interview" to 2.0, "hr" to 1.0,
            "branch se" to 1.5, "daftar" to 1.0, "बैंक" to 1.5, "शाखा" to 1.5, "अस्पताल" to 2.0, "डॉक्टर" to 1.8, "स्कूल" to 1.8,
            "क्लिनिक" to 2.0, "अपॉइंटमेंट" to 1.5, "इंटरव्यू" to 2.0, "ऑफिस" to 1.0, "दफ्तर" to 1.0,
        ),
        CallerIntent.PERSONAL to cues(
            "it's me" to 2.5, "its me" to 2.5, "your friend" to 2.5, "your brother" to 3.0, "your sister" to 3.0,
            "your mom" to 3.0, "your mother" to 3.0, "your dad" to 3.0, "your father" to 3.0, "your son" to 3.0,
            "your daughter" to 3.0, "colleague" to 2.0, "we met" to 2.0, "new number" to 2.5,
            "tell him" to 1.0, "tell her" to 1.0, "tell them" to 1.0, "call me back" to 1.0, "emergency" to 1.5,
            "family" to 1.5,
            "main hoon" to 2.5, "main hu" to 2.5, "mai hu" to 2.5, "pehchana" to 2.5, "pehchaana" to 2.5, "tumhara dost" to 2.5,
            "aapka dost" to 2.5, "bhaiya" to 1.5, "didi" to 1.5, "mummy" to 2.5, "papa" to 2.5, "beta" to 2.0, "chacha" to 2.0,
            "naya number" to 2.5, "ghar pe" to 1.0, "unko bolna" to 1.0, "bata dena" to 1.0, "मैं हूं" to 2.5, "पहचाना" to 2.5,
            "दोस्त" to 2.0, "मम्मी" to 2.5, "पापा" to 2.5, "बेटा" to 2.0, "भैया" to 1.5, "दीदी" to 1.5, "नया नंबर" to 2.5,
            "इमरजेंसी" to 1.5, "घर पर" to 1.0,
        ),
        CallerIntent.TELEMARKETING to cues(
            "offer" to 2.0, "special offer" to 2.5, "limited time" to 2.5, "promotion" to 2.5, "discount" to 2.0,
            "insurance" to 1.8, "credit card offer" to 3.0, "pre-approved" to 3.0, "pre approved" to 3.0,
            "survey" to 2.0, "free" to 1.0, "vacation" to 1.5, "subscription" to 1.5, "plan" to 0.8,
            "upgrade" to 1.2, "investment" to 2.0, "real estate" to 2.0, "property" to 1.2, "marketing" to 2.5,
            "on behalf of" to 1.0, "car warranty" to 3.0, "extended warranty" to 3.0, "solar" to 2.0,
            "press 1" to 3.0, "press one" to 3.0,
            "scheme" to 2.0, "free mein" to 1.5, "sirf aaj" to 2.0, "loan chahiye" to 2.5, "loan lena" to 2.0, "credit card chahiye" to 3.0,
            "policy" to 1.5, "bima" to 2.0, "plot" to 1.5, "ऑफर" to 2.0, "स्कीम" to 2.0, "छूट" to 2.0, "मुफ्त" to 1.5, "फ्री" to 1.0,
            "लोन" to 1.5, "बीमा" to 2.0, "पॉलिसी" to 1.5, "क्रेडिट कार्ड" to 2.0, "प्लान" to 0.8,
        ),
        CallerIntent.SCAM_URGENCY to cues(
            "kyc" to 3.0, "account will be blocked" to 4.0, "account is blocked" to 3.5, "suspended" to 2.5,
            "verify your account" to 3.0, "share the otp" to 4.0, "share otp" to 4.0, "one time password" to 2.5,
            "gift card" to 3.5, "bitcoin" to 3.0, "crypto" to 2.0, "irs" to 2.5, "income tax" to 1.5,
            "arrest" to 3.5, "warrant" to 3.0, "police" to 1.5, "customs" to 2.0, "illegal" to 2.0,
            "lottery" to 3.5, "you have won" to 3.5, "prize" to 2.5, "refund" to 1.5, "remote access" to 3.5,
            "anydesk" to 4.0, "teamviewer" to 4.0, "immediately" to 1.2, "urgent" to 1.0, "legal action" to 3.0,
            "social security" to 2.5, "aadhaar" to 2.0, "pan card" to 2.0, "fedex parcel" to 2.0,
            "drugs" to 2.0, "digital arrest" to 4.0, "cbi" to 2.5, "electricity will be cut" to 3.5,
            "otp batao" to 4.0, "otp bata" to 4.0, "otp bata do" to 4.0, "otp bhejo" to 4.0, "otp de do" to 4.0, "otp dijiye" to 4.0,
            "otp share karo" to 4.0, "otp bataiye" to 4.0, "code batao" to 3.5, "account block ho" to 4.0, "account band ho" to 4.0,
            "khata band" to 3.5, "block ho jayega" to 3.5, "band ho jayega" to 3.0, "turant" to 1.2, "abhi ke abhi" to 1.2,
            "giraftar" to 3.5, "police case" to 2.5, "case darj" to 3.0, "drugs mile" to 3.0, "lottery lagi" to 3.5, "inaam" to 3.0,
            "jeeta hai" to 2.5, "app download karo" to 2.5, "screen share" to 3.5, "bijli kat" to 3.5, "bijli kaat" to 3.5,
            "connection kat" to 3.0, "trai" to 2.5, "sim band" to 3.0, "number band ho" to 3.0, "upi pin" to 4.0, "pin batao" to 4.0,
            "paise bhejo" to 3.0, "paisa bhejo" to 3.0, "paise bhej do" to 3.0, "accident ho gaya" to 2.0, "refund ke liye" to 2.0,
            "send money" to 3.0, "transfer the money" to 3.0,
            "ओटीपी" to 2.5, "ओटीपी बताओ" to 4.0, "ओटीपी बताइए" to 4.0, "ओटीपी बता दो" to 4.0, "खाता बंद" to 3.5, "बंद हो जाएगा" to 3.0,
            "ब्लॉक हो जाएगा" to 3.5, "केवाईसी" to 3.0, "आधार" to 2.0, "पैन कार्ड" to 2.0, "गिरफ्तार" to 3.5, "पुलिस" to 1.5,
            "लॉटरी" to 3.5, "इनाम" to 3.0, "तुरंत" to 1.2, "पैसे भेजो" to 3.0, "पैसे भेज दो" to 3.0, "बिजली कट" to 3.5,
            "डिजिटल अरेस्ट" to 4.0, "सीबीआई" to 2.5, "यूपीआई पिन" to 4.0, "पिन बताओ" to 4.0,
        ),
    )

    fun classify(transcript: String?): IntentResult {
        val text = normalize(transcript)
        if (text.isBlank()) return IntentResult(CallerIntent.SILENCE, 1.0)

        val raw = DoubleArray(CallerIntent.entries.size)
        val matched = mutableListOf<String>()
        for ((intent, cues) in lexicon) {
            for (cue in cues) {
                val hits = cue.regex.findAll(text).count()
                if (hits > 0) {
                    raw[intent.ordinal] += cue.weight * (1 + 0.25 * (hits - 1))
                    matched += cue.phrase
                }
            }
        }
        model?.logits(text)?.let { m -> m.forEachIndexed { i, v -> if (i < raw.size) raw[i] += v } }

        // Scam cues dominate telemarketing when both fire: "special offer ... share the otp" is a scam.
        if (raw[CallerIntent.SCAM_URGENCY.ordinal] >= 3.0) raw[CallerIntent.TELEMARKETING.ordinal] *= 0.5
        // "Papa, it's me, I've had an accident, send money now" from an unknown number is the family-emergency (and
        // voice-clone) scam: a strong money or code demand outweighs the family words.
        if (raw[CallerIntent.SCAM_URGENCY.ordinal] >= 4.0) raw[CallerIntent.PERSONAL.ordinal] *= 0.6

        val candidates = listOf(
            CallerIntent.DELIVERY, CallerIntent.BANK_VERIFIED, CallerIntent.PERSONAL,
            CallerIntent.TELEMARKETING, CallerIntent.SCAM_URGENCY,
        )
        val logits = candidates.map { raw[it.ordinal] } + UNKNOWN_LOGIT
        val max = logits.max()
        val exps = logits.map { exp(it - max) }
        val z = exps.sum()
        val bestIdx = exps.indices.maxBy { exps[it] }
        val intent = if (bestIdx == candidates.size) CallerIntent.UNKNOWN else candidates[bestIdx]
        return IntentResult(
            intent = intent,
            confidence = exps[bestIdx] / z,
            matchedTerms = matched.distinct(),
            extractedName = extractName(text),
        )
    }

    /** Pulls "my name is X" / "this is X" / "X from Y" style self-identification. */
    fun extractName(normalized: String): String? {
        NAME_PATTERNS.forEach { p ->
            p.find(normalized)?.groupValues?.getOrNull(1)?.trim()?.let { n ->
                val cleaned = n.split(' ').take(3).filter { it !in STOP_WORDS }.joinToString(" ")
                if (cleaned.length >= 2) return cleaned.replaceFirstChar { it.uppercase() }
            }
        }
        return null
    }

    private fun cues(vararg pairs: Pair<String, Double>) = pairs.map { (p, w) ->
        val n = normalize(p)
        Cue(p, w, Regex("(?<!$WORD_CHAR)" + Regex.escape(n) + "(?!$WORD_CHAR)"))
    }

    companion object {
        /** Rejection-class logit: an intent needs ≈2 points of evidence to beat UNKNOWN. */
        const val UNKNOWN_LOGIT = 1.5

        /** A letter (any script, with its combining marks such as Devanagari matras) or a digit. */
        private const val WORD_CHAR = "[\\p{L}\\p{M}\\p{Nd}]"

        private val NAME_PATTERNS = listOf(
            Regex("my name is ([a-z][a-z ]{1,40})"),
            Regex("(?:this is|i am|i'm) ([a-z][a-z ]{1,30}?) (?:from|calling|with|here)"),
            Regex("(?:this is|i am|i'm) ([a-z]+)$"),
            // Hinglish: "mera naam Ravi hai", "main Ravi bol raha hoon" (but not "main bank se bol raha hoon")
            Regex("mera naam ([a-z]+(?: [a-z]+)?) (?:hai|he|h)\\b"),
            Regex("(?:^| )(?:main|mai|mein) ([a-z]+) (?:bol raha|bol rahi|bol rha|bol rhi)"),
            // Hindi: "मेरा नाम रवि है", "मैं रवि बोल रहा हूं"
            Regex("मेरा नाम ([\\p{L}\\p{M}]+(?: [\\p{L}\\p{M}]+)?) है"),
            Regex("(?:^| )मैं ([\\p{L}\\p{M}]+) बोल (?:रहा|रही)"),
        )
        private val STOP_WORDS = setOf(
            "calling", "from", "the", "a", "an", "and", "here", "with", "your",
            "bank", "se", "aapka", "aapki", "tumhara", "yahan", "wahan", "office", "company", "बैंक", "से", "आपका",
        )

        /**
         * Lower-cases and keeps letters of every script with their combining marks, digits and apostrophes. Before
         * 1.3.0 only a-z survived, so Hindi transcripts became empty. Devanagari spelling variants are folded:
         * nukta dropped (फ़ोन = फोन) and chandrabindu written as anusvara (पहुँच = पहुंच).
         */
        fun normalize(text: String?): String =
            text.orEmpty().lowercase()
                .replace("\u093C", "").replace('\u0901', '\u0902')
                .replace(Regex("[^\\p{L}\\p{M}\\p{Nd}' ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
