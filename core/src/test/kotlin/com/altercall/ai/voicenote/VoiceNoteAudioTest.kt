package com.altercall.ai.voicenote

import com.altercall.ai.voicenote.SpeechEndpointer.Stop
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class VoiceNoteAudioTest {
    private val rate = 16_000
    private val random = Random(7)

    /** Speech-like: a buzzing tone in syllables of 180 ms with 60 ms dips, over room noise. */
    private fun voice(ms: Int, amp: Double = 0.2) = ShortArray(rate * ms / 1000) { i ->
        val t = i / rate.toDouble()
        val on = (t * 1000).toInt() % 240 < 180
        val v = if (on) amp * (0.6 * sin(2 * PI * 180 * t) + 0.4 * sin(2 * PI * 720 * t)) else 0.0
        ((v + noise(0.002)) * 32767).toInt().toShort()
    }
    private fun noise(amp: Double) = (random.nextDouble() * 2 - 1) * amp
    private fun room(ms: Int, amp: Double = 0.002) = ShortArray(rate * ms / 1000) { (noise(amp) * 32767).toInt().toShort() }

    private fun run(vararg parts: ShortArray, maxMs: Long = 60_000): SpeechEndpointer {
        val e = SpeechEndpointer(rate, maxMs, deadAirMs = 6_000)
        val all = parts.flatMap { it.asList() }.toShortArray()
        val frame = ShortArray(320)
        var at = 0
        while (at + 320 <= all.size) { all.copyInto(frame, 0, at, at + 320); at += 320; if (!e.accept(frame, 320)) break }
        return e
    }

    @Test fun `mu-law keeps speech recognisable in half the space`() {
        val pcm = voice(2_000)
        val back = MuLaw.decode(MuLaw.encode(pcm))
        assertThat(MuLaw.encode(pcm)).hasLength(pcm.size)
        var signal = 0.0; var error = 0.0
        pcm.indices.forEach { signal += pcm[it] * pcm[it].toDouble(); error += (pcm[it] - back[it]).let { d -> d * d.toDouble() } }
        assertThat(10 * kotlin.math.log10(signal / error)).isGreaterThan(30.0) // dB; a clean phone line is about 35
        for (s in listOf(0, 1, -1, 1000, -1000, 32767, -32768)) {
            val d = MuLaw.decode(MuLaw.encode(s.toShort())).toInt()
            assertWithMessage("$s became $d").that(abs(d - s)).isAtMost(maxOf(8, abs(s) / 25))
        }
    }

    @Test fun `a voice note ends four seconds after the caller stops talking`() {
        val e = run(room(800), voice(5_000), room(9_000))
        assertThat(e.stop).isEqualTo(Stop.FINISHED)
        assertThat(e.elapsedMs).isIn(9_600L..10_000L)
        assertThat(e.worthKeeping).isTrue()
        assertThat(e.keepMs).isIn(6_000L..6_500L) // the long silence at the end is cut
    }

    @Test fun `pauses to think don't end it`() {
        val e = run(voice(2_000), room(3_000), voice(2_000), room(3_000), voice(2_000), room(6_000))
        assertThat(e.stop).isEqualTo(Stop.FINISHED)
        assertThat(e.keepMs).isAtLeast(12_000L)
    }

    @Test fun `someone who is already talking at the beep is heard`() {
        assertThat(run(voice(3_000), room(5_000)).speechMs).isAtLeast(1_500L)
    }

    @Test fun `nobody speaking is dead air, in a quiet room and in a noisy one`() {
        for (amp in listOf(0.0005, 0.004, 0.03)) {
            val e = run(room(8_000, amp))
            assertWithMessage("noise $amp").that(e.stop).isEqualTo(Stop.DEAD_AIR)
            assertThat(e.worthKeeping).isFalse()
        }
    }

    @Test fun `a click is not a voice note`() {
        assertThat(run(room(1_000), voice(100), room(7_000)).worthKeeping).isFalse()
    }

    @Test fun `exact zeros mean Android is withholding the microphone`() {
        val e = run(ShortArray(rate * 5))
        assertThat(e.stop).isEqualTo(Stop.BLOCKED)
        assertThat(e.elapsedMs).isEqualTo(SpeechEndpointer.BLOCKED_MS)
    }

    @Test fun `it never runs past the longest note`() {
        val e = run(voice(12_000), maxMs = 10_000)
        assertThat(e.stop).isEqualTo(Stop.MAX_LENGTH)
        assertThat(e.elapsedMs).isEqualTo(10_000L)
    }

    // ── level ──

    private fun ShortArray.peak() = maxOf { abs(it.toInt()) }

    @Test fun `a faint recording is made louder, and nothing is ever made quieter`() {
        val faint = voice(2_000, amp = 0.03)
        val out = faint.levelled()
        assertThat(out.peak()).isGreaterThan(faint.peak() * 4)
        assertThat(out.peak()).isAtMost(32_767)
        assertThat(out).hasLength(faint.size)
        val loud = voice(2_000, amp = 0.9)
        assertThat(loud.levelled()).isEqualTo(loud)
    }

    @Test fun `one click doesn't keep the voice faint, and near-silence isn't blown up without limit`() {
        val faint = voice(2_000, amp = 0.03)
        val clicked = faint.copyOf().also { it[5_000] = 32_000; it[5_001] = -32_000 }
        assertThat(clicked.levelled()[20_000].toInt()).isEqualTo(faint.levelled()[20_000].toInt())
        val hiss = room(1_000, amp = 0.0005)
        assertThat(hiss.levelled().peak()).isAtMost(hiss.peak() * 12)
        assertThat(ShortArray(0).levelled()).isEmpty()
        assertThat(ShortArray(100).levelled().peak()).isEqualTo(0)
    }
}
