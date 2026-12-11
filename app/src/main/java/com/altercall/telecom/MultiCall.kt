package com.altercall.telecom

/**
 * Works out what the call screen shows and offers when there is more than one call: call waiting, a held call,
 * a conference. Pure Kotlin on a snapshot of the calls, so it can be tested without Telecom.
 */
object MultiCall {

    enum class State { RINGING, DIALING, SELECT_SIM, ACTIVE, HOLDING }

    /** One call as Telecom reports it. [parentKey] is set for a conference participant. */
    data class Line(
        val key: Long,
        val label: String,
        val state: State,
        val parentKey: Long? = null,
        val conference: Boolean = false,
        /** Telecom allows holding it (CAPABILITY_HOLD). */
        val canHold: Boolean = false,
        /** Another call can be merged with it (conferenceable calls, or CAPABILITY_MERGE_CONFERENCE). */
        val canMerge: Boolean = false,
        /** Conference participant that can be split off into a private call. */
        val canSeparate: Boolean = false,
        /** Conference participant that can be hung up on its own. */
        val canDisconnect: Boolean = false,
        /** The AI screener owns this call's audio: no call controls until the user takes over. */
        val aiBusy: Boolean = false,
    )

    data class Plan(
        /** The other top-level calls (usually the one on hold), shown above the focused call. */
        val others: List<Other> = emptyList(),
        /** People in the focused conference. */
        val participants: List<Participant> = emptyList(),
        val canHold: Boolean = false,
        val canSwap: Boolean = false,
        val canMerge: Boolean = false,
        val canAddCall: Boolean = false,
        /** Focused call is ringing while you're on this call: offer Hold & answer / End & answer. */
        val waitingBehind: String? = null,
    )

    data class Other(val key: Long, val label: String, val status: String)
    data class Participant(val key: Long, val label: String, val canSeparate: Boolean, val canDisconnect: Boolean)

    fun plan(lines: List<Line>, focusKey: Long?): Plan {
        val top = lines.filter { it.parentKey == null }
        val f = top.firstOrNull { it.key == focusKey } ?: return Plan()
        val others = top.filter { it.key != f.key }
        val idle = !f.aiBusy
        return Plan(
            others = others.map { Other(it.key, it.label, status(it.state)) },
            participants = if (f.conference) lines.filter { it.parentKey == f.key }
                .map { Participant(it.key, it.label, it.canSeparate, it.canDisconnect) } else emptyList(),
            canHold = idle && f.canHold && (f.state == State.ACTIVE || f.state == State.HOLDING),
            canSwap = idle && f.state == State.ACTIVE && others.any { it.state == State.HOLDING },
            canMerge = idle && f.state == State.ACTIVE && f.canMerge,
            // GSM allows one active and one held call: a third needs a merge first.
            canAddCall = idle && f.state == State.ACTIVE && others.isEmpty(),
            waitingBehind = if (f.state == State.RINGING) others.firstOrNull {
                it.state == State.ACTIVE || it.state == State.HOLDING || it.state == State.DIALING
            }?.label else null,
        )
    }

    fun status(s: State): String = when (s) {
        State.RINGING -> "Incoming"
        State.DIALING, State.SELECT_SIM -> "Calling…"
        State.ACTIVE -> "On call"
        State.HOLDING -> "On hold"
    }
}
