package com.altercall.telecom

import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import java.util.concurrent.Executors

/**
 * Call audio routing + mic policy for AI screening.
 *
 * ── What a non-system app can and cannot do (Android 10–16) ─────────────────────────────
 *  • CANNOT write PCM into the call uplink or read the downlink: that needs
 *    CAPTURE_AUDIO_OUTPUT / AudioSource.VOICE_CALL / VOICE_DOWNLINK, which are
 *    signature|privileged. Google's own Call Screen relies on privileged platform hooks.
 *  • CAN route the call to the loudspeaker and control the uplink mute.
 *
 * So the only honest, shippable bridge is ACOUSTIC: caller audio plays on the loudspeaker and
 * the device mic hears it (for local STT); our TTS plays on the voice-call output and the mic
 * carries it to the caller. Consequences we accept and surface in the UI/README:
 *  • The uplink mic must be OPEN while the AI speaks, so room sound can reach the caller during
 *    AI turns. We mute it at every other moment (thinking, holding for the user).
 *  • Telecom mute is a global mic mute on most devices (it would also silence our own
 *    AudioRecord/SpeechRecognizer), so the mic is also open while listening.
 *  • Platform AEC/NS on the voice path may attenuate TTS on some devices; quality is OEM-dependent.
 */
class CallAudioRouter(private val service: InCallService) {

    enum class AiPhase { AI_SPEAKING, AI_LISTENING, AI_IDLE, HANDED_TO_USER }

    @Volatile private var endpoints: List<Any> = emptyList()   // List<CallEndpoint> on API 34+
    private val executor = Executors.newSingleThreadExecutor()

    fun onAvailableEndpoints(list: List<Any>) { endpoints = list }

    fun apply(phase: AiPhase) {
        when (phase) {
            AiPhase.AI_SPEAKING, AiPhase.AI_LISTENING -> { speaker(true); service.setMuted(false) }
            AiPhase.AI_IDLE -> { speaker(true); service.setMuted(true) }
            AiPhase.HANDED_TO_USER -> { speaker(false); service.setMuted(false) }
        }
    }

    /** Before AI answers: muted uplink, speaker on, so nothing from the room leaks on connect. */
    fun prepareForAi() = apply(AiPhase.AI_IDLE)

    fun setMuted(muted: Boolean) = service.setMuted(muted)

    fun speaker(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && endpoints.isNotEmpty()) {
            requestEndpoint34(on)
        } else {
            @Suppress("DEPRECATION")
            service.setAudioRoute(if (on) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun requestEndpoint34(on: Boolean) {
        val list = endpoints.filterIsInstance<CallEndpoint>()
        val wanted = if (on) list.firstOrNull { it.endpointType == CallEndpoint.TYPE_SPEAKER }
        else list.firstOrNull { it.endpointType == CallEndpoint.TYPE_WIRED_HEADSET }
            ?: list.firstOrNull { it.endpointType == CallEndpoint.TYPE_BLUETOOTH }
            ?: list.firstOrNull { it.endpointType == CallEndpoint.TYPE_EARPIECE }
        wanted ?: return
        service.requestCallEndpointChange(wanted, executor, object : OutcomeReceiver<Void, CallEndpointException> {
            override fun onResult(result: Void?) = Unit
            override fun onError(error: CallEndpointException) = Unit
        })
    }

    fun release() = executor.shutdown()
}
