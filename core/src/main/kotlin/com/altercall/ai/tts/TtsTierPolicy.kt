package com.altercall.ai.tts

/** Which on-device synthesiser to use. Ordered by naturalness. */
enum class TtsTier { KOKORO, PIPER, SYSTEM }

/**
 * Tier selection from measured real-time factor (RTF = synthesis time / audio duration).
 *
 *  - Kokoro is used when it is installed, intact, and its measured RTF ≤ [kokoroMaxRtf] (0.8):
 *    below that, chunk n+1 is always ready before chunk n finishes playing, so speech
 *    streams without gaps even with a 20% safety margin for thermal throttling.
 *  - Otherwise Piper (VITS, ~5–10× cheaper) if installed and RTF ≤ [piperMaxRtf].
 *  - Otherwise the Android system TTS (silent fallback; robotic but always available).
 *
 * Unmeasured models are optimistically allowed (RTF null) so a fresh install uses Kokoro
 * immediately; the warm-up benchmark then corrects the choice.
 */
class TtsTierPolicy(
    private val kokoroMaxRtf: Double = 0.8,
    private val piperMaxRtf: Double = 1.0,
) {
    data class ModelState(val installed: Boolean, val intact: Boolean, val rtf: Double?)

    /**
     * @param lowMemory ActivityManager.isLowRamDevice / < 3 GB RAM: Kokoro int8 needs ~150–250 MB
     *   resident, Piper ~40–60 MB, so Piper wins whenever it is usable.
     */
    fun choose(kokoro: ModelState, piper: ModelState, preferred: TtsTier = TtsTier.KOKORO, lowMemory: Boolean = false): TtsTier {
        val kokoroOk = kokoro.installed && kokoro.intact && (kokoro.rtf == null || kokoro.rtf <= kokoroMaxRtf)
        val piperOk = piper.installed && piper.intact && (piper.rtf == null || piper.rtf <= piperMaxRtf)
        return when {
            (preferred == TtsTier.PIPER || lowMemory) && piperOk -> TtsTier.PIPER
            preferred == TtsTier.SYSTEM -> TtsTier.SYSTEM
            kokoroOk -> TtsTier.KOKORO
            piperOk -> TtsTier.PIPER
            else -> TtsTier.SYSTEM
        }
    }

    companion object {
        fun rtf(synthesisMs: Long, samples: Int, sampleRate: Int): Double =
            if (samples <= 0 || sampleRate <= 0) Double.POSITIVE_INFINITY
            else synthesisMs / (samples * 1000.0 / sampleRate)
    }
}
