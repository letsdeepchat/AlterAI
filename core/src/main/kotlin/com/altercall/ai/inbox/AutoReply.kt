package com.altercall.ai.inbox

import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsSpamClassifier
import java.util.Calendar
import java.util.TimeZone

enum class AutoReplyTrigger { MISSED_CALL, TEXT }

/**
 * "Driving, 6 to 7 PM on weekdays: reply to missed calls and texts from contacts."
 * [startMinute]/[endMinute] are minutes after midnight; a window that ends before it starts runs
 * past midnight (22:00 to 07:00). [days] is a bitmask, Monday = 1 … Sunday = 64.
 */
data class AutoReplyRule(
    val id: Long = 0,
    val name: String,
    val message: String,
    val startMinute: Int,
    val endMinute: Int,
    val days: Int = EVERY_DAY,
    val missedCalls: Boolean = true,
    val texts: Boolean = true,
    val contactsOnly: Boolean = true,
    val enabled: Boolean = true,
) {
    companion object {
        const val EVERY_DAY = 0b1111111
        const val WEEKDAYS = 0b0011111
        const val WEEKENDS = 0b1100000
    }
}

/** Ready-made rules the user can switch on with one tap. */
object AutoReplyPresets {
    val DRIVING = AutoReplyRule(name = "Driving", message = "I'm driving right now. I'll get back to you when I stop.", startMinute = 18 * 60, endMinute = 19 * 60, days = AutoReplyRule.WEEKDAYS)
    val MEETING = AutoReplyRule(name = "In a meeting", message = "I'm in a meeting. I'll call you back soon.", startMinute = 10 * 60, endMinute = 11 * 60, days = AutoReplyRule.WEEKDAYS)
    val SLEEPING = AutoReplyRule(name = "Sleeping", message = "I'm asleep. I'll reply in the morning. If it's urgent, call twice.", startMinute = 23 * 60, endMinute = 7 * 60)
    val ALL = listOf(DRIVING, MEETING, SLEEPING)
}

/**
 * Decides whether Callion may send an automatic reply. Conservative by design, because a reply is a
 * real SMS from the user's number:
 *  - only to ordinary mobile numbers: never to business sender IDs, short codes or emergency and
 *    service numbers (fewer than 10 digits), and never to spam or blocked numbers;
 *  - contacts only, unless the rule says otherwise;
 *  - at most one automatic reply per number every [MIN_GAP_MS] (30 minutes).
 */
object AutoReplyPolicy {
    const val MIN_GAP_MS = 30 * 60_000L
    const val MAX_LENGTH = 300

    fun activeRule(rules: List<AutoReplyRule>, now: Long, tz: TimeZone = TimeZone.getDefault()): AutoReplyRule? =
        rules.firstOrNull { it.enabled && it.message.isNotBlank() && isActive(it, now, tz) }

    fun isActive(rule: AutoReplyRule, now: Long, tz: TimeZone = TimeZone.getDefault()): Boolean {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val dayBit = dayBit(c.get(Calendar.DAY_OF_WEEK))
        return if (rule.startMinute == rule.endMinute) rule.days and dayBit != 0 // all day
        else if (rule.startMinute < rule.endMinute) minute in rule.startMinute until rule.endMinute && rule.days and dayBit != 0
        else {
            // Overnight: the part after midnight belongs to the day the window started.
            val prevBit = dayBit(if (c.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) Calendar.SATURDAY else c.get(Calendar.DAY_OF_WEEK) - 1)
            (minute >= rule.startMinute && rule.days and dayBit != 0) || (minute < rule.endMinute && rule.days and prevBit != 0)
        }
    }

    fun shouldReply(
        rule: AutoReplyRule,
        trigger: AutoReplyTrigger,
        number: String,
        isContact: Boolean,
        spamOrBlocked: Boolean,
        lastAutoReplyAt: Long?,
        now: Long,
    ): Boolean {
        if (!rule.enabled) return false
        if (trigger == AutoReplyTrigger.MISSED_CALL && !rule.missedCalls) return false
        if (trigger == AutoReplyTrigger.TEXT && !rule.texts) return false
        if (spamOrBlocked) return false
        if (rule.contactsOnly && !isContact) return false
        if (SmsSpamClassifier.senderKind(number, false) != SenderKind.PHONE_NUMBER) return false
        if (number.count { it.isDigit() } < 10) return false
        if (lastAutoReplyAt != null && now - lastAutoReplyAt < MIN_GAP_MS) return false
        return true
    }

    fun text(rule: AutoReplyRule): String = rule.message.trim().take(MAX_LENGTH)

    /** "6:00 PM – 7:00 PM · Weekdays". */
    fun describe(rule: AutoReplyRule): String {
        val days = when (rule.days) {
            AutoReplyRule.EVERY_DAY -> "Every day"
            AutoReplyRule.WEEKDAYS -> "Weekdays"
            AutoReplyRule.WEEKENDS -> "Weekends"
            else -> listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> rule.days and (1 shl i) != 0 }.joinToString(", ")
        }
        val window = if (rule.startMinute == rule.endMinute) "All day" else "${clock(rule.startMinute)} – ${clock(rule.endMinute)}"
        return "$window · $days"
    }

    fun clock(minute: Int): String {
        val h = minute / 60 % 24; val m = minute % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, m, if (h < 12) "AM" else "PM")
    }

    /** Calendar.DAY_OF_WEEK → our Monday-first bit. */
    private fun dayBit(dow: Int): Int = 1 shl ((dow + 5) % 7)
}
