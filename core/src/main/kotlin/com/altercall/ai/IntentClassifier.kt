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
        ),
        CallerIntent.BANK_VERIFIED to cues(
            "bank" to 1.5, "branch" to 1.5, "account manager" to 2.0, "relationship manager" to 2.5,
            "loan application" to 1.5, "your application" to 1.2, "appointment" to 1.5, "clinic" to 2.0,
            "hospital" to 2.0, "doctor" to 1.8, "school" to 1.8, "office" to 1.0, "regarding your" to 1.0,
            "interview" to 2.0, "hr" to 1.0,
        ),
        CallerIntent.PERSONAL to cues(
            "it's me" to 2.5, "its me" to 2.5, "your friend" to 2.5, "your brother" to 3.0, "your sister" to 3.0,
            "your mom" to 3.0, "your mother" to 3.0, "your dad" to 3.0, "your father" to 3.0, "your son" to 3.0,
            "your daughter" to 3.0, "colleague" to 2.0, "we met" to 2.0, "new number" to 2.5,
            "tell him" to 1.0, "tell her" to 1.0, "tell them" to 1.0, "call me back" to 1.0, "emergency" to 1.5,
            "family" to 1.5,
        ),
        CallerIntent.TELEMARKETING to cues(
            "offer" to 2.0, "special offer" to 2.5, "limited time" to 2.5, "promotion" to 2.5, "discount" to 2.0,
            "insurance" to 1.8, "credit card offer" to 3.0, "pre-approved" to 3.0, "pre approved" to 3.0,
            "survey" to 2.0, "free" to 1.0, "vacation" to 1.5, "subscription" to 1.5, "plan" to 0.8,
            "upgrade" to 1.2, "investment" to 2.0, "real estate" to 2.0, "property" to 1.2, "marketing" to 2.5,
            "on behalf of" to 1.0, "car warranty" to 3.0, "extended warranty" to 3.0, "solar" to 2.0,
            "press 1" to 3.0, "press one" to 3.0,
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
        Cue(p, w, Regex("(?<![a-z0-9])" + Regex.escape(p) + "(?![a-z0-9])"))
    }

    companion object {
        /** Rejection-class logit: an intent needs ≈2 points of evidence to beat UNKNOWN. */
        const val UNKNOWN_LOGIT = 1.5

        private val NAME_PATTERNS = listOf(
            Regex("my name is ([a-z][a-z ]{1,40})"),
            Regex("(?:this is|i am|i'm) ([a-z][a-z ]{1,30}?) (?:from|calling|with|here)"),
            Regex("(?:this is|i am|i'm) ([a-z]+)$"),
        )
        private val STOP_WORDS = setOf("calling", "from", "the", "a", "an", "and", "here", "with", "your")

        fun normalize(text: String?): String =
            text.orEmpty().lowercase().replace(Regex("[^a-z0-9' ]"), " ").replace(Regex("\\s+"), " ").trim()
    }
}
