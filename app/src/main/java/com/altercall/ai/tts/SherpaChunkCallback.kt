package com.altercall.ai.tts

/**
 * The per-chunk callback handed to sherpa-onnx's OfflineTts.generateWithCallback.
 *
 * Why this is a named class and not a lambda: sherpa-onnx's JNI (jni/offline-tts.cc, CallCallback)
 * looks the callback up with exactly
 *
 *     GetMethodID(GetObjectClass(callback), "invoke", "([F)Ljava/lang/Integer;")
 *
 * Kotlin 2 compiles lambdas with invokedynamic, and D8/R8 turn those into synthetic classes whose
 * only method is the erased `invoke(Object): Object` (R8 even merges several lambdas into one class).
 * The lookup then fails and leaves a NoSuchMethodError pending; sherpa ignores it and later calls
 * FindClass, which ART treats as fatal ("No pending exception expected"): SIGABRT, process gone.
 * That is the 1.0.1 startup crash: the first synthesis (the voice benchmark) ran a few seconds after
 * launch, from Application.onCreate.
 *
 * A class that overrides `invoke(FloatArray): Int` of `Function1<FloatArray, Int>` gets the boxed
 * JVM method `invoke([F)Ljava/lang/Integer;`. proguard-rules.pro keeps that member so R8 cannot
 * inline, rename or unbox it, and [SherpaChunkCallbackTest] pins the JVM signature.
 */
class SherpaChunkCallback(private val onChunk: (FloatArray) -> Boolean) : (FloatArray) -> Int {

    /** Samples delivered so far. Written on the sherpa thread only. */
    var totalSamples: Int = 0
        private set

    /** Returns 1 to continue generating, 0 to stop (sherpa's contract). Never throws into native code. */
    override fun invoke(samples: FloatArray): Int {
        totalSamples += samples.size
        return try {
            if (onChunk(samples)) CONTINUE else STOP
        } catch (t: Throwable) {
            // An exception escaping into JNI would be left pending, which is the same fatal pattern.
            STOP
        }
    }

    companion object {
        const val CONTINUE = 1
        const val STOP = 0
    }
}
