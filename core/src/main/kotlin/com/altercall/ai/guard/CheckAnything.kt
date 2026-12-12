package com.altercall.ai.guard

import com.altercall.ai.sms.SmsSignals
import com.altercall.ai.sms.SmsSpamClassifier
import com.altercall.domain.NumberSeries

enum class CheckKind(val label: String) { NUMBER("Phone number"), LINK("Link"), MESSAGE("Message"), EMPTY("Nothing to check") }

/** A fact found by a check. [good] true lowers the risk, false raises it, null is neutral information. */
data class CheckFact(val text: String, val good: Boolean?)

data class CheckResult(val kind: CheckKind, val subject: String, val risk: RiskExplanation, val facts: List<CheckFact>)

/** Static link analysis. Callion never opens the link (it has no internet access): this only reads the address. */
object LinkInspector {
    data class Report(val host: String, val probability: Double, val facts: List<CheckFact>, val org: KnownOrg?)

    private val HOST = Regex("""^(?:[a-z][a-z0-9+.-]*://)?(?:[^@/\s]*@)?([^/:?#\s]+)""", RegexOption.IGNORE_CASE)
    private val RAW_IP = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")
    private val SHORTENERS = listOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "shorturl.at", "ow.ly", "rebrand.ly", "s.id", "t.ly", "tiny.cc", "shorte.st", "v.gd")
    private val RISKY_TLDS = listOf(".xyz", ".top", ".click", ".link", ".live", ".shop", ".online", ".site", ".icu", ".vip", ".tk", ".buzz", ".rest", ".cam", ".sbs", ".cfd", ".quest")
    private val LURE_WORDS = listOf("kyc", "verify", "update", "reward", "refund", "login", "secure", "account", "bonus", "gift", "claim", "free", "pan", "aadhaar", "kbc", "lottery", "cashback", "challan", "toll", "parcel")
    val URL_IN_TEXT = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"]+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|net|org|in|io|co|ly|gl|me|gy|it|to|xyz|top|click|link|info|live|shop|online|site|icu|vip|cc|tk|ru|cn|app|gov\.in|bank\.in)(?:/[^\s<>"]*)?)""")

    /** Hosting and big-platform domains whose names contain brand words but aren't impersonating anyone. */
    private val INFRA = listOf("amazonaws.com", "cloudfront.net", "googleapis.com", "googleusercontent.com", "gstatic.com", "youtube.com",
        "youtu.be", "whatsapp.com", "wa.me", "microsoft.com", "apple.com", "android.com", "play.google.com")

    /** "hdfcbank", "hdfc", "sbi", "onlinesbi", "phonepe"…: the names a look-alike domain borrows. */
    private fun brandKeys(o: KnownOrg): List<String> =
        (o.domains.map { it.substringBefore('.') }.filter { it.length >= 4 } + o.mentions.map { it.trim().replace(" ", "") }.filter { it.length >= 3 })
            .distinct()

    fun inspect(url: String): Report {
        val u = url.trim().trimEnd('.', ',', ')', ']')
        val host = HOST.find(u)?.groupValues?.get(1)?.lowercase()?.removePrefix("www.").orEmpty()
        val facts = mutableListOf<CheckFact>()
        var logit = -1.5
        val org = VerifiedDirectory.orgForDomain(host)
        if (org != null) {
            facts += CheckFact("Official website of ${org.name}", true); logit -= 3.0
        } else when {
            host.endsWith(".bank.in") -> { facts += CheckFact(".bank.in addresses are reserved for banks regulated by the RBI", true); logit -= 2.5 }
            host.endsWith(".gov.in") || host.endsWith(".nic.in") -> { facts += CheckFact(".gov.in addresses are reserved for the Government of India", true); logit -= 2.5 }
        }
        if (host.isEmpty()) { facts += CheckFact("This isn't a web address", null) }
        if (SHORTENERS.any { host == it || host.endsWith(".$it") }) { facts += CheckFact("Shortened link: it hides where it really goes", false); logit += 1.6 }
        if (RAW_IP.matches(host)) { facts += CheckFact("Points to a raw IP address instead of a website name", false); logit += 2.2 }
        if (host.split('.').any { it.startsWith("xn--") }) { facts += CheckFact("Uses look-alike letters from another alphabet (punycode)", false); logit += 2.0 }
        if (RISKY_TLDS.any { host.endsWith(it) }) { facts += CheckFact("Uses a cheap domain ending (${host.substringAfterLast('.')}) common in scams", false); logit += 1.0 }
        if (org == null && INFRA.none { host == it || host.endsWith(".$it") }) {
            val tokens = host.split('.', '-', '_').filter { it.isNotEmpty() }
            val claimed = VerifiedDirectory.orgs.firstOrNull { o ->
                brandKeys(o).any { k -> tokens.any { t -> t == k || (k.length >= 4 && (t.startsWith(k) || t.endsWith(k))) || (k.length == 3 && (t.startsWith(k) && t.length <= 9)) } }
            }
            if (claimed != null) {
                facts += CheckFact("Pretends to be ${claimed.name}: its real site is ${claimed.domains.first()}", false); logit += 2.5
            }
        }
        if (u.contains('@') && !u.startsWith("mailto:")) { facts += CheckFact("Has an @ that hides the real address", false); logit += 1.5 }
        if (host.count { it == '.' } >= 4) { facts += CheckFact("Unusually long chain of sub-domains", false); logit += 0.6 }
        if (u.startsWith("http://", ignoreCase = true)) { facts += CheckFact("Not encrypted (http, not https)", false); logit += 0.5 }
        val lure = LURE_WORDS.firstOrNull { u.lowercase().contains(it) }
        if (lure != null && org == null) { facts += CheckFact("Bait word in the address (\"$lure\")", false); logit += 0.8 }
        if (u.lowercase().substringBefore('?').endsWith(".apk")) { facts += CheckFact("Downloads an Android app from outside the Play Store", false); logit += 2.2 }
        return Report(host, RiskExplainer.sigmoid(logit), facts, org)
    }
}

/**
 * "Check anything": paste a number, a link or a whole message and get the Explainable Risk Index for it.
 * Everything runs on the phone. The app adds what only it knows (your blocklist, your history) as extra facts.
 */
object CheckAnything {

    fun kindOf(input: String): CheckKind {
        val t = input.trim()
        if (t.isEmpty()) return CheckKind.EMPTY
        val digits = t.count { it.isDigit() }
        if (t.all { it.isDigit() || it in "+-() ." } && digits in 3..15) return CheckKind.NUMBER
        if (!t.contains(' ') && (t.startsWith("http", true) || t.startsWith("www.", true) || LinkInspector.URL_IN_TEXT.matches(t))) return CheckKind.LINK
        return CheckKind.MESSAGE
    }

    fun check(input: String, classifier: SmsSpamClassifier = SmsSpamClassifier()): CheckResult {
        val t = input.trim()
        return when (kindOf(t)) {
            CheckKind.EMPTY -> CheckResult(CheckKind.EMPTY, "", RiskExplainer.explain(0.0, emptyList(), emptyList(), RiskContext.NUMBER), emptyList())
            CheckKind.NUMBER -> number(t)
            CheckKind.LINK -> link(t)
            CheckKind.MESSAGE -> message(t, classifier)
        }
    }

    fun number(raw: String): CheckResult {
        val facts = mutableListOf<CheckFact>()
        var p = 0.30
        val n = VerifiedDirectory.national(raw)
        val helpline = VerifiedDirectory.helplineFor(raw)
        val series = NumberSeries.classify(raw)
        when {
            helpline != null -> {
                facts += CheckFact("Official number: ${helpline.org} · ${helpline.purpose}", true)
                p = 0.02
            }
            series?.protectedService == true -> { facts += CheckFact(series.label + ". These are registered with TRAI", true); p = 0.05 }
            series == NumberSeries.PROMOTIONAL_140 -> { facts += CheckFact(series.label + ": a registered telemarketer", false); p = 0.65 }
            n.startsWith("+") -> {
                facts += CheckFact("International number. Indian banks, police and government offices don't call from abroad", false); p = 0.60
            }
            n.length == 10 && n.first() in '6'..'9' -> {
                facts += CheckFact("Indian mobile number. There's no offline record of who owns it", null)
                facts += CheckFact("Banks and government offices call from 1600 numbers, not personal mobiles", null)
            }
            n.startsWith("1800") || n.startsWith("1860") -> facts += CheckFact("Toll-free or shared-cost business number, but not one Callion has on file", null)
            n.length in 3..6 -> facts += CheckFact("Short code, used for SMS services", null)
            n.length != 10 -> { facts += CheckFact("Doesn't look like a complete Indian phone number", false); p = 0.45 }
            else -> facts += CheckFact("Indian landline number", null)
        }
        val risk = RiskExplainer.explain(p, emptyList(), facts.filter { it.good == false }.map { it.text }, RiskContext.NUMBER,
            facts.filter { it.good == true }.map { it.text })
        return CheckResult(CheckKind.NUMBER, raw.trim(), risk, facts)
    }

    fun link(url: String): CheckResult {
        val r = LinkInspector.inspect(url)
        val facts = r.facts + CheckFact("Callion didn't open the link: this check reads the address only, on your phone", null)
        val risk = RiskExplainer.explain(r.probability, emptyList(), r.facts.filter { it.good == false }.map { it.text }, RiskContext.LINK,
            r.facts.filter { it.good == true }.map { it.text })
        return CheckResult(CheckKind.LINK, r.host.ifEmpty { url.trim() }, risk, facts)
    }

    fun message(text: String, classifier: SmsSpamClassifier = SmsSpamClassifier()): CheckResult {
        val verdict = classifier.classify(SmsSignals(sender = "", body = text, isContact = false, pasted = true))
        val links = LinkInspector.URL_IN_TEXT.findAll(text).map { LinkInspector.inspect(it.value) }.toList()
        val worst = links.maxByOrNull { it.probability }
        val base = maxOf(verdict.score, worst?.probability ?: 0.0)
        val tactics = TacticDetector.detect(text, TextSource.PASTED)
        val claimed = VerifiedDirectory.claimedOrg(text)
        val facts = mutableListOf<CheckFact>()
        verdict.reasons.filterNot { it.startsWith("Looks like a bank") || it == "No risk signals" }.take(4).forEach { facts += CheckFact(it, false) }
        worst?.facts?.forEach { if (it !in facts) facts += it }
        if (claimed != null && links.isNotEmpty() && links.none { it.org == claimed }) {
            facts += CheckFact("Mentions ${claimed.name}, but its links don't go to ${claimed.domains.first()}", false)
        }
        if (claimed != null) VerifiedDirectory.helplinesOf(claimed).firstOrNull()?.let {
            facts += CheckFact("${claimed.name}'s real helpline is ${it.number}", null)
        }
        val signals = facts.filter { it.good == false }.map { it.text }
        val risk = RiskExplainer.explain(base, tactics, signals, RiskContext.SMS, facts.filter { it.good == true }.map { it.text })
        return CheckResult(CheckKind.MESSAGE, text.trim().take(80), risk, facts)
    }
}
