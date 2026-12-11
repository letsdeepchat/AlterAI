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
)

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
    internal fun notificationAction(action: String, key: Long): Boolean = svc?.notificationAction(action, key) ?: false
    fun toggleMute() = svc?.toggleMute()
    fun toggleSpeaker() = svc?.toggleSpeaker()
    fun toggleHold() = svc?.toggleHold()
    fun swap(): Boolean = svc?.swap() ?: false
    fun merge(): Boolean = svc?.merge() ?: false
    /** Answer the waiting call; [endCurrent] hangs up the call you're on first, otherwise Android holds it. */
    fun answerWaiting(endCurrent: Boolean): Boolean = svc?.answerWaiting(endCurrent) ?: false
    fun separate(key: Long): Boolean = svc?.separate(key) ?: false
    fun endParticipant(key: Long): Boolean = svc?.endParticipant(key) ?: false
    fun selectSim(id: String): Boolean = svc?.selectSim(id) ?: false
    fun dtmf(c: Char) = svc?.dtmf(c)
}
