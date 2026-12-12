package com.altercall.ai.inbox

import java.util.Calendar
import java.util.TimeZone

enum class DueKind(val label: String) { CARD("Credit card bill"), EMI("EMI"), BILL("Bill"), RECHARGE("Recharge"), INSURANCE("Insurance premium"), AUTOPAY("Auto-debit") }

/** A payment that falls due on a date, read from a bill, EMI, card, recharge or premium reminder. */
data class Due(val kind: DueKind, val dueAt: Long, val amount: Double? = null) {
    val title: String get() = kind.label
}

/**
 * Finds "due on 15-12-2026", "pay by 15 Dec", "last date 15/12/26", "will be debited on 05-Jan-27" and
 * the amount that goes with it. Pure and offline. [receivedAt] anchors a date that has no year: it is
 * placed within a week before to eleven months after the text arrived.
 */
object DueParser {

    /** Whether the text talks about something falling due (cheap check for the inbox folders). */
    fun looksLikeDue(body: String): Boolean = body.lowercase().let { l -> CUES.any { l.contains(it) } && PAID.none { l.contains(it) } }

    fun parse(body: String, receivedAt: Long, tz: TimeZone = TimeZone.getDefault()): Due? {
        val text = body.replace('\n', ' ').replace(Regex("\\s+"), " ")
        val lower = text.lowercase()
        val cue = CUES.firstOrNull { lower.contains(it) } ?: return null
        if (PAID.any { lower.contains(it) }) return null // "payment received", "thank you for your payment"
        // The date that follows the due cue, else the first date in the text.
        val from = lower.indexOf(cue)
        val date = findDate(text, from, receivedAt, tz) ?: findDate(text, 0, receivedAt, tz) ?: return null
        val kind = when {
            "will be debited" in lower || "auto debit" in lower || "autopay" in lower || "auto-debit" in lower || "mandate" in lower -> DueKind.AUTOPAY
            "emi" in lower -> DueKind.EMI
            "credit card" in lower || "card ending" in lower || "card xx" in lower || "total amount due" in lower || "minimum amount due" in lower || "min amt due" in lower -> DueKind.CARD
            "premium" in lower || "policy" in lower -> DueKind.INSURANCE
            "recharge" in lower || "plan expires" in lower || "pack expires" in lower || "validity" in lower -> DueKind.RECHARGE
            else -> DueKind.BILL
        }
        return Due(kind, date, amount(text, lower))
    }

    private fun amount(text: String, lower: String): Double? {
        // Prefer the amount after "total (amount) due" / "amount due" / "bill of" / "emi of"; else the first rupee amount.
        AMOUNT_AFTER.find(lower)?.let { m -> MoneyParser.money(m.groupValues[2])?.let { return it } }
        return Regex("""(?i)(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""").find(text)?.groupValues?.get(1)?.let(MoneyParser::money)
    }

    private fun findDate(text: String, from: Int, anchor: Long, tz: TimeZone): Long? {
        val tail = text.substring(from.coerceIn(0, text.length))
        // Earliest valid date of any format. "Rs 5.12" is never a date: a dotted date needs a year.
        val found = mutableListOf<Pair<Int, Long>>()
        NUMERIC_FULL.findAll(tail).forEach { m ->
            val (d, mo, y) = m.destructured
            at(d.toInt(), mo.toInt(), y.toInt(), anchor, tz)?.let { found += m.range.first to it }
        }
        NUMERIC_SHORT.findAll(tail).forEach { m ->
            if (found.none { it.first == m.range.first }) at(m.groupValues[1].toInt(), m.groupValues[2].toInt(), null, anchor, tz)?.let { found += m.range.first to it }
        }
        NAMED.findAll(tail).forEach { m ->
            val mo = MONTHS.indexOfFirst { m.groupValues[2].lowercase().startsWith(it) } + 1
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
            if (mo > 0) at(m.groupValues[1].toInt(), mo, y, anchor, tz)?.let { found += m.range.first to it }
        }
        NAMED_FIRST.findAll(tail).forEach { m ->
            val mo = MONTHS.indexOfFirst { m.groupValues[1].lowercase().startsWith(it) } + 1
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
            if (mo > 0) at(m.groupValues[2].toInt(), mo, y, anchor, tz)?.let { found += m.range.first to it }
        }
        return found.minByOrNull { it.first }?.second
    }

    /** Start of that day in [tz]; a two-digit year is 20yy; a missing year is chosen near [anchor]. */
    private fun at(day: Int, month: Int, year: Int?, anchor: Long, tz: TimeZone): Long? {
        if (day !in 1..31 || month !in 1..12) return null
        fun make(y: Int): Long? = Calendar.getInstance(tz).run {
            isLenient = false
            clear(); set(y, month - 1, day, 0, 0, 0)
            runCatching { timeInMillis }.getOrNull()
        }
        if (year != null) return make(if (year < 100) 2000 + year else year)
        val anchorYear = Calendar.getInstance(tz).apply { timeInMillis = anchor }.get(Calendar.YEAR)
        val week = 7L * 86_400_000
        return listOf(anchorYear - 1, anchorYear, anchorYear + 1).mapNotNull(::make)
            .firstOrNull { it >= anchor - week && it <= anchor + 330L * 86_400_000 }
    }

    private val CUES = listOf(
        "total amount due", "minimum amount due", "min amt due", "total amt due", "amount due", "payment due", "due date", "is due",
        "due on", "due by", "pay by", "last date", "will be debited", "auto debit", "auto-debit", "plan expires", "pack expires",
        "validity ends", "expires on", "premium due", "emi due", "emi of",
    )
    private val PAID = listOf("payment received", "payment of rs", "thank you for your payment", "thank you for the payment", "has been paid", "successfully paid", "is paid")
    private val AMOUNT_AFTER = Regex("""(total amount due|total amt due|amount due|amt due|bill of|bill amount|emi of|premium of|due of|amount of)\s*(?:is|:|-)?\s*(?:rs\.?|inr|₹)?\s*([0-9][0-9,]*(?:\.\d{1,2})?)""")
    private val NUMERIC_FULL = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{4}|\d{2})\b""")
    private val NUMERIC_SHORT = Regex("""(?<![\d.,])(\d{1,2})[-/](\d{1,2})(?![\d/\-]|\.\d)""")
    private val NAMED = Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)?[\s\-]*(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?[\s,\-]*(\d{4}|\d{2})?\b""")
    private val NAMED_FIRST = Regex("""(?i)\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s*(\d{4})?\b""")
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
}
