package com.altercall.ai.copilot

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Finds when something should happen in a spoken or typed sentence: "tomorrow at 5", "on Monday morning",
 * "in two hours", "by 15 Dec", "tonight". Pure and offline. Returns epoch millis, or null when the sentence names
 * no time at all. Times without am/pm read as business hours (1–7 → pm, 8–11 → am).
 */
object SpokenTime {

    fun parse(text: String, now: Long, tz: TimeZone = TimeZone.getDefault()): Long? {
        val t = " " + text.lowercase(Locale.ROOT).replace(Regex("[,.!?]"), " ").replace(Regex("\\s+"), " ") + " "
        relative(t)?.let { return now + it }

        val cal = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var dayOffset: Int? = null
        var explicitDate = false
        when {
            " day after tomorrow " in t || " parso " in t -> dayOffset = 2
            " tomorrow " in t || " tmrw " in t || " tmr " in t -> dayOffset = 1
            " today " in t || " tonight " in t || " this evening " in t || " this afternoon " in t -> dayOffset = 0
            " next week " in t -> dayOffset = 7
        }
        if (dayOffset == null) WEEKDAYS.entries.firstOrNull { (name, _) -> Regex(" (on |this |next )?$name ").containsMatchIn(t) }?.let { (_, dow) ->
            val today = cal.get(Calendar.DAY_OF_WEEK)
            dayOffset = ((dow - today + 7) % 7).let { if (it == 0) 7 else it }
        }
        if (dayOffset == null) date(t, cal)?.let { (m, d) ->
            val c = Calendar.getInstance(tz).apply { timeInMillis = now; set(Calendar.MONTH, m); set(Calendar.DAY_OF_MONTH, d) }
            if (c.timeInMillis < now - DAY) c.add(Calendar.YEAR, 1)
            cal.set(Calendar.YEAR, c.get(Calendar.YEAR)); cal.set(Calendar.MONTH, m); cal.set(Calendar.DAY_OF_MONTH, d)
            explicitDate = true
        }

        val hm = clock(t) ?: when {
            " tonight " in t || " evening " in t -> 19 to 0
            " afternoon " in t -> 15 to 0
            " noon " in t -> 12 to 0
            " morning " in t -> 10 to 0
            else -> null
        }
        if (dayOffset == null && !explicitDate && hm == null) return null

        dayOffset?.let { cal.add(Calendar.DAY_OF_YEAR, it) }
        val (h, m) = hm ?: (10 to 0)
        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
        // "at 5" with no day: today if that's still ahead, otherwise tomorrow.
        if (dayOffset == null && !explicitDate && cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private const val DAY = 86_400_000L

    private val WEEKDAYS = linkedMapOf(
        "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY, "wednesday" to Calendar.WEDNESDAY, "thursday" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY, "saturday" to Calendar.SATURDAY, "sunday" to Calendar.SUNDAY,
    )
    private val NUMBER_WORDS = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "half an" to 30)
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** "in 2 hours", "in half an hour", "in 30 minutes". */
    private fun relative(t: String): Long? {
        Regex(" in half an hour ").find(t)?.let { return 30 * 60_000L }
        val m = Regex(" in (\\d{1,3}|a|an|one|two|three|four|five|ten|fifteen|twenty|thirty) (min|mins|minute|minutes|hour|hours|hr|hrs) ").find(t) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: NUMBER_WORDS[m.groupValues[1]] ?: return null
        return if (m.groupValues[2].startsWith("h")) n * 3_600_000L else n * 60_000L
    }

    /** "5 pm", "5:30pm", "at 5", "17:30". */
    private fun clock(t: String): Pair<Int, Int>? {
        Regex(" (\\d{1,2})(?::|\\.)?(\\d{2})? ?(am|pm|a m|p m) ").find(t)?.let { m ->
            var h = m.groupValues[1].toInt(); val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h !in 1..12 || min > 59) return null
            val pm = m.groupValues[3].startsWith("p")
            if (pm && h < 12) h += 12
            if (!pm && h == 12) h = 0
            return h to min
        }
        Regex(" ([01]?\\d|2[0-3]):([0-5]\\d) ").find(t)?.let { m -> return businessHour(m.groupValues[1].toInt()) to m.groupValues[2].toInt() }
        Regex(" (at|by|around) (\\d{1,2})( o'?clock)? ").find(t)?.let { m ->
            val h = m.groupValues[2].toInt()
            if (h in 1..12) return businessHour(h) to 0
        }
        return null
    }

    private fun businessHour(h: Int) = if (h in 1..7) h + 12 else h

    private const val MONTH = "(jan|january|feb|february|mar|march|apr|april|may|jun|june|jul|july|aug|august|sep|sept|september|oct|october|nov|november|dec|december)"
    private val DAY_MONTH = Regex(" (\\d{1,2})(st|nd|rd|th)? (of )?$MONTH ")
    private val MONTH_DAY = Regex(" $MONTH (\\d{1,2})(st|nd|rd|th)? ")

    /** "15 dec", "dec 15", "15th of december", "15/12", "by the 20th". Month is 0-based. */
    private fun date(t: String, cal: Calendar): Pair<Int, Int>? {
        DAY_MONTH.find(t)?.let { m ->
            val d = m.groupValues[1].toInt()
            if (d in 1..31) return MONTHS.indexOf(m.groupValues[4].take(3)) to d
        }
        MONTH_DAY.find(t)?.let { m ->
            val d = m.groupValues[2].toInt()
            if (d in 1..31) return MONTHS.indexOf(m.groupValues[1].take(3)) to d
        }
        Regex(" (\\d{1,2})/(\\d{1,2}) ").find(t)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt() - 1
            if (mo in 0..11 && d in 1..31) return mo to d
        }
        Regex(" (on|by) (the )?(\\d{1,2})(st|nd|rd|th) ").find(t)?.let { m ->
            val d = m.groupValues[3].toInt()
            if (d in 1..31) return (if (d >= cal.get(Calendar.DAY_OF_MONTH)) cal.get(Calendar.MONTH) else (cal.get(Calendar.MONTH) + 1) % 12) to d
        }
        return null
    }
}
