package com.altercall.ai.receptionist

import com.altercall.domain.CallerIntent

/** What the AI receptionist does once it is confident about a caller's purpose. */
sealed interface RuleAction {
    /** Ring the user with the caller's summary (the default for real callers). */
    data object Ring : RuleAction
    /** Ask the caller to leave a message. */
    data object TakeMessage : RuleAction
    /** Say [text] to the caller and end the call, e.g. "Please leave the parcel at the door." */
    data class ReplyAndEnd(val text: String) : RuleAction
    /** Say the decline line and hang up. */
    data object Decline : RuleAction
    /** Keep a scammer talking to a slow, polite assistant until they give up (see [TimeWaster]). */
    data object KeepBusy : RuleAction
}

/**
 * The user's receptionist rules: one action per kind of caller. Only ever applied when the classifier is confident;
 * unclear callers still get the clarifying question. Family and friends can only be rung through or asked for a
 * message, never declined or kept busy, whatever is stored.
 */
data class ReceptionistRules(
    val delivery: RuleAction = RuleAction.Ring,
    val appointments: RuleAction = RuleAction.Ring,
    val personal: RuleAction = RuleAction.Ring,
    val sales: RuleAction = RuleAction.Decline,
    val scams: RuleAction = RuleAction.Decline,
) {
    fun actionFor(intent: CallerIntent): RuleAction? = when (intent) {
        CallerIntent.DELIVERY -> delivery.notKeepBusy()
        CallerIntent.BANK_VERIFIED -> appointments.notKeepBusy()
        CallerIntent.PERSONAL -> personal.takeIf { it == RuleAction.Ring || it == RuleAction.TakeMessage } ?: RuleAction.Ring
        CallerIntent.TELEMARKETING -> sales
        CallerIntent.SCAM_URGENCY -> scams
        CallerIntent.SILENCE, CallerIntent.UNKNOWN -> null
    }

    private fun RuleAction.notKeepBusy() = if (this == RuleAction.KeepBusy) RuleAction.Ring else this

    companion object {
        val DEFAULT = ReceptionistRules()

        /** Stored form of an action: "RING", "MESSAGE", "DECLINE", "KEEP_BUSY" or "REPLY:<text>". */
        fun encode(a: RuleAction): String = when (a) {
            RuleAction.Ring -> "RING"
            RuleAction.TakeMessage -> "MESSAGE"
            RuleAction.Decline -> "DECLINE"
            RuleAction.KeepBusy -> "KEEP_BUSY"
            is RuleAction.ReplyAndEnd -> "REPLY:" + a.text
        }

        fun decode(code: String?, default: RuleAction): RuleAction = when {
            code == null -> default
            code == "RING" -> RuleAction.Ring
            code == "MESSAGE" -> RuleAction.TakeMessage
            code == "DECLINE" -> RuleAction.Decline
            code == "KEEP_BUSY" -> RuleAction.KeepBusy
            code.startsWith("REPLY:") && code.length > 6 -> RuleAction.ReplyAndEnd(code.substring(6).take(MAX_REPLY))
            else -> default
        }

        const val MAX_REPLY = 200

        /** Ready-made replies for delivery callers. */
        val DELIVERY_REPLIES = listOf(
            "Please leave the parcel at the door. Thank you!",
            "Please leave it with the security guard at the gate. Thank you!",
            "Nobody can come to the door right now. Please try again after 6 PM. Thank you!",
        )
        val APPOINTMENT_REPLIES = listOf(
            "Please send the details by SMS and they'll get back to you. Thank you!",
        )
    }
}

/** A line the user can tap during screening for the assistant to say to the caller. */
data class CallQuickReply(val text: String, val endsCall: Boolean)

/** Replies offered on the call screen while the assistant is talking to someone, picked for what the caller said. */
object CallQuickReplies {
    fun forIntent(intent: CallerIntent?): List<CallQuickReply> = when (intent) {
        CallerIntent.DELIVERY -> listOf(
            CallQuickReply("Please leave it at the door. Thank you!", endsCall = true),
            CallQuickReply("Please leave it with the security guard. Thank you!", endsCall = true),
            CallQuickReply("Please hold, someone is coming to the door.", endsCall = false),
        )
        CallerIntent.BANK_VERIFIED -> listOf(
            CallQuickReply("Please send the details by SMS. Thank you!", endsCall = true),
            CallQuickReply("Please call back after 6 PM. Thank you!", endsCall = true),
            CallQuickReply("Please hold, they're coming to the phone.", endsCall = false),
        )
        CallerIntent.PERSONAL -> listOf(
            CallQuickReply("They'll call you back in 5 minutes.", endsCall = true),
            CallQuickReply("They can't talk right now. Please send a text.", endsCall = true),
            CallQuickReply("Please hold, they're coming to the phone.", endsCall = false),
        )
        CallerIntent.TELEMARKETING, CallerIntent.SCAM_URGENCY -> listOf(
            CallQuickReply("Not interested. Please remove this number from your list.", endsCall = true),
            CallQuickReply("Please send it in writing by SMS.", endsCall = true),
        )
        CallerIntent.SILENCE, CallerIntent.UNKNOWN, null -> listOf(
            CallQuickReply("Please send a text saying what this is about.", endsCall = true),
            CallQuickReply("They'll call you back later. Thank you!", endsCall = true),
            CallQuickReply("Please hold, they're coming to the phone.", endsCall = false),
        )
    }
}

/**
 * Time-waster mode for scam calls: instead of hanging up, the assistant plays a slow, chatty, polite listener that
 * never gives out anything (no names, numbers, codes or answers), so the scammer spends minutes on a phone that
 * can't be robbed instead of on someone who can. It stops after [MAX_TURNS] lines (about three minutes) or as soon
 * as the caller hangs up. The greeting has already said it's an AI assistant.
 */
object TimeWaster {
    val LINES = listOf(
        "Oh hello! Yes, yes, I'm listening. Just one minute, let me turn the stove down.",
        "Sorry, could you say that again? The line is a bit faint at my end.",
        "Okay. And which company did you say you were calling from?",
        "Wait, let me find my reading glasses. They were right here a moment ago.",
        "Found them. Now, what was it you needed? Please go slowly, I'm writing it all down.",
        "Oh, my pen has stopped working. Hold on, I'll get another one from the drawer.",
        "Alright, I have a pen now. Could you spell your name for me, letter by letter?",
        "And this is about which account, you said? There are so many these days.",
        "Let me just ask my nephew, he handles all these things. One moment, please.",
        "He's not picking up. Could you explain it to me once more, from the beginning?",
        "Sorry, the doorbell rang. Where were we?",
    )
    const val GOODBYE = "You know, I think I'll check this with my bank directly. Thank you for calling. Goodbye!"
    val MAX_TURNS = LINES.size
    /** Listen this long for the scammer each turn; long silences are part of the act. */
    const val LISTEN_MS = 12_000L

    fun line(turn: Int): String = LINES[turn.coerceIn(0, LINES.lastIndex)]
}
