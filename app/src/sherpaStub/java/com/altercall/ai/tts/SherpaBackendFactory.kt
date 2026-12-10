package com.altercall.ai.tts

/**
 * Used when third_party/sherpa-onnx/sherpa-onnx.aar is absent (run tools/fetch_tts_models.sh).
 * The app then speaks with the Android system voice and the Shield card says so.
 */
object SherpaBackendFactory {
    const val AVAILABLE = false
    fun create(spec: ModelSpec): SherpaBackend = error("sherpa-onnx is not bundled in this build")
}
