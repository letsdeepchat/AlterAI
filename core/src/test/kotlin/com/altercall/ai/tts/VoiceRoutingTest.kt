package com.altercall.ai.tts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The 1.0.2 bug: with Piper loaded, every voice chip played Piper speaker 0. */
class VoiceRoutingTest {
    private val kokoro = mapOf("af_heart" to 3, "af_bella" to 2, "af_nicole" to 6, "af_sarah" to 9, "am_adam" to 11,
        "am_michael" to 16, "bf_emma" to 21, "bf_isabella" to 22, "bm_george" to 26, "bm_lewis" to 27)
    // Same shape as tts_assets/.../piper/manifest.json "voice_map" (tools/make_tts_manifest.py).
    private val piper = mapOf(
        "af_heart" to PiperVoice(72, 0.88f, "VCTK p300 · American female"), "af_bella" to PiperVoice(27, 0.87f),
        "af_nicole" to PiperVoice(39, 0.85f), "af_sarah" to PiperVoice(45, 0.83f), "am_michael" to PiperVoice(38, 0.82f),
        "am_adam" to PiperVoice(29, 0.72f), "bf_emma" to PiperVoice(90, 0.94f), "bf_isabella" to PiperVoice(107, 0.82f),
        "bm_george" to PiperVoice(60, 0.74f), "bm_lewis" to PiperVoice(76, 0.78f), "default" to PiperVoice(22, 0.77f),
    )

    private fun r(v: VoiceStyle, tier: TtsTier, speed: Float = 1f) = VoiceRouting.resolve(v, tier, kokoro, piper, speed, numSpeakers = 109)

    @Test fun `every chip is a different Kokoro speaker in its own accent`() {
        val out = VoiceCatalog.KOKORO.map { r(it, TtsTier.KOKORO) }
        assertThat(out.map { it.sid }.toSet()).hasSize(VoiceCatalog.KOKORO.size)
        VoiceCatalog.KOKORO.zip(out).forEach { (v, rv) ->
            assertThat(rv.sid).isEqualTo(kokoro.getValue(v.speaker))
            assertThat(rv.lang).isEqualTo(if (v.speaker.startsWith("b")) "en-gb-x-rp" else "en-us")
        }
    }

    @Test fun `every chip is a different Piper speaker when Kokoro is too slow`() {
        val out = (VoiceCatalog.KOKORO + VoiceCatalog.PIPER).map { r(it, TtsTier.PIPER) }
        assertThat(out.map { it.sid }.toSet()).hasSize(VoiceCatalog.KOKORO.size + VoiceCatalog.PIPER.size)
        assertThat(out.all { it.lang == null }).isTrue()   // Piper's accent comes from the speaker, never a per-call voice
        assertThat(out.first().description).isEqualTo("Piper · VCTK p300 · American female")
    }

    @Test fun `Piper speed is pace-matched and still follows the slider`() {
        val adam = VoiceCatalog.byId("kokoro:am_adam")
        assertThat(r(adam, TtsTier.PIPER, 1f).speed).isWithin(1e-4f).of(0.72f)
        assertThat(r(adam, TtsTier.PIPER, 1.35f).speed).isWithin(1e-4f).of(0.972f)
        assertThat(r(adam, TtsTier.PIPER, 9f).speed).isAtMost(2f) // clamped
    }

    @Test fun `one-speaker Piper model falls back to speaker 0 and says so`() {
        val rv = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:bm_george"), TtsTier.PIPER, kokoro, emptyMap(), 1f, numSpeakers = 1)
        assertThat(rv.sid).isEqualTo(0)
        assertThat(rv.description).contains("one-speaker")
    }

    @Test fun `Piper chip on a Kokoro-only phone plays the default Kokoro voice`() {
        val rv = r(VoiceCatalog.byId("piper:default"), TtsTier.KOKORO)
        assertThat(rv.sid).isEqualTo(3)
        assertThat(rv.lang).isEqualTo("en-us")
    }

    @Test fun `accents only use espeak voices that exist (en-gb is not one and aborts sherpa)`() {
        assertThat(VoiceAccent.entries.map { it.espeakVoice }).containsExactly("en-us", "en-gb-x-rp")
        assertThat(VoiceCatalog.KOKORO.filter { it.accent == VoiceAccent.UK }.map { it.speaker }.all { it.startsWith("b") }).isTrue()
    }

    @Test fun `out-of-range sids are clamped to the model`() {
        val rv = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:bf_isabella"), TtsTier.PIPER, kokoro, piper, 1f, numSpeakers = 50)
        assertThat(rv.sid).isEqualTo(49)
    }
}

/** 1.4.0: the voice-chip bug report (Heart and Bella sounded the same) and the preview cache key. */
class VoiceDistinctnessTest {
    // Exactly what tools/make_tts_manifest.py writes for kokoro-int8-multi-lang-v1_0 (sherpa-onnx's id2speaker order).
    private val kokoroV1 = listOf("af_alloy", "af_aoede", "af_bella", "af_heart", "af_jessica", "af_kore", "af_nicole", "af_nova",
        "af_river", "af_sarah", "af_sky", "am_adam", "am_echo", "am_eric", "am_fenrir", "am_liam", "am_michael", "am_onyx", "am_puck",
        "am_santa", "bf_alice", "bf_emma", "bf_isabella", "bf_lily", "bm_daniel", "bm_fable", "bm_george", "bm_lewis")
        .withIndex().associate { it.value to it.index }
    // VCTK speakers from make_tts_manifest.py's VCTK_VOICE_MAP (sids as in the model card's speaker_id_map order).
    private val vctk = mapOf("af_heart" to 72, "af_bella" to 27, "af_nicole" to 39, "af_sarah" to 45, "am_michael" to 38, "am_adam" to 29,
        "bf_emma" to 90, "bf_isabella" to 107, "bm_george" to 60, "bm_lewis" to 76, "default" to 22).mapValues { PiperVoice(it.value) }

    @Test fun `Heart and Bella are speakers 3 and 2 of Kokoro v1_0, not the same`() {
        val heart = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_heart"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1f, 53)
        val bella = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_bella"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1f, 53)
        assertThat(heart.sid).isEqualTo(3)
        assertThat(bella.sid).isEqualTo(2)
        assertThat(heart.exact && bella.exact).isTrue()
    }

    @Test fun `no two chips share a speaker on the shipped models`() {
        assertThat(VoiceRouting.collisions(TtsTier.KOKORO, kokoroV1, emptyMap(), 53)).isEmpty()
        assertThat(VoiceRouting.collisions(TtsTier.PIPER, emptyMap(), vctk, 109)).isEmpty()
    }

    @Test fun `a model without the chip's speaker is reported as inexact instead of silently playing speaker 0`() {
        // kokoro-int8-en-v0_19 has no af_heart: Heart would play the default fallback.
        val v019 = listOf("af", "af_bella", "af_nicole", "af_sarah", "af_sky", "am_adam", "am_michael", "bf_emma", "bf_isabella",
            "bm_george", "bm_lewis").withIndex().associate { it.value to it.index }
        val heart = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_heart"), TtsTier.KOKORO, v019, emptyMap(), 1f, 11)
        assertThat(heart.exact).isFalse()
        assertThat(VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_bella"), TtsTier.KOKORO, v019, emptyMap(), 1f, 11).exact).isTrue()
        // An empty speaker map (a broken manifest) makes every chip inexact and they collide.
        assertThat(VoiceRouting.collisions(TtsTier.KOKORO, emptyMap(), emptyMap(), 53)).isNotEmpty()
    }

    @Test fun `the Piper chip on a Kokoro-only phone is inexact, not a second Heart`() {
        val rv = VoiceRouting.resolve(VoiceCatalog.byId("piper:default"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1f, 53)
        assertThat(rv.exact).isFalse()
    }

    @Test fun `cache keys differ by voice, speed and text and agree for the same line`() {
        val heart = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_heart"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1f, 53)
        val bella = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_bella"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1f, 53)
        val fast = VoiceRouting.resolve(VoiceCatalog.byId("kokoro:af_heart"), TtsTier.KOKORO, kokoroV1, emptyMap(), 1.05f, 53)
        val k = VoiceCacheKey.of("kokoro:af_heart", heart, "Hi. You've reached the AI assistant for Deepak.")
        assertThat(VoiceCacheKey.of("kokoro:af_heart", heart, " Hi. You've reached the AI assistant for Deepak. ")).isEqualTo(k)
        assertThat(VoiceCacheKey.of("kokoro:af_bella", bella, k.text)).isNotEqualTo(k)
        assertThat(VoiceCacheKey.of("kokoro:af_heart", fast, k.text)).isNotEqualTo(k)
        assertThat(VoiceCacheKey.of("kokoro:af_heart", heart, "Hi.")).isNotEqualTo(k)
        assertThat(k.speedPct).isEqualTo(100)
        assertThat(VoiceCacheKey.of("kokoro:af_heart", heart.copy(speed = 0.99999f), k.text)).isEqualTo(k)
    }
}
