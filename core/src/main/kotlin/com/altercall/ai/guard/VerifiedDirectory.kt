package com.altercall.ai.guard

enum class HelplineCategory(val label: String) { EMERGENCY("Emergency and fraud"), BANK("Banks"), PAYMENTS("Payments") }

data class Helpline(val org: String, val number: String, val purpose: String, val category: HelplineCategory) {
    /** Digits as dialled in India, without a leading 0 or +91. */
    val digits: String get() = VerifiedDirectory.national(number)
}

/** An organisation Callion knows offline: its DLT SMS header roots, its official web domains and its helplines. */
data class KnownOrg(
    val name: String,
    /** DLT header roots, e.g. "HDFCBK" in "AX-HDFCBK-S". */
    val headers: List<String>,
    val domains: List<String>,
    /** Words a message or caller uses to claim to be this organisation. */
    val mentions: List<String>,
)

/**
 * Offline table of real helplines, registered SMS sender IDs and official web domains. Nothing is looked up online.
 *
 * Phone numbers were checked against each organisation's own website (sbi.bank.in, hdfc.bank.in, icici.bank.in,
 * kotak.bank.in, pnb.bank.in, bankofbaroda.bank.in, canarabank.bank.in, unionbankofindia.bank.in, phonepe.com,
 * npci.org.in, cybercrime.gov.in) in December 2026. Banks whose sites listed conflicting numbers are left out rather
 * than guessed: the number printed on the back of your card is always right.
 */
object VerifiedDirectory {

    const val SOURCE_NOTE = "Checked against each organisation's own website in December 2026. " +
        "Your bank isn't listed? Use the number printed on the back of your debit or credit card."

    val helplines: List<Helpline> = listOf(
        Helpline("National Cyber Crime Helpline", "1930", "Lost money to fraud? Call within the first hour so it can be frozen", HelplineCategory.EMERGENCY),
        Helpline("Emergency (police, fire, ambulance)", "112", "Any emergency", HelplineCategory.EMERGENCY),
        Helpline("TRAI DND (spam complaints)", "1909", "Complain about spam calls and texts", HelplineCategory.EMERGENCY),
        Helpline("DigiSaathi (NPCI payments help)", "1800 891 3333", "UPI and digital payment problems, 24x7", HelplineCategory.EMERGENCY),
        Helpline("DigiSaathi (NPCI payments help)", "14431", "Short code for the same line", HelplineCategory.EMERGENCY),

        Helpline("SBI", "1800 1234", "24x7 contact centre", HelplineCategory.BANK),
        Helpline("SBI", "1800 2100", "Contact centre", HelplineCategory.BANK),
        Helpline("SBI", "1800 11 2211", "Contact centre", HelplineCategory.BANK),
        Helpline("SBI", "1800 425 3800", "Contact centre", HelplineCategory.BANK),
        Helpline("SBI", "1800 11 1109", "Report an unauthorised transaction", HelplineCategory.BANK),
        Helpline("HDFC Bank", "1800 1600", "PhoneBanking", HelplineCategory.BANK),
        Helpline("HDFC Bank", "1800 2600", "PhoneBanking", HelplineCategory.BANK),
        Helpline("ICICI Bank", "1800 1080", "Customer care", HelplineCategory.BANK),
        Helpline("ICICI Bank", "1800 2662", "Fraud helpline", HelplineCategory.BANK),
        Helpline("Kotak Mahindra Bank", "1800 4100", "24x7 customer care", HelplineCategory.BANK),
        Helpline("Kotak Mahindra Bank", "1800 209 0000", "Report fraud or an unauthorised transaction", HelplineCategory.BANK),
        Helpline("Punjab National Bank", "1800 1800", "Customer care", HelplineCategory.BANK),
        Helpline("Punjab National Bank", "1800 2021", "Customer care", HelplineCategory.BANK),
        Helpline("Bank of Baroda", "1800 5700", "24x7 customer care, also to report fraud", HelplineCategory.BANK),
        Helpline("Bank of Baroda", "1800 5000", "24x7 customer care", HelplineCategory.BANK),
        Helpline("Canara Bank", "1800 1030", "Customer care", HelplineCategory.BANK),
        Helpline("Canara Bank", "1800 425 0018", "Customer care (backup line)", HelplineCategory.BANK),
        Helpline("Union Bank of India", "1800 2333", "Customer care", HelplineCategory.BANK),

        Helpline("PhonePe", "080 6872 7374", "Customer support", HelplineCategory.PAYMENTS),
        Helpline("PhonePe", "022 6872 7374", "Customer support", HelplineCategory.PAYMENTS),
    )

    val orgs: List<KnownOrg> = listOf(
        KnownOrg("SBI", listOf("SBIINB", "SBIPSG", "CBSSBI", "SBICRD"), listOf("sbi.co.in", "onlinesbi.sbi", "sbi.bank.in", "sbicard.com"), listOf("sbi", "state bank")),
        KnownOrg("HDFC Bank", listOf("HDFCBK"), listOf("hdfcbank.com", "hdfc.bank.in", "hdfcbk.io"), listOf("hdfc")),
        KnownOrg("ICICI Bank", listOf("ICICIB", "ICICIT"), listOf("icicibank.com", "icici.bank.in"), listOf("icici")),
        KnownOrg("Axis Bank", listOf("AXISBK"), listOf("axisbank.com", "axis.bank.in"), listOf("axis bank")),
        KnownOrg("Kotak Mahindra Bank", listOf("KOTAKB"), listOf("kotak.com", "kotak.bank.in"), listOf("kotak")),
        KnownOrg("Punjab National Bank", listOf("PNBSMS"), listOf("pnbindia.in", "pnb.bank.in"), listOf("pnb", "punjab national")),
        KnownOrg("Bank of Baroda", listOf("BOBTXN", "BOBSMS"), listOf("bankofbaroda.in", "bankofbaroda.bank.in"), listOf("bank of baroda")),
        KnownOrg("Canara Bank", listOf("CANBNK"), listOf("canarabank.com", "canarabank.bank.in"), listOf("canara")),
        KnownOrg("Union Bank of India", listOf("UNIONB"), listOf("unionbankofindia.co.in", "unionbankofindia.bank.in"), listOf("union bank")),
        KnownOrg("IDFC FIRST Bank", listOf("IDFCFB"), listOf("idfcfirstbank.com", "idfcfirst.bank.in"), listOf("idfc")),
        KnownOrg("IndusInd Bank", listOf("INDUSB"), listOf("indusind.com", "indusind.bank.in"), listOf("indusind")),
        KnownOrg("Yes Bank", listOf("YESBNK"), listOf("yesbank.in", "yes.bank.in"), listOf("yes bank")),
        KnownOrg("PhonePe", listOf("PHONPE"), listOf("phonepe.com"), listOf("phonepe", "phone pe")),
        KnownOrg("Paytm", emptyList(), listOf("paytm.com", "paytm.in", "paytm.me"), listOf("paytm")),
        KnownOrg("Google Pay", emptyList(), listOf("pay.google.com", "google.com", "g.co"), listOf("google pay", "gpay")),
        KnownOrg("Amazon", listOf("AMAZON"), listOf("amazon.in", "amazon.com", "amzn.in", "amzn.to", "amzn.eu"), listOf("amazon")),
        KnownOrg("Flipkart", listOf("FLPKRT"), listOf("flipkart.com", "fkrt.it", "fkrt.co", "fkrt.cc"), listOf("flipkart")),
        KnownOrg("IRCTC", listOf("IRCTCI"), listOf("irctc.co.in"), listOf("irctc")),
        KnownOrg("UIDAI (Aadhaar)", listOf("UIDAI"), listOf("uidai.gov.in", "myaadhaar.uidai.gov.in"), listOf("aadhaar", "uidai")),
        KnownOrg("EPFO", listOf("EPFOHO"), listOf("epfindia.gov.in"), listOf("epfo", "provident fund")),
        KnownOrg("Income Tax Department", emptyList(), listOf("incometax.gov.in"), listOf("income tax")),
        KnownOrg("India Post", emptyList(), listOf("indiapost.gov.in"), listOf("india post", "speed post")),
        KnownOrg("National Cyber Crime Portal", emptyList(), listOf("cybercrime.gov.in"), emptyList()),
        KnownOrg("Sanchar Saathi", emptyList(), listOf("sancharsaathi.gov.in"), listOf("sanchar saathi", "chakshu")),
    )

    /** "+91 1800 1234", "01800-1234", "18001234" → "18001234". */
    fun national(raw: String): String {
        val international = raw.trim().startsWith("+")
        var d = raw.filter { it.isDigit() }
        if (international) { if (d.startsWith("91")) d = d.removePrefix("91") else return "+$d" }
        else if (d.length == 12 && d.startsWith("91")) d = d.removePrefix("91")
        return d.trimStart('0')
    }

    fun helplineFor(raw: String?): Helpline? {
        if (raw.isNullOrBlank()) return null
        val n = national(raw)
        if (n.length < 3) return null
        return helplines.firstOrNull { it.digits == n }
    }

    /** True for an exact listed helpline number (calls to them may legitimately send an OTP for IVR verification). */
    fun isHelpline(raw: String?): Boolean = helplineFor(raw) != null

    /** "AX-HDFCBK-S" → HDFC Bank. Works on DLT headers only; a phone number never matches. */
    fun senderFor(header: String?): KnownOrg? {
        val h = header?.trim()?.uppercase() ?: return null
        val m = DLT.matchEntire(h) ?: return null
        val root = m.groupValues[1]
        return orgs.firstOrNull { root in it.headers }
    }

    /** The organisation whose official domain [host] is (exactly, or a subdomain of it). */
    fun orgForDomain(host: String?): KnownOrg? {
        val h = host?.lowercase()?.trim()?.removePrefix("www.") ?: return null
        return orgs.firstOrNull { o -> o.domains.any { d -> d.contains('.') && (h == d || h.endsWith(".$d")) } }
    }

    /** The organisation a text claims to be from ("SBI customer care", "from HDFC"). */
    fun claimedOrg(text: String?): KnownOrg? {
        val t = " " + TacticDetector.normalize(text ?: return null) + " "
        return orgs.firstOrNull { o -> o.mentions.any { m -> Regex("(?<![a-z0-9])" + Regex.escape(m.trim()) + "(?![a-z0-9])").containsMatchIn(t) } }
    }

    fun helplinesOf(org: KnownOrg): List<Helpline> = helplines.filter { it.org == org.name }

    private val DLT = Regex("""^[A-Z]{2}-([A-Z0-9]{3,9})(?:-[PSTG])?$""")
}
