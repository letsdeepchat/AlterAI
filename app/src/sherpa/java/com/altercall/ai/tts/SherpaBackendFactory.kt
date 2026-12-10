package com.altercall.ai.tts

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * The ONLY file that touches the sherpa-onnx Kotlin API (from the AAR in third_party/sherpa-onnx).
 * Compiled only when that AAR exists; see app/build.gradle.kts. Written against the 1.12.x API
 * (Tts.kt in sherpa-onnx/kotlin-api). If you bump sherpa-onnx and its config classes change,
 * this is the one place to adapt.
 */
object SherpaBackendFactory {
    const val AVAILABLE = true

    fun create(spec: ModelSpec): SherpaBackend {
        val modelConfig = when (spec.family) {
            TtsTier.KOKORO -> OfflineTtsModelConfig(
                kokoro = OfflineTtsKokoroModelConfig(
                    model = spec.model,
                    voices = spec.voices ?: error("Kokoro needs voices.bin"),
                    tokens = spec.tokens,
                    dataDir = spec.dataDir,
                    lexicon = spec.lexicon ?: "",
                    dictDir = spec.dictDir ?: "",
                ),
                numThreads = spec.numThreads,
                debug = false,
                provider = "cpu",
            )
            TtsTier.PIPER -> OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = spec.model,
                    tokens = spec.tokens,
                    dataDir = spec.dataDir,
                    noiseScale = spec.noiseScale ?: 0.667f,
                    noiseScaleW = spec.noiseScaleW ?: 0.8f,
                ),
                numThreads = spec.numThreads,
                debug = false,
                provider = "cpu",
            )
            TtsTier.SYSTEM -> error("system tier has no sherpa backend")
        }
        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = spec.ruleFsts ?: "",
            maxNumSentences = 1,   // callback fires per sentence → lowest latency
            silenceScale = 0.2f,
        )
        val tts = OfflineTts(assetManager = spec.assets, config = config)
        // Per-call accents only for Kokoro, and only for espeak voices this model's data really has.
        val langs = if (spec.family == TtsTier.KOKORO) supportedLangs(spec.dataDir) else emptySet()
        return object : SherpaBackend {
            override val sampleRate = tts.sampleRate()
            override val numSpeakers = tts.numSpeakers()
            override fun generate(text: String, sid: Int, speed: Float, lang: String?, onChunk: (FloatArray) -> Boolean): Int {
                // Never a lambda here: sherpa's JNI needs invoke([F)Ljava/lang/Integer; (see SherpaChunkCallback).
                val callback = SherpaChunkCallback(onChunk)
                val s = sid.coerceIn(0, (numSpeakers - 1).coerceAtLeast(0))
                if (lang != null && lang in langs) {
                    tts.generateWithConfigAndCallback(text, GenerationConfig(sid = s, speed = speed, extra = mapOf("lang" to lang)), callback)
                } else {
                    tts.generateWithCallback(text = text, sid = s, speed = speed, callback = callback)
                }
                return callback.totalSamples
            }
            override fun release() = tts.release()
        }
    }

    /**
     * espeak-ng voices this build passes per call, with the voice file that must exist in the
     * model's espeak-ng-data. espeak_SetVoiceByName failing throws inside sherpa and aborts the
     * process, so a voice is only offered when its file is on disk.
     */
    private val LANG_FILES = mapOf("en-us" to "lang/gmw/en-US", "en-gb-x-rp" to "lang/gmw/en-GB-x-rp")

    internal fun supportedLangs(dataDir: String): Set<String> =
        LANG_FILES.filterValues { File(dataDir, it).isFile }.keys
}
