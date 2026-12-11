package com.altercall.ai.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Streaming float-PCM sink for neural TTS output.
 *
 * Usage decides the route: USAGE_VOICE_COMMUNICATION during a live call (voice-call output; see
 * CallAudioRouter for why the caller hears it acoustically via speakerphone), USAGE_ASSISTANT for the
 * simulator and Rules preview (normal speaker/earpiece/headset routing).
 */
class PcmStreamPlayer(val sampleRate: Int, usage: Int) {

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        // ~250 ms device buffer: small enough for prompt barge-in stop, large enough to ride out GC pauses.
        .setBufferSizeInBytes(bufferBytes(sampleRate, AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    @Volatile private var written = 0L
    @Volatile private var stopped = false
    val wasStopped get() = stopped

    fun start() { track.play() }

    /** Blocking write; returns false once stopped or on a device error. Call from a background thread. */
    fun write(samples: FloatArray, count: Int = samples.size): Boolean {
        var off = 0
        while (off < count && !stopped) {
            val n = track.write(samples, off, count - off, AudioTrack.WRITE_BLOCKING)
            if (n < 0) return false
            off += n
        }
        written += off
        return !stopped
    }

    fun writeSilence(ms: Int) = write(FloatArray(sampleRate * ms / 1000))

    /** Suspends until everything written has actually been played out. */
    suspend fun drain(timeoutMs: Long = 30_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!stopped && System.currentTimeMillis() < deadline) {
            val played = track.playbackHeadPosition.toLong() and 0xffffffffL
            if (played >= written || track.playState != AudioTrack.PLAYSTATE_PLAYING) break
            delay(15)
        }
    }

    fun stop() {
        stopped = true
        runCatching { track.pause(); track.flush(); track.stop() }
    }

    fun release() { stop(); track.release() }

    companion object {
        /** Bytes per mono ENCODING_PCM_FLOAT frame. */
        const val FRAME_BYTES = 4

        /**
         * About 250 ms of mono float audio (sampleRate / 4 frames = sampleRate bytes), never below
         * the device minimum, rounded up to whole frames: AudioTrack refuses a buffer that isn't a
         * multiple of the frame size ("Invalid audio buffer size"). 1.0.4 passed sampleRate bytes
         * as-is, and 22,050 (Piper VCTK) isn't a multiple of 4, so Preview crashed.
         */
        fun bufferBytes(sampleRate: Int, deviceMinBytes: Int): Int {
            val want = max(deviceMinBytes, sampleRate).coerceAtLeast(FRAME_BYTES)
            return (want + FRAME_BYTES - 1) / FRAME_BYTES * FRAME_BYTES
        }
    }
}
