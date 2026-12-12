package com.altercall.ai.inbox

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class NudgeKind { BILL_DUE, REPLY }

/** A gentle reminder: a bill falling due soon, or a personal text waiting for a reply. */
data class Nudge(val kind: NudgeKind, val title: String, val detail: String, val threadKey: String, val at: Long) {
    /** Stable id for "dismiss": the same bill or the same unanswered text keeps the same key. */
    val key: String get() = "$kind|$threadKey|$at"
}

/** What the nudge engine needs to know about a conversation. */
data class NudgeThread(
    val threadKey: String,
    val name: String,
    /** A saved contact, or a number you've texted before. Businesses never get reply nudges. */
    val personal: Boolean,
    val lastInbound: Boolean,
    val lastAt: Long,
    val lastBody: String,
)

/** A due date found in a text, with the conversation it came from. */
data class DueInThread(val threadKey: String, val from: String, val due: Due, val receivedAt: Long)

/**
 * Proactive nudges, computed on the phone from the inbox. Pure: the caller passes "now" and the zone.
 *  - Bills, EMIs, card dues, recharges and premiums due today to [dueWindowDays] days ahead
 *    (newest reminder per sender and date; one that says "paid" never shows up here).
 *  - Personal texts that have waited [replyAfterHours] hours to [replyWithinDays] days for a reply.
 */
object NudgeEngine {
    const val DUE_WINDOW_DAYS = 3
    const val REPLY_AFTER_HOURS = 20
    const val REPLY_WITHIN_DAYS = 7

    fun compute(
        now: Long,
        threads: List<NudgeThread>,
        dues: List<DueInThread>,
        tz: TimeZone = TimeZone.getDefault(),
        limit: Int = 5,
    ): List<Nudge> {
        val today = startOfDay(now, tz)
        val day = 86_400_000L
        val bills = dues
            .filter { it.due.dueAt >= today && it.due.dueAt <= today + DUE_WINDOW_DAYS * day }
            .groupBy { it.from to it.due.dueAt }.values.map { g -> g.maxBy { it.receivedAt } }
            .sortedBy { it.due.dueAt }
            .map { d ->
                val days = ((d.due.dueAt - today) / day).toInt()
                val whenText = when (days) { 0 -> "today"; 1 -> "tomorrow"; else -> "in $days days" }
                val amount = d.due.amount?.let { " " + rupees(it) }.orEmpty()
                Nudge(NudgeKind.BILL_DUE, "${d.due.title}$amount due $whenText", "From ${d.from}", d.threadKey, d.due.dueAt)
            }
        val replies = threads
            .filter { it.personal && it.lastInbound }
            .filter { now - it.lastAt >= REPLY_AFTER_HOURS * 3_600_000L && now - it.lastAt <= REPLY_WITHIN_DAYS * day }
            .sortedByDescending { it.lastAt }
            .map { t ->
                val days = ((today - startOfDay(t.lastAt, tz)) / day).toInt().coerceAtLeast(1)
                Nudge(NudgeKind.REPLY, "Reply to ${t.name}?", "Their text from ${if (days == 1) "yesterday" else "$days days ago"}: " +
                    t.lastBody.replace('\n', ' ').take(60), t.threadKey, t.lastAt)
            }
        return (bills + replies.take(3)).take(limit)
    }

    fun startOfDay(t: Long, tz: TimeZone): Long = Calendar.getInstance(tz).apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** ₹1,24,500 in the Indian grouping; paise only when there are any. */
    fun rupees(v: Double): String {
        val whole = v.toLong()
        val paise = Math.round((v - whole) * 100).toInt()
        val s = whole.toString()
        val grouped = if (s.length <= 3) s else {
            val head = s.dropLast(3); val tail = s.takeLast(3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + tail
        }
        return "₹" + grouped + if (paise > 0) String.format(Locale.US, ".%02d", paise) else ""
    }
}
