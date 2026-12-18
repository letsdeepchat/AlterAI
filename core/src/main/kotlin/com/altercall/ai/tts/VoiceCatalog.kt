package com.altercall.ai.tts

/** Accent of a voice style, with the espeak-ng voice that phonemises text in that accent. */
enum class VoiceAccent(val label: String, val espeakVoice: String) {
    US("American English", "en-us"),
    /** espeak-ng has no voice called "en-gb"; asking for it aborts sherpa natively. RP is the British voice Kokoro and Piper's VCTK were trained with. */
    UK("British English", "en-gb-x-rp"),
}

/**
 * Voice styles exposed in Rules › Voice style. The id is "<family>:<speaker>". The speaker maps to
 * a Kokoro speaker index (sid) through the Kokoro manifest's "speakers", and to a matching Piper
 * speaker (same accent and gender) through the Piper manifest's "voice_map", so a different model
 * build with another speaker order needs no code change.
 */
data class VoiceStyle(
    val id: String,
    val family: TtsTier,
    val speaker: String,
    val label: String,
    val description: String,
    val accent: VoiceAccent = VoiceAccent.US,
    val male: Boolean = false,
)

object VoiceCatalog {
    val KOKORO = listOf(
        VoiceStyle("kokoro:af_heart", TtsTier.KOKORO, "af_heart", "Heart", "US · warm, expressive (default)"),
        VoiceStyle("kokoro:af_bella", TtsTier.KOKORO, "af_bella", "Bella", "US · bright, friendly"),
        VoiceStyle("kokoro:af_nicole", TtsTier.KOKORO, "af_nicole", "Nicole", "US · soft, calm"),
        VoiceStyle("kokoro:af_sarah", TtsTier.KOKORO, "af_sarah", "Sarah", "US · neutral, professional"),
        VoiceStyle("kokoro:am_michael", TtsTier.KOKORO, "am_michael", "Michael", "US · male, steady", male = true),
        VoiceStyle("kokoro:am_adam", TtsTier.KOKORO, "am_adam", "Adam", "US · male, deep", male = true),
        VoiceStyle("kokoro:bf_emma", TtsTier.KOKORO, "bf_emma", "Emma", "UK · clear, polished", VoiceAccent.UK),
        VoiceStyle("kokoro:bf_isabella", TtsTier.KOKORO, "bf_isabella", "Isabella", "UK · gentle", VoiceAccent.UK),
        VoiceStyle("kokoro:bm_george", TtsTier.KOKORO, "bm_george", "George", "UK · male, formal", VoiceAccent.UK, male = true),
        VoiceStyle("kokoro:bm_lewis", TtsTier.KOKORO, "bm_lewis", "Lewis", "UK · male, relaxed", VoiceAccent.UK, male = true),
    )
    val PIPER = listOf(
        VoiceStyle("piper:default", TtsTier.PIPER, "default", "Piper", "Fast voice · US female, lightest on battery"),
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

/** One Piper speaker standing in for a voice style when Piper is the engine in use. */
data class PiperVoice(
    val sid: Int,
    /** Multiplies the user's speed so every speaker talks at about the same pace as Kokoro. */
    val speedScale: Float = 1f,
    /** Human description, e.g. "VCTK p300 · American female". */
    val label: String = "",
)

/** What actually gets passed to sherpa for one line of speech. */
data class ResolvedVoice(
    val tier: TtsTier,
    val sid: Int,
    val speed: Float,
    /** espeak-ng voice for Kokoro's per-call language; null keeps the model default (Piper always). */
    val lang: String?,
    /** For the UI: what the chip plays as on this phone. */
    val description: String,
    /**
     * True when the loaded model has this chip's own speaker (Kokoro) or its own mapped speaker (Piper's voice_map).
     * False means it would fall back to another speaker, which Preview reports as an error instead of playing it.
     */
    val exact: Boolean = true,
)

/**
 * Key for synthesised audio (1.4.0). Every field that changes the sound is in it, so two chips, two speeds or two
 * texts can never share a cached clip: before this, nothing tied a clip to the voice it was made with.
 */
data class VoiceCacheKey(
    val voiceId: String,
    val tier: TtsTier,
    val sid: Int,
    val lang: String?,
    /** Speed in hundredths (1.00× = 100), so 1.0f and 0.99999f are one key but 1.00× and 1.05× are two. */
    val speedPct: Int,
    val text: String,
) {
    companion object {
        fun of(voiceId: String, r: ResolvedVoice, text: String) =
            VoiceCacheKey(voiceId, r.tier, r.sid, r.lang, kotlin.math.round(r.speed * 100f).toInt(), text.trim())
    }
}

/**
 * Maps a selected voice style onto the engine that is actually loaded.
 *
 * Before 1.0.3 a Kokoro chip played through Piper always used speaker 0, so on phones where Kokoro
 * is too slow every chip previewed the same voice. Now:
 *  - Kokoro loaded: the chip's own Kokoro speaker, phonemised in its accent (US or British).
 *  - Piper loaded: the Piper speaker the manifest's "voice_map" assigns to that chip (same accent
 *    and gender, pace-matched), falling back to "default", then speaker 0 for a one-speaker model.
 */
object VoiceRouting {
    private const val MIN_SPEED = 0.5f
    private const val MAX_SPEED = 2.0f

    fun resolve(
        voice: VoiceStyle,
        loaded: TtsTier,
        kokoroSpeakers: Map<String, Int>,
        piperVoices: Map<String, PiperVoice>,
        userSpeed: Float,
        numSpeakers: Int = Int.MAX_VALUE,
    ): ResolvedVoice {
        val speed = VoiceCatalog.clampSpeed(userSpeed)
        fun valid(sid: Int) = sid.coerceIn(0, (numSpeakers - 1).coerceAtLeast(0))
        return when (loaded) {
            TtsTier.KOKORO -> {
                // The Piper chip on a phone that can only run Kokoro: play the default Kokoro voice.
                val style = if (voice.family == TtsTier.KOKORO) voice else VoiceCatalog.byId(VoiceCatalog.DEFAULT_ID)
                val own = kokoroSpeakers[style.speaker]?.takeIf { it in 0 until numSpeakers }
                val sid = own ?: kokoroSpeakers[VoiceCatalog.byId(VoiceCatalog.DEFAULT_ID).speaker] ?: 0
                ResolvedVoice(TtsTier.KOKORO, valid(sid), speed, style.accent.espeakVoice, "Kokoro · ${style.label} (${style.accent.label})",
                    exact = own != null && voice.family == TtsTier.KOKORO)
            }
            TtsTier.PIPER -> {
                val own = piperVoices[voice.speaker]
                val p = own ?: piperVoices["default"]
                val desc = when {
                    p == null -> "Piper · one-speaker model, every style sounds the same"
                    p.label.isNotBlank() -> "Piper · ${p.label}"
                    else -> "Piper · speaker ${p.sid}"
                }
                ResolvedVoice(TtsTier.PIPER, valid(p?.sid ?: 0), (speed * (p?.speedScale ?: 1f)).coerceIn(MIN_SPEED, MAX_SPEED), null, desc,
                    exact = own != null && own.sid in 0 until numSpeakers)
            }
            TtsTier.SYSTEM -> ResolvedVoice(TtsTier.SYSTEM, 0, speed, null, "Android system voice")
        }
    }

    /**
     * Chips that would sound the same on the loaded model: groups of selectable voice ids that resolve to one speaker
     * and accent. Empty for the shipped Kokoro v1.0 and Piper VCTK manifests (unit-tested); Rules › Voice style warns
     * when a different model build makes it non-empty.
     */
    fun collisions(
        loaded: TtsTier,
        kokoroSpeakers: Map<String, Int>,
        piperVoices: Map<String, PiperVoice>,
        numSpeakers: Int = Int.MAX_VALUE,
    ): List<List<String>> {
        val chips = if (loaded == TtsTier.KOKORO) VoiceCatalog.KOKORO else VoiceCatalog.SELECTABLE
        return chips.groupBy { v ->
            val r = resolve(v, loaded, kokoroSpeakers, piperVoices, 1f, numSpeakers)
            r.sid to r.lang
        }.values.filter { it.size > 1 }.map { g -> g.map { it.id } }
    }
}
