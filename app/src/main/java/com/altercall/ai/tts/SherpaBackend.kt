package com.altercall.ai.tts

import android.content.res.AssetManager

/**
 * Narrow seam over sherpa-onnx's OfflineTts so that:
 *  - every sherpa-specific call lives in ONE file (src/sherpa/java/.../SherpaBackendFactory.kt)
 *    that is only compiled when third_party/sherpa-onnx/sherpa-onnx.aar is present;
 *  - without the AAR, src/sherpaStub/java provides a factory that reports "unavailable"
 *    and the app silently uses the Android system voice.
 * Implementations are NOT thread-safe; NeuralTtsEngine confines them to one thread.
 */
interface SherpaBackend {
    val sampleRate: Int
    val numSpeakers: Int
    /**
     * Synthesises [text], delivering PCM float chunks as they are produced.
     * [onChunk] returns false to abort generation early (barge-in / stop).
     * @return total samples generated
     */
    fun generate(text: String, sid: Int, speed: Float, onChunk: (FloatArray) -> Boolean): Int
    fun release()
}

/** Fully resolved model paths. Paths are asset-relative when [assets] is non-null, else absolute. */
data class ModelSpec(
    val family: TtsTier,
    val name: String,
    val assets: AssetManager?,
    val model: String,
    val tokens: String,
    val voices: String?,       // Kokoro only
    val dataDir: String,       // ALWAYS an absolute filesystem path (espeak-ng needs real files)
    val dictDir: String?,      // absolute; Kokoro multi-lang only
    val lexicon: String?,      // comma-separated
    val ruleFsts: String?,     // comma-separated
    val numThreads: Int,
)
