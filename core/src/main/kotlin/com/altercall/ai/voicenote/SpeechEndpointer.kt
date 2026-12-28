package com.altercall.ai.voicenote

import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Decides when a caller's voice note is over, from the audio alone. Feed it 20 ms frames of 16-bit mono PCM; it keeps no
 * audio. A frame is speech when it is [marginDb] louder than the quietest moment of the last few seconds, for at least
 * [minSpeechFrames] frames in a row, so a steady hum or fan isn't taken for a voice.
 */
class SpeechEndpointer(
    private val sampleRate: Int,
    private val maxMs: Long,
    /** Nobody spoke at all for this long: give up. */
    private val deadAirMs: Long,
    /** They stopped for this long after speaking: the voice note is finished. Longer than a breath or a thought. */
    private val endSilenceMs: Long = 4_000,
    private val marginDb: Double = 10.0,
    private val minSpeechFrames: Int = 6,
) {
    enum class Stop { MAX_LENGTH, DEAD_AIR, FINISHED, BLOCKED }

    var elapsedMs = 0L; private set
    /** Total time spent speaking. */
    var speechMs = 0L; private set
    /** When the last speech ended, or null when nobody has spoken. */
    var lastSpeechAtMs: Long? = null; private set
    /** Louder than zero at least once. A real microphone always is; Android hands out exact zeros instead when it blocks one. */
    var anySignal = false; private set
    var stop: Stop? = null; private set
    /** 0..1 for a level meter. */
    var level = 0f; private set

    private var run = 0
    private val blockMinima = ArrayDeque<Double>()
    private var blockMin = Double.MAX_VALUE
    private var blockMs = 0L

    /** Returns false when recording should stop; [stop] says why. */
    fun accept(frame: ShortArray, n: Int): Boolean {
        if (stop != null || n <= 0) return stop == null
        val ms = n * 1000L / sampleRate
        elapsedMs += ms
        var sum = 0.0
        for (i in 0 until n) {
            if (frame[i].toInt() != 0) anySignal = true
            val x = frame[i] / 32768.0
            sum += x * x
        }
        val db = 20 * log10(sqrt(sum / n) + 1e-9)
        level = ((db + 60) / 60).toFloat().coerceIn(0f, 1f)

        blockMin = minOf(blockMin, db); blockMs += ms
        if (blockMs >= BLOCK_MS) {
            blockMinima.addLast(blockMin); if (blockMinima.size > BLOCKS) blockMinima.removeFirst()
            blockMin = Double.MAX_VALUE; blockMs = 0
        }
        val quietest = minOf(blockMin, blockMinima.minOrNull() ?: Double.MAX_VALUE).coerceAtLeast(FLOOR_DB)
        // Someone already talking when the beep ends leaves nothing quiet to compare with yet.
        val floor = if (elapsedMs < SETTLE_MS) minOf(quietest, START_FLOOR_DB) else quietest
        if (db > floor + marginDb) {
            run++
            if (run == minSpeechFrames) speechMs += ms * minSpeechFrames else if (run > minSpeechFrames) speechMs += ms
            if (run >= minSpeechFrames) lastSpeechAtMs = elapsedMs
        } else run = 0

        val last = lastSpeechAtMs
        stop = when {
            elapsedMs >= maxMs -> Stop.MAX_LENGTH
            !anySignal && elapsedMs >= BLOCKED_MS -> Stop.BLOCKED
            last == null && elapsedMs >= deadAirMs -> Stop.DEAD_AIR
            last != null && elapsedMs - last >= endSilenceMs -> Stop.FINISHED
            else -> null
        }
        return stop == null
    }

    /** Enough was said to be worth keeping; a click or a cough isn't. */
    val worthKeeping: Boolean get() = speechMs >= MIN_NOTE_MS
    /** Where to cut the silence at the end. */
    val keepMs: Long get() = minOf(elapsedMs, (lastSpeechAtMs ?: 0) + TAIL_MS)

    companion object {
        const val MIN_NOTE_MS = 400L
        const val TAIL_MS = 500L
        /** This much pure digital silence means Android is withholding the microphone. */
        const val BLOCKED_MS = 2_500L
        private const val BLOCK_MS = 500L
        private const val BLOCKS = 6
        private const val SETTLE_MS = 1_500L
        private const val START_FLOOR_DB = -38.0
        private const val FLOOR_DB = -65.0
    }
}
