package com.altercall.telecom

import com.altercall.ai.LiveScreeningState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

enum class CallUiState { RINGING, DIALING, ACTIVE, HOLDING, AI_SCREENING, AI_ESCALATED, DISCONNECTED }

data class CallUi(
    val label: String,
    val number: String?,
    val state: CallUiState,
    val connectedAtMs: Long? = null,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val riskScore: Double? = null,
    val reason: String? = null,
    val summary: String? = null,
    val recordId: Long? = null,
    /** Offline caller ID lines: network name, number series, earlier introduction. */
    val info: List<String> = emptyList(),
    /** Other calls, conference participants and what can be done with them. */
    val multi: MultiCall.Plan = MultiCall.Plan(),
    /** Dual-SIM with "Ask every time": the SIMs this call can be placed from. */
    val sims: List<SimChoice> = emptyList(),
    /** 1.0.9 Scam Guard: the other party is a saved contact. */
    val known: Boolean = false,
    /** 1.0.9 Scam Guard: the user placed this call. */
    val outgoing: Boolean = false,
    /** 1.2.0: where the call's audio plays and whether Bluetooth can take it. */
    val audio: AudioRoutes = AudioRoutes(),
    /** 1.2.0 copilot: "Likely delivery" for an unknown caller, and the clue behind it. */
    val predicted: String? = null,
    val predictedWhy: String? = null,
    /** 1.2.0: the note typed in the call screen during this call. */
    val note: String? = null,
    /** 1.5.0: which call the note belongs to, and whether it has reached the database. */
    val noteKey: Long = 0,
    val noteSave: NoteSave = NoteSave.IDLE,
)

/** Where the in-call note stands, so a note that couldn't be saved never looks saved. */
enum class NoteSave { IDLE, SAVING, SAVED, FAILED }

/** The last call that ended, kept for [com.altercall.ai.guard.OtpGuard.GRACE_MS] so a code that arrives just after is still guarded. */
data class EndedCall(val label: String, val number: String?, val known: Boolean, val outgoing: Boolean, val endedAt: Long)

data class SimChoice(val id: String, val label: String)

/**
 * Process-wide bridge between the bound InCallService and the UI (InCallActivity, notifications).
 * The UI never touches android.telecom.Call directly.
 */
class CallManager {
    private val _call = MutableStateFlow<CallUi?>(null)
    val call: StateFlow<CallUi?> = _call.asStateFlow()

    private val _live = MutableStateFlow<LiveScreeningState?>(null)
    val live: StateFlow<LiveScreeningState?> = _live.asStateFlow()

    private var serviceRef = WeakReference<AlterInCallService>(null)

    @Volatile private var lastEnded: EndedCall? = null
    internal fun recordEnded(e: EndedCall) { lastEnded = e }

    /**
     * The call a text arriving now belongs to, for the OTP-on-call guard: the connected call (active, on hold or
     * dialling, never one the AI is still screening), or the last one that ended within the grace period.
     */
    fun guardContext(now: Long = System.currentTimeMillis()): com.altercall.ai.guard.CallContext? {
        val c = _call.value
        if (c != null && c.state in GUARDED_STATES) {
            return com.altercall.ai.guard.CallContext(true, null, c.known, c.label, c.number, c.outgoing)
        }
        val e = lastEnded ?: return null
        val ago = now - e.endedAt
        if (ago !in 0..com.altercall.ai.guard.OtpGuard.GRACE_MS) return null
        return com.altercall.ai.guard.CallContext(false, ago, e.known, e.label, e.number, e.outgoing)
    }

    internal fun attach(s: AlterInCallService) { serviceRef = WeakReference(s) }
    internal fun detach(s: AlterInCallService) { if (serviceRef.get() === s) serviceRef.clear() }
    internal fun publish(ui: CallUi?) { _call.value = ui }
    internal fun publishLive(state: LiveScreeningState?) { _live.value = state }

    private val svc get() = serviceRef.get()

    /** A bound InCallService with at least one call that hasn't disconnected. */
    fun hasLiveCall(): Boolean = svc?.hasLiveCall == true

    // Each returns false when there was no live call to act on (the caller then clears stale UI).
    fun answer(): Boolean = svc?.answerFocused() ?: false
    fun decline(): Boolean = svc?.declineFocused() ?: false
    /** Decline the ringing call and text the caller [text] (a quick response). */
    fun declineWithMessage(text: String): Boolean = svc?.declineWithMessage(text) ?: false
    fun hangUp(): Boolean = svc?.hangUpFocused() ?: false
    fun takeOver(): Boolean = svc?.takeOver() ?: false
    /** 1.3.0: the screening assistant says [text] to the caller, then hangs up when [endCall] is set. */
    fun sayForMe(text: String, endCall: Boolean): Boolean = svc?.sayForMe(text, endCall) ?: false
    internal fun notificationAction(action: String, key: Long): Boolean = svc?.notificationAction(action, key) ?: false
    fun toggleMute() = svc?.toggleMute()
    fun toggleSpeaker() = svc?.toggleSpeaker()
    fun toggleHold() = svc?.toggleHold()
    fun toggleBluetooth() = svc?.toggleBluetooth()
    fun setNote(key: Long, text: String) = svc?.setNote(key, text)
    fun swap(): Boolean = svc?.swap() ?: false
    fun merge(): Boolean = svc?.merge() ?: false
    /** Answer the waiting call; [endCurrent] hangs up the call you're on first, otherwise Android holds it. */
    fun answerWaiting(endCurrent: Boolean): Boolean = svc?.answerWaiting(endCurrent) ?: false
    fun separate(key: Long): Boolean = svc?.separate(key) ?: false
    fun endParticipant(key: Long): Boolean = svc?.endParticipant(key) ?: false
    fun selectSim(id: String): Boolean = svc?.selectSim(id) ?: false
    fun dtmf(c: Char) = svc?.dtmf(c)

    private companion object {
        val GUARDED_STATES = setOf(CallUiState.ACTIVE, CallUiState.HOLDING, CallUiState.DIALING, CallUiState.AI_ESCALATED)
    }
}
