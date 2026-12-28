package com.altercall.ai.voicenote

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.max

/** What a caller said after the beep: 16-bit mono PCM with the trailing silence cut. Only ever held in memory. */
class RecordedNote(val pcm: ShortArray, val sampleRate: Int) {
    val durationMs: Long get() = pcm.size * 1000L / sampleRate
}

/** Where the caller's voice comes from, so the call flow can be tested without a microphone. */
interface VoiceNoteSource {
    /**
     * Beeps, then records until the caller stops talking or [maxMs] has passed. [onNote] gets the recording exactly once
     * if anything worth keeping was said, also when this coroutine is cancelled: most people just hang up when they are
     * done, and that must not lose their message. It may be called on any thread.
     * Returns why it ended; [SpeechEndpointer.Stop.BLOCKED] when Android gave no audio at all.
     */
    suspend fun record(maxMs: Long, deadAirMs: Long, onLevel: (Float) -> Unit, onNote: (RecordedNote) -> Unit): SpeechEndpointer.Stop
}

/**
 * Records a caller's voice note through the phone's microphone.
 *
 * PLATFORM LIMIT: Android gives a third-party phone app no access to the call's own audio. The caller is on the
 * loudspeaker (see CallAudioRouter) and the microphone hears them, the same path the AI listens through. Many phones
 * hand ordinary apps silence from the microphone during a mobile call; that is reported as BLOCKED, never as a caller
 * who said nothing.
 */
class VoiceNoteRecorder : VoiceNoteSource {

    @SuppressLint("MissingPermission") // RECORD_AUDIO is checked before the AI answers
    override suspend fun record(maxMs: Long, deadAirMs: Long, onLevel: (Float) -> Unit, onNote: (RecordedNote) -> Unit): SpeechEndpointer.Stop {
        beep()
        return withContext(Dispatchers.IO) {
            val frame = RATE / 50 // 20 ms
            val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, frame * 8))
            }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); return@withContext SpeechEndpointer.Stop.BLOCKED }
            val ends = SpeechEndpointer(RATE, maxMs, deadAirMs)
            val buf = ShortArray(frame)
            var pcm = ShortArray(RATE * 10)
            var size = 0
            try {
                rec.startRecording()
                while (isActive) {
                    val n = rec.read(buf, 0, frame)
                    if (n <= 0) { Log.w(TAG, "microphone read failed: $n"); break }
                    if (size + n > pcm.size) pcm = pcm.copyOf(pcm.size * 2)
                    buf.copyInto(pcm, size, 0, n); size += n
                    val more = ends.accept(buf, n)
                    onLevel(ends.level)
                    if (!more) break
                }
                // Android can also silence a microphone after it opened; it then says so here.
                val silenced = !ends.worthKeeping && runCatching { rec.activeRecordingConfiguration?.isClientSilenced }.getOrNull() == true
                if (silenced) SpeechEndpointer.Stop.BLOCKED else ends.stop ?: if (ends.anySignal) SpeechEndpointer.Stop.DEAD_AIR else SpeechEndpointer.Stop.BLOCKED
            } finally {
                runCatching { rec.stop() }
                rec.release()
                if (ends.worthKeeping) onNote(RecordedNote(pcm.copyOf(minOf(size, (ends.keepMs * RATE / 1000).toInt())), RATE))
                pcm.fill(0); buf.fill(0)
            }
        }
    }

    /** On the call's own output, so the loudspeaker plays it and the caller hears it like the AI's voice. */
    private suspend fun beep() {
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 90) }.getOrNull() ?: return
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, BEEP_MS)
            delay(BEEP_MS + 80L)
        } finally {
            tone.release()
        }
    }

    private companion object {
        const val TAG = "VoiceNoteRecorder"
        const val RATE = 16_000
        const val BEEP_MS = 250
    }
}
