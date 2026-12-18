package com.altercall.ai.guard

import java.util.Calendar
import java.util.TimeZone

/** A trusted family member who gets a text when Scam Guard steps in on this phone. */
data class Guardian(val number: String, val name: String)

/**
 * Family guardian over SMS (1.3.0). When Scam Guard warns about a code, a UPI request or a debit that arrived during a
 * call with an unknown number, Callion can text the people the user chose ("Please call Asha now"). It is an
 * ordinary SMS from the user's own SIM: there is no server and no account. 1.4.0 lets the user pick up to
 * [MAX_GUARDIANS] guardians from their contacts in one pass (see [GuardianPicker]).
 *
 * What it never does: include the code, the text that arrived or the full caller number; send more than
 * [MAX_PER_DAY] alerts a day or more than one every [MIN_GAP_MS]; text anyone the user didn't add.
 */
object GuardianAlerts {
    /** 1.3.0 allowed two; the contact picker (1.4.0) is built for a family list of ten or more. */
    const val MAX_GUARDIANS = 30
    const val MAX_PER_DAY = 5
    const val MIN_GAP_MS = 10 * 60_000L

    /**
     * "Callion: Asha got a one-time code during a call from an unknown number ending 2110 at 6:14 PM. It may be a scam.
     * Please call Asha now." The text goes out from the owner's own number, so without a name it is written in the
     * first person: "Callion: I got a one-time code … Please call me now."
     */
    fun alert(owner: String?, kind: SensitiveKind, callerNumber: String?, at: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val who = ownerName(owner)
        val what = when (kind) {
            SensitiveKind.OTP -> "a one-time code"
            SensitiveKind.UPI_REQUEST -> "a UPI payment request"
            SensitiveKind.MONEY_SENT -> "a money-debited alert"
        }
        val tail = callerNumber?.filter { it.isDigit() }?.takeLast(4)?.takeIf { it.length == 4 }
        val from = if (tail != null) "an unknown number ending $tail" else "an unknown number"
        val (subject, callWho) = if (who == null) "I" to "me" else who to who
        return "Callion: $subject got $what during a call from $from at ${clock(at, tz)}. It may be a scam. Please call $callWho now."
    }

    /** Sent once when the user taps "Send a test text", so the guardian knows what the alerts are. */
    fun invite(owner: String?): String {
        val who = ownerName(owner)
        return if (who == null) {
            "Callion: I've added you as my family guardian. If a scam call is suspected on my phone, " +
                "you'll get a text asking you to call me. Codes and messages are never shared."
        } else {
            "Callion: $who added you as a family guardian. If a scam call is suspected on their phone, " +
                "you'll get a text asking you to call them. Codes and messages are never shared."
        }
    }

    /** True when another alert may go out now, given the times of earlier ones. */
    fun mayAlert(previous: List<Long>, now: Long): Boolean {
        val recent = previous.filter { now - it in 0 until 86_400_000L }
        if (recent.size >= MAX_PER_DAY) return false
        return recent.none { now - it < MIN_GAP_MS }
    }

    /** Only ordinary phone numbers (10 digits or more) can be guardians; never sender IDs or short codes. */
    fun validNumber(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty() || t.any { it.isLetter() }) return false
        return t.count { it.isDigit() } in 10..15
    }

    /** The owner's name, or null when none is set ("the owner" is the screener's placeholder until the user types one). */
    private fun ownerName(owner: String?): String? {
        val n = owner?.trim().orEmpty()
        return if (n.isEmpty() || n.equals("the owner", ignoreCase = true)) null else n.take(24).replaceFirstChar { it.uppercase() }
    }

    private fun clock(t: Long, tz: TimeZone): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = t }
        val h = c.get(Calendar.HOUR_OF_DAY); val m = c.get(Calendar.MINUTE)
        return "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")
    }
}
