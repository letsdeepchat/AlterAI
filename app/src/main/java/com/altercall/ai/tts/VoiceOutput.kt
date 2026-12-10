package com.altercall.ai.tts

/**
 * Anything that can speak a screening line. Implementations: [HybridVoiceOutput] (neural with
 * silent system fallback) and the plain Android [com.altercall.ai.OfflineTts].
 */
interface VoiceOutput {
    /** Prepare for playback with the given AudioAttributes usage. False = no voice at all (fail open). */
    suspend fun prepare(usage: Int): Boolean
    /** Suspends until the line has finished PLAYING (not just synthesising). False on failure. */
    suspend fun speak(text: String): Boolean
    fun stop()
    fun release()
    /** Human-readable engine label for the UI, e.g. "Kokoro · Heart". */
    fun label(): String
}
