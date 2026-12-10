package com.altercall.ai.tts

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig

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
        return object : SherpaBackend {
            override val sampleRate = tts.sampleRate()
            override val numSpeakers = tts.numSpeakers()
            override fun generate(text: String, sid: Int, speed: Float, onChunk: (FloatArray) -> Boolean): Int {
                // Never a lambda here: sherpa's JNI needs invoke([F)Ljava/lang/Integer; (see SherpaChunkCallback).
                val callback = SherpaChunkCallback(onChunk)
                tts.generateWithCallback(text = text, sid = sid.coerceIn(0, (numSpeakers - 1).coerceAtLeast(0)), speed = speed, callback = callback)
                return callback.totalSamples
            }
            override fun release() = tts.release()
        }
    }
}
