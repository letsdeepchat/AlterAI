package com.altercall.ai.tts

/**
 * Voice styles exposed in Rules › Voice style. The id is "<family>:<speaker>" and maps to a
 * speaker index (sid) through the model's manifest.json, so a different model build with
 * another speaker order needs no code change.
 */
data class VoiceStyle(val id: String, val family: TtsTier, val speaker: String, val label: String, val description: String)

object VoiceCatalog {
    val KOKORO = listOf(
        VoiceStyle("kokoro:af_heart", TtsTier.KOKORO, "af_heart", "Heart", "US · warm, expressive (default)"),
        VoiceStyle("kokoro:af_bella", TtsTier.KOKORO, "af_bella", "Bella", "US · bright, friendly"),
        VoiceStyle("kokoro:af_nicole", TtsTier.KOKORO, "af_nicole", "Nicole", "US · soft, calm"),
        VoiceStyle("kokoro:af_sarah", TtsTier.KOKORO, "af_sarah", "Sarah", "US · neutral, professional"),
        VoiceStyle("kokoro:am_michael", TtsTier.KOKORO, "am_michael", "Michael", "US · male, steady"),
        VoiceStyle("kokoro:am_adam", TtsTier.KOKORO, "am_adam", "Adam", "US · male, deep"),
        VoiceStyle("kokoro:bf_emma", TtsTier.KOKORO, "bf_emma", "Emma", "UK · clear, polished"),
        VoiceStyle("kokoro:bf_isabella", TtsTier.KOKORO, "bf_isabella", "Isabella", "UK · gentle"),
        VoiceStyle("kokoro:bm_george", TtsTier.KOKORO, "bm_george", "George", "UK · male, formal"),
        VoiceStyle("kokoro:bm_lewis", TtsTier.KOKORO, "bm_lewis", "Lewis", "UK · male, relaxed"),
    )
    val PIPER = listOf(
        VoiceStyle("piper:default", TtsTier.PIPER, "default", "Piper", "Fast fallback voice"),
    )
    /** Never user-selectable: only the silent last-resort fallback when no neural model can run. */
    val SYSTEM = VoiceStyle("system:default", TtsTier.SYSTEM, "default", "System", "Android text-to-speech")

    const val DEFAULT_ID = "kokoro:af_heart"
    /** What Rules › Voice style offers. The robotic system voice is deliberately not in this list. */
    val SELECTABLE = KOKORO + PIPER

    /** Unknown or legacy ids (including the old "system:default") resolve to the default Kokoro voice. */
    fun byId(id: String?): VoiceStyle = SELECTABLE.firstOrNull { it.id == id } ?: SELECTABLE.first { it.id == DEFAULT_ID }

    /** Speed is passed to the model as a duration scale; clamp to a range that stays natural. */
    fun clampSpeed(speed: Float) = speed.coerceIn(0.75f, 1.35f)
}
