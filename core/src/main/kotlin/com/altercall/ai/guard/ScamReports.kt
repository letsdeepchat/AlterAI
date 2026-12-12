package com.altercall.ai.guard

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class ReportMedium(val label: String) { SMS("SMS"), CALL("Call") }

/** Where a report goes. Callion never sends anything itself: each one is a text, a call or an app the user opens. */
enum class ReportTarget(val label: String) {
    TRAI_1909("TRAI 1909"), CHAKSHU("Chakshu (Sanchar Saathi)"), CYBER_1930("Cyber Crime 1930");
}

/**
 * Builds the text for one-tap reporting.
 *
 *  - **1909** (TRAI DND): an SMS in the format TRAI's regulation sets: "the unsolicited commercial communication,
 *    sender number or header, dd/mm/yy". The operator replies with a complaint number.
 *  - **Chakshu** (Sanchar Saathi, DoT): for suspected fraud where no money was lost. There is no public API, so
 *    Callion copies a filled-in summary and opens the Sanchar Saathi app or website for the user to paste.
 *  - **1930** (National Cyber Crime Helpline): when money was lost. Callion dials 1930 and copies the incident
 *    details so they are ready to read out.
 */
object ScamReports {
    const val SANCHAR_SAATHI_PACKAGE = "com.dot.app.sancharsaathi"
    const val CHAKSHU_URL = "https://sancharsaathi.gov.in"
    const val CYBERCRIME_URL = "https://cybercrime.gov.in"
    const val TRAI_NUMBER = "1909"
    const val CYBER_NUMBER = "1930"

    fun trai1909(medium: ReportMedium, from: String, atMs: Long, body: String?, tz: TimeZone = TimeZone.getDefault()): String {
        val what = when (medium) {
            ReportMedium.SMS -> oneLine(body.orEmpty()).ifEmpty { "Unsolicited SMS" }
            ReportMedium.CALL -> "Unsolicited commercial call"
        }
        return "$what, ${from.trim()}, ${date(atMs, "dd/MM/yy", tz)}"
    }

    /** The closest Chakshu category for what was detected. */
    fun chakshuCategory(tactics: List<TacticHit>, body: String?): String {
        val set = tactics.map { it.tactic }.toSet()
        val t = body.orEmpty().lowercase()
        return when {
            ScamTactic.AUTHORITY in set -> "Impersonation as government official / police"
            "kyc" in t || "pan" in t.split(' ') || "electricity" in t || "gas connection" in t || "sim" in t.split(' ') ->
                "KYC update / expiry (bank, wallet, SIM, gas, electricity, insurance)"
            ScamTactic.IMPERSONATION in set && ("customer care" in t || "helpline" in t) -> "Fake customer care helpline"
            ScamTactic.REWARD in set || "job" in t || "loan" in t -> "Online job / lottery / gift / loan offer"
            LinkInspector.URL_IN_TEXT.containsMatchIn(body.orEmpty()) -> "Malicious link / website"
            ScamTactic.THREAT in set && ("disconnect" in t || "sim" in t) -> "Disconnection of mobile number by Govt / TRAI"
            else -> "Other"
        }
    }

    /** Filled-in details for the Chakshu form (copied to the clipboard). */
    fun chakshuSummary(medium: ReportMedium, from: String, atMs: Long, body: String?, tactics: List<TacticHit>, tz: TimeZone = TimeZone.getDefault()): String =
        buildString {
            appendLine("Medium: ${medium.label}")
            appendLine("Suspected fraud category: ${chakshuCategory(tactics, body)}")
            appendLine("Number / sender: ${from.trim()}")
            appendLine("Date and time: ${date(atMs, "dd MMM yyyy, h:mm a", tz)}")
            if (tactics.isNotEmpty()) appendLine("Warning signs: ${tactics.joinToString(", ") { it.label }}")
            val said = if (medium == ReportMedium.SMS) "Message: " else "What the caller said: "
            if (!body.isNullOrBlank()) append(said).append(body.trim()) else append("Details: ")
        }.trim()

    /** Details to read out on a 1930 call, or paste on cybercrime.gov.in. */
    fun cyber1930Summary(medium: ReportMedium, from: String, atMs: Long, body: String?, tz: TimeZone = TimeZone.getDefault()): String =
        buildString {
            appendLine("Cyber fraud report")
            appendLine("Contacted by: ${medium.label.lowercase()} from ${from.trim()}")
            appendLine("When: ${date(atMs, "dd MMM yyyy, h:mm a", tz)}")
            if (!body.isNullOrBlank()) appendLine((if (medium == ReportMedium.SMS) "What they sent: " else "What they said: ") + oneLine(body))
            appendLine("Amount lost: ")
            appendLine("Bank / wallet and transaction ID (UTR): ")
            append("Reported within the first hour helps freeze the money.")
        }

    private fun oneLine(s: String) = s.replace(Regex("\\s+"), " ").trim()

    private fun date(atMs: Long, pattern: String, tz: TimeZone): String =
        SimpleDateFormat(pattern, Locale.ENGLISH).apply { timeZone = tz }.format(Date(atMs)).replace("AM", "am").replace("PM", "pm")
}
