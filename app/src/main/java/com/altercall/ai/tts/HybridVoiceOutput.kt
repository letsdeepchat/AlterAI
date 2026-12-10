package com.altercall.ai.tts

import com.altercall.ai.OfflineTts

/**
 * Neural voice with a SILENT fallback to the Android system TTS: if models are missing, corrupt,
 * too slow, still loading after [neuralWaitMs], or a chunk fails mid-call, the line is spoken by
 * the system engine instead. The caller never hears an error, and the call is never dropped.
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
        if (neuralReady && voice.family != TtsTier.SYSTEM) {
            if (neural.speak(text, voice, speed, usage)) { lastLabel = labelFor(voice); return true }
            if (stopped) return false
        }
        if (!systemReady) systemReady = system.init(usage = usage)
        lastLabel = "System voice"
        return systemReady && system.speak(text)
    }

    private fun labelFor(v: VoiceStyle): String {
        val s = neural.status.value
        return when (s.tier) {
            TtsTier.KOKORO -> if (v.family == TtsTier.KOKORO) "Kokoro · ${v.label}" else "Kokoro"
            TtsTier.PIPER -> "Piper (fast fallback)"
            TtsTier.SYSTEM -> "System voice"
        }
    }

    override fun stop() { stopped = true; neural.stop(); system.stop() }
    override fun release() { stop(); system.shutdown() }
    override fun label() = lastLabel
}

/** Creates per-session voice outputs; the neural engine itself is a process-wide singleton. */
class VoiceOutputFactory(
    private val context: android.content.Context,
    private val neural: NeuralTtsEngine,
    private val settings: com.altercall.data.prefs.SettingsRepository,
) {
    fun create(override: (() -> Pair<VoiceStyle, Float>)? = null): VoiceOutput = HybridVoiceOutput(
        neural = neural,
        system = OfflineTts(context),
        voiceProvider = override?.let { o -> suspend { o() } } ?: suspend {
            settings.current().let { VoiceCatalog.byId(it.voiceId) to it.speechRate }
        },
    )
}
