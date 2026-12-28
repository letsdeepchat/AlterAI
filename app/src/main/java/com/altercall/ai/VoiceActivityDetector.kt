package com.altercall.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Energy-based VAD fallback used when no offline speech recogniser is available.
 *
 * 16 kHz mono PCM, 20 ms frames, adaptive noise floor (slow EMA on non-speech frames),
 * speech = frame dB > floor + [marginDb] for ≥ [minSpeechFrames] consecutive frames
 * (hangover avoids chopping on plosives). This audio is never stored or written anywhere (a voice note has its own recorder) —
 * frames are inspected in a reused buffer and discarded.
 */
class VoiceActivityDetector(
    private val marginDb: Double = 9.0,
    private val minSpeechFrames: Int = 6,      // 120 ms
) {
    data class Result(val speechDetected: Boolean, val speechMs: Long, val firstSpeechAtMs: Long?)

    @SuppressLint("MissingPermission") // RECORD_AUDIO is checked by the caller before screening starts
    suspend fun listen(maxMs: Long, deadAirMs: Long, onLevel: (Float) -> Unit = {}): Result = withContext(Dispatchers.IO) {
        val rate = 16_000
        val frame = rate / 50
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, max(minBuf, frame * 4))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return@withContext Result(false, 0, null) }
        val buf = ShortArray(frame)
        var floor = -50.0
        var run = 0
        var speechFrames = 0
        var first: Long? = null
        var elapsed = 0L
        try {
            rec.startRecording()
            while (isActive && elapsed < maxMs) {
                val n = rec.read(buf, 0, frame)
                if (n <= 0) break
                elapsed += n * 1000L / rate
                var sum = 0.0
                for (i in 0 until n) { val s = buf[i] / 32768.0; sum += s * s }
                val db = 20 * log10(sqrt(sum / n) + 1e-9)
                onLevel(((db + 60) / 60).toFloat().coerceIn(0f, 1f))
                if (db > floor + marginDb) {
                    run++
                    if (run >= minSpeechFrames) { speechFrames++; if (first == null) first = elapsed - run * 20L }
                } else {
                    run = 0
                    floor = 0.95 * floor + 0.05 * db
                }
                if (first == null && elapsed >= deadAirMs) break                 // dead air
                if (first != null && run == 0 && elapsed - (first!! + speechFrames * 20L) > 1_500) break // end of utterance
            }
        } finally {
            buf.fill(0)
            runCatching { rec.stop() }
            rec.release()
        }
        Result(first != null, speechFrames * 20L, first)
    }
}
