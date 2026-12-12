package com.altercall.ai.copilot

import com.altercall.domain.CallerIntent
import java.util.Locale
import java.util.TimeZone

data class ActionItem(val kind: Kind, val text: String, val dueAt: Long?) {
    enum class Kind(val label: String) {
        CALL_BACK("Call back"), PAY("Payment"), SEND("Send"), MEET("Meeting"), DELIVERY("Delivery"), TODO("To do"),
    }

    /** Calendar title: "Call back · Ravi", or the item itself for a to-do. */
    fun title(who: String?): String = when {
        kind == Kind.TODO -> text.take(60)
        who.isNullOrBlank() -> kind.label
        else -> "${kind.label} · $who"
    }
}

data class CallSummary(val bullets: List<String>, val actions: List<ActionItem>, val warning: String? = null) {
    val isEmpty: Boolean get() = bullets.isEmpty() && actions.isEmpty()

    /** Plain text for Share › notes app, and for a calendar event's description. */
    fun asText(heading: String): String = buildString {
        appendLine(heading)
        warning?.let { appendLine("⚠ $it") }
        bullets.forEach { appendLine("• $it") }
        if (actions.isNotEmpty()) {
            appendLine("Action items:")
            actions.forEach { appendLine("☐ ${it.text}") }
        }
    }.trim()
}

/**
 * Copilot, post-call: a bulleted summary and action items, made on the phone when a call ends.
 *
 * Sources are what Callion legitimately has: the transcript of the part of the call the AI screened (Android doesn't
 * let a third-party dialer hear an ordinary call) and the note the user typed during the call. This is an extractive,
 * rule-based summariser, not a language model: it keeps the caller's most informative sentences, lifts out requests
 * with a time ("call me back tomorrow at 5", "pay the EMI by the 20th") and the user's own to-dos. Pure and offline.
 *
 * A caller the AI flagged for pressure tactics gets a warning instead of payment action items, so the summary never
 * turns a scammer's demand into a reminder to pay.
 */
object CallCopilot {

    data class Input(
        /** Contact name, or how the caller introduced themselves. */
        val who: String?,
        val intent: CallerIntent?,
        /** What the caller said, in order (the AI's own lines are left out). */
        val callerLines: List<String>,
        val note: String?,
        val endedAt: Long,
        /** The call was rejected as spam or the AI flagged a scam. */
        val flagged: Boolean = false,
    )

    const val MAX_BULLETS = 4
    const val MAX_ACTIONS = 4

    fun summarize(input: Input, tz: TimeZone = TimeZone.getDefault()): CallSummary {
        val scam = input.flagged || input.intent == CallerIntent.SCAM_URGENCY
        val bullets = mutableListOf<String>()
        val actions = mutableListOf<ActionItem>()

        purpose(input)?.let(bullets::add)

        val callerSentences = input.callerLines.flatMap(::sentences).filter { it.split(' ').size >= 4 && !isFiller(it) }
        callerSentences.mapIndexed { i, s -> Triple(i, s, informative(s)) }
            .filter { it.third > 0 }
            .sortedByDescending { it.third }.take(MAX_BULLETS - bullets.size).sortedBy { it.first }
            .forEach { bullets += "Caller: " + it.second.trimEnd('.') }

        val noteLines = input.note.orEmpty().lines().map { it.trim().removePrefix("-").removePrefix("•").trim() }.filter { it.isNotEmpty() }
        noteLines.filter { kindOf(it) == null && !isTodo(it) }.take(MAX_BULLETS).forEach { bullets += "Your note: $it" }

        // Action items: the user's own to-dos first, then what the caller asked for.
        for (line in noteLines) {
            val kind = kindOf(line) ?: if (isTodo(line)) ActionItem.Kind.TODO else null
            if (kind != null && !(scam && kind == ActionItem.Kind.PAY)) actions += ActionItem(kind, clean(line), SpokenTime.parse(line, input.endedAt, tz))
        }
        if (!scam) for (sentence in callerSentences) {
            val kind = kindOf(sentence) ?: continue
            if (kind == ActionItem.Kind.TODO) continue
            if (actions.any { it.kind == kind }) continue
            actions += ActionItem(kind, clean(sentence), SpokenTime.parse(sentence, input.endedAt, tz))
        }

        return CallSummary(
            bullets = bullets.distinct().take(MAX_BULLETS + 2),
            actions = actions.distinctBy { it.text.lowercase(Locale.ROOT) }.take(MAX_ACTIONS),
            warning = if (scam) "The AI flagged pressure tactics on this call. Don't pay, and never share a code or OTP." else null,
        )
    }

    private fun purpose(i: Input): String? {
        val why = when (i.intent) {
            CallerIntent.DELIVERY -> "a delivery"
            CallerIntent.BANK_VERIFIED -> "their bank or another institution"
            CallerIntent.PERSONAL -> "something personal"
            CallerIntent.TELEMARKETING -> "a sales pitch"
            CallerIntent.SCAM_URGENCY -> "something urgent (possible scam)"
            else -> null
        }
        return when {
            why != null && !i.who.isNullOrBlank() -> "${i.who} called about $why"
            why != null -> "Called about $why"
            else -> null
        }
    }

    private fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }

    private val FILLER = Regex("^(hello|hi|hey|yes|yeah|no|okay|ok|thank you|thanks|sure|hmm|bye|good (morning|afternoon|evening))\\b.{0,12}$", RegexOption.IGNORE_CASE)
    private fun isFiller(s: String) = FILLER.matches(s.trim())

    /** How much a caller sentence carries: numbers, times, money, places and requests score; chit-chat doesn't. */
    private fun informative(s: String): Int {
        val l = " " + s.lowercase(Locale.ROOT) + " "
        var score = 0
        if (Regex("\\d").containsMatchIn(l)) score += 2
        if (SpokenTime.parse(s, 0L, TimeZone.getTimeZone("UTC")) != null) score += 2
        if (Regex("(₹|\\brs\\.?\\s?\\d|rupees|\\binr\\b)").containsMatchIn(l)) score += 2
        if (kindOf(s) != null) score += 3
        if (Regex(" (my name is|this is|i'm calling|i am calling|calling from|regarding|about your) ").containsMatchIn(l)) score += 2
        if (Regex(" (address|gate|building|flat|order|parcel|account|policy|appointment|interview|meeting) ").containsMatchIn(l)) score += 1
        return score
    }

    private fun kindOf(s: String): ActionItem.Kind? {
        val l = " " + s.lowercase(Locale.ROOT) + " "
        return when {
            Regex(" (call (me |us |him |her )?back|call me|give me a call|ring me|callback|call (him|her|them)) ").containsMatchIn(l) -> ActionItem.Kind.CALL_BACK
            Regex(" (pay|payment|transfer|emi|due|deposit|₹|rs\\.? ?\\d)").containsMatchIn(l) -> ActionItem.Kind.PAY
            Regex(" (send|share|email|e-mail|whatsapp|forward|upload)\\b").containsMatchIn(l) -> ActionItem.Kind.SEND
            Regex(" (meet|meeting|visit|come over|appointment|interview)\\b").containsMatchIn(l) -> ActionItem.Kind.MEET
            Regex(" (deliver|delivery|parcel|package|pick ?up|collect)\\b").containsMatchIn(l) && SpokenTime.parse(s, 0L, TimeZone.getTimeZone("UTC")) != null -> ActionItem.Kind.DELIVERY
            else -> null
        }
    }

    private fun isTodo(s: String): Boolean = Regex("^(todo|to do|remind|remember|need to|have to|must|don't forget|dont forget)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s.trim())

    private fun clean(s: String) = s.trim().trimEnd('.').replaceFirstChar { it.uppercase() }.let { if (it.length > 120) it.take(119) + "…" else it }
}
