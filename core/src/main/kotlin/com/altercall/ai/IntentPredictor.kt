package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.altercall.domain.NumberSeries
import kotlin.math.exp

/** What an unknown caller is probably calling about, before anyone has said a word. */
enum class CallCategory(val label: String) {
    DELIVERY("Delivery"),
    FINANCIAL("Bank or finance"),
    PROMOTIONAL("Promotional"),
    PERSONAL("Personal"),
}

data class IntentPrediction(val category: CallCategory, val confidence: Double, val why: String) {
    /** "Likely delivery": the badge on the incoming call. */
    val label: String get() = "Likely " + category.label.replaceFirstChar { it.lowercase() }
}

/**
 * Copilot, pre-ring: predicts an unknown caller's purpose from what the phone already knows, before the call is
 * answered. Nothing is looked up online and nothing is listened to; the inputs are the call's metadata and the user's
 * own on-device history:
 *
 *  - the TRAI number series (1600 banks and insurers, 140 telemarketing),
 *  - an official helpline from [com.altercall.ai.guard.VerifiedDirectory],
 *  - the caller name the network sends (CNAP), read for business words,
 *  - what this number told the AI on an earlier screened call,
 *  - recent texts that mention this number (an "out for delivery" text naming the delivery agent's number),
 *  - whether you have texted or called each other before.
 *
 * Each clue adds log-odds to one category; the strongest category wins if its evidence passes [MIN_EVIDENCE]. Pure and
 * deterministic, so every badge is explainable ([IntentPrediction.why] is the strongest clue) and unit-tested. Once the
 * caller speaks, the live [IntentClassifier] of the AI screening takes over.
 */
object IntentPredictor {

    data class Clues(
        val series: NumberSeries? = null,
        /** The organisation's category when the number is a listed official helpline. */
        val helplineOrg: String? = null,
        val networkName: String? = null,
        /** The intent this number gave the AI on an earlier screened call. */
        val earlierIntent: CallerIntent? = null,
        /** Bodies of recent non-spam texts (≈48 h) that mention this number. */
        val textsMentioningNumber: List<String> = emptyList(),
        /** Texts received from this number, and whether the user ever replied. */
        val textsFromNumber: Int = 0,
        val repliedToNumber: Boolean = false,
        /** Earlier calls with this number in Callion's history (any direction, not counting blocked or spam). */
        val earlierCalls: Int = 0,
    )

    const val MIN_EVIDENCE = 1.2

    /** Risk at which the call screen shows the risk score (CallLabels.RISK_WORTH_SHOWING in the app). */
    const val RISKY = 0.35

    /**
     * The badge to show next to a risk score. A risky caller is never badged "Likely personal", which would contradict
     * the risk; the other categories stay (a "bank" call with high risk is worth seeing as both).
     */
    fun badge(p: IntentPrediction?, riskScore: Double?): IntentPrediction? =
        p?.takeUnless { it.category == CallCategory.PERSONAL && (riskScore ?: 0.0) >= RISKY }

    fun predict(c: Clues): IntentPrediction? {
        val score = HashMap<CallCategory, Double>()
        val reasons = HashMap<CallCategory, Pair<Double, String>>()
        fun add(cat: CallCategory, w: Double, why: String) {
            score[cat] = (score[cat] ?: 0.0) + w
            if (w > (reasons[cat]?.first ?: 0.0)) reasons[cat] = w to why
        }

        when (c.series) {
            NumberSeries.SERVICE_1600 -> add(CallCategory.FINANCIAL, 2.5, "1600 series: banks, insurers and regulators")
            NumberSeries.PROMOTIONAL_140 -> add(CallCategory.PROMOTIONAL, 2.5, "140 series: telemarketing")
            else -> Unit
        }
        c.helplineOrg?.let { add(CallCategory.FINANCIAL, 2.5, "Official helpline of $it") }

        c.networkName?.let { name ->
            val n = " " + name.lowercase().replace(Regex("[^a-z0-9 ]"), " ") + " "
            when {
                FINANCE_WORDS.any { n.contains(" $it") } -> add(CallCategory.FINANCIAL, 1.8, "Network name: $name")
                DELIVERY_WORDS.any { n.contains(" $it") } -> add(CallCategory.DELIVERY, 1.8, "Network name: $name")
                PROMO_WORDS.any { n.contains(" $it") } -> add(CallCategory.PROMOTIONAL, 1.5, "Network name: $name")
                looksLikePerson(name) -> add(CallCategory.PERSONAL, 0.8, "Network name looks like a person: $name")
                else -> Unit
            }
        }

        when (c.earlierIntent) {
            CallerIntent.DELIVERY -> add(CallCategory.DELIVERY, 2.0, "Said it was a delivery on an earlier call")
            CallerIntent.BANK_VERIFIED -> add(CallCategory.FINANCIAL, 2.0, "Said it was their bank on an earlier call")
            CallerIntent.PERSONAL -> add(CallCategory.PERSONAL, 2.0, "Said it was personal on an earlier call")
            CallerIntent.TELEMARKETING -> add(CallCategory.PROMOTIONAL, 2.0, "Tried to sell something on an earlier call")
            else -> Unit
        }

        for (body in c.textsMentioningNumber.take(5)) {
            val b = body.lowercase()
            when {
                DELIVERY_TEXT.any { b.contains(it) } -> add(CallCategory.DELIVERY, 2.6, "A recent delivery text mentions this number")
                FINANCE_TEXT.any { b.contains(it) } -> add(CallCategory.FINANCIAL, 1.6, "A recent bank text mentions this number")
                else -> add(CallCategory.PERSONAL, 0.6, "A recent text mentions this number")
            }
        }

        if (c.repliedToNumber) add(CallCategory.PERSONAL, 2.2, "You've texted each other")
        else if (c.textsFromNumber > 0) add(CallCategory.PERSONAL, 0.5, "This number has texted you")
        if (c.earlierCalls > 0) add(CallCategory.PERSONAL, if (c.earlierCalls >= 3) 1.4 else 0.8,
            if (c.earlierCalls == 1) "You've had a call with this number before" else "You've had ${c.earlierCalls} calls with this number")

        val best = score.maxByOrNull { it.value } ?: return null
        if (best.value < MIN_EVIDENCE) return null
        // Softmax over the categories with any evidence plus an "unclear" option at 0, so mixed clues lower confidence.
        val z = score.values.sumOf { exp(it) } + 1.0
        return IntentPrediction(best.key, exp(best.value) / z, reasons.getValue(best.key).second)
    }

    /**
     * Does [body] mention the phone number whose last ten digits are [national]? Matches the number written out
     * (spaces and dashes allowed) and the masked forms delivery apps use, such as "98xxxxx210".
     */
    fun mentions(body: String, national: String): Boolean {
        if (national.length < 8) return false
        for (m in DIGIT_RUN.findAll(body)) {
            val d = m.value.filter { it.isDigit() }
            if (d.length >= 8 && (d.endsWith(national) || national.endsWith(d))) return true
        }
        for (m in MASKED.findAll(body)) {
            val (head, mask, tail) = m.destructured
            if (head.length + mask.length + tail.length == national.length && national.startsWith(head) && national.endsWith(tail)) return true
        }
        return false
    }

    private val DIGIT_RUN = Regex("[0-9][0-9 \\-]{6,}[0-9]")
    private val MASKED = Regex("([0-9]{2,6})([xX*•]{2,6})([0-9]{2,4})")

    /** Two or three plain words with no business word: CNAP shows the KYC name of a person's own SIM. */
    private fun looksLikePerson(name: String): Boolean {
        val words = name.trim().split(Regex("\\s+"))
        if (words.size !in 2..3 || words.any { w -> w.any { !it.isLetter() && it != '.' } }) return false
        val l = " " + name.lowercase() + " "
        return BUSINESS_WORDS.none { l.contains(" $it ") }
    }

    private val FINANCE_WORDS = listOf("bank", "finance", "financial", "insurance", "assurance", "loan", "capital", "securities",
        "mutual fund", "credit", "nbfc", "lic ", "card")
    private val DELIVERY_WORDS = listOf("logistics", "courier", "express", "delivery", "delhivery", "bluedart", "blue dart", "dtdc",
        "ekart", "xpressbees", "shadowfax", "ecom express", "swiggy", "zomato", "blinkit", "zepto", "dunzo", "amazon", "flipkart",
        "bigbasket", "porter", "shiprocket")
    private val PROMO_WORDS = listOf("marketing", "promotion", "telecall", "realty", "realtor", "properties", "developers", "education",
        "academy", "holidays", "tours")
    private val BUSINESS_WORDS = listOf("pvt", "ltd", "limited", "llp", "services", "solutions", "technologies", "tech", "india",
        "enterprises", "company", "co", "corp", "group", "industries", "store", "shop", "agency", "centre", "center")
    private val DELIVERY_TEXT = listOf("out for delivery", "delivery agent", "delivery executive", "delivery partner", "will deliver",
        "arriving today", "courier", "shipment", "your order", "rider", "valet", "delivery boy")
    private val FINANCE_TEXT = listOf("a/c", "account", "bank", "loan", "emi", "credit card", "relationship manager")
}
