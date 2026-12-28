package com.altercall.ai.tts

import android.media.AudioAttributes
import android.util.Log
import com.altercall.BuildConfig
import com.altercall.ai.OfflineTts

/**
 * Neural voice with a fallback to the Android system TTS, for live calls and the simulator: if models are missing,
 * corrupt, too slow, still loading after [neuralWaitMs], or a chunk fails mid-call, the line is spoken by the system
 * engine instead. The caller never hears an error, and the call is never dropped.
 *
 * 1.4.0: the fallback is no longer invisible to the user. A call that spoke with the system voice is recorded on the
 * engine ([NeuralTtsEngine.noteCallVoice]) and shown in Rules › Voice style; debug builds log every line's source. And
 * a call that started on the system voice because the model was still loading switches to the chosen voice as soon
 * as it is ready, instead of staying on the system voice for the whole call. Rules › Preview doesn't use this class
 * any more: it waits for the real voice or shows why it can't play (see [NeuralTtsEngine.prepareVoice]).
 */
class HybridVoiceOutput(
    private val neural: NeuralTtsEngine,
    private val system: OfflineTts,
    private val voiceProvider: suspend () -> Pair<VoiceStyle, Float>,
    private val neuralWaitMs: Long = 2_500,
) : VoiceOutput {

    private var usage = 0
    private var neuralReady = false
    private var systemReady = false
    @Volatile private var stopped = false
    @Volatile private var lastLabel = "System voice"

    override suspend fun prepare(usage: Int): Boolean {
        this.usage = usage
        stopped = false
        val (voice, _) = voiceProvider()
        if (voice.family != TtsTier.SYSTEM) neural.prewarm(voice.family) // no-op if already loading/loaded
        neuralReady = voice.family != TtsTier.SYSTEM && neural.awaitReady(neuralWaitMs)
        if (!neuralReady) systemReady = system.init(usage = usage)
        lastLabel = if (neuralReady) labelFor(voice) else "System voice"
        return neuralReady || systemReady
    }

    override suspend fun speak(text: String): Boolean {
        stopped = false
        val (voice, speed) = voiceProvider()
        // Preview and simulator: the engine unloads itself after a minute idle, so bring it back first.
        if (neuralReady && !neural.isReady) neuralReady = neural.awaitReady(neuralWaitMs)
        // Started on the system voice because the model was still loading: switch as soon as it is ready (no wait).
        if (!neuralReady && voice.family != TtsTier.SYSTEM && neural.isReady) neuralReady = true
        if (neuralReady && voice.family != TtsTier.SYSTEM) {
            if (neural.speak(text, voice, speed, usage)) {
                lastLabel = labelFor(voice)
                if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) neural.noteCallVoice(usedSystem = false)
                return true
            }
            if (stopped) return false
        }
        if (!systemReady) systemReady = system.init(usage = usage)
        lastLabel = "System voice"
        if (BuildConfig.DEBUG) Log.d(TAG, "speak voiceId=${voice.id} source=android-system-tts reason=${if (neuralReady) "neural line failed" else neural.failureReason()} usage=$usage")
        if (usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) neural.noteCallVoice(usedSystem = true)
        return systemReady && system.speak(text)
    }

    private companion object { const val TAG = "HybridVoiceOutput" }

    private fun labelFor(v: VoiceStyle): String = neural.describe(v)?.description ?: "System voice"

    override fun stop() { stopped = true; neural.stop(); system.stop() }
    override fun release() { stop(); system.shutdown() }
    override fun label() = lastLabel
}

/** Creates per-session voice outputs; the neural engine itself is a process-wide singleton. Open so call tests can speak silently. */
open class VoiceOutputFactory(
    private val context: android.content.Context,
    private val neural: NeuralTtsEngine,
    private val settings: com.altercall.data.prefs.SettingsRepository,
) {
    open fun create(neuralWaitMs: Long = 2_500, override: (() -> Pair<VoiceStyle, Float>)? = null): VoiceOutput = HybridVoiceOutput(
        neural = neural,
        system = OfflineTts(context),
        voiceProvider = override?.let { o -> suspend { o() } } ?: suspend {
            settings.current().let { VoiceCatalog.byId(it.voiceId) to it.speechRate }
        },
        neuralWaitMs = neuralWaitMs,
    )

    /** Screening pipeline step 5: load the chosen voice for a call (see [NeuralTtsEngine.loadForCall]). */
    open suspend fun loadForCall(timeoutMs: Long): Boolean =
        neural.loadForCall(VoiceCatalog.byId(settings.current().voiceId).family, timeoutMs)

    /** The AI is done with a call: free the voice now rather than on memory pressure. */
    open fun releaseAfterCall() = neural.releaseAfterCall()
}
