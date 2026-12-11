package com.altercall.ai.tts

import android.app.Application
import android.media.AudioAttributes
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 1.0.4 crashed on Preview (and would have on a screened call) with
 * "UnsupportedOperationException: Invalid audio buffer size" once Piper became the VCTK model:
 * the device buffer was `sampleRate` bytes, and 22,050 isn't a whole number of 4-byte float frames.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PcmStreamPlayerTest {

    // Kokoro 24 kHz, Piper VCTK / most imported Piper voices 22.05 kHz, amy-low 16 kHz, odd imports.
    private val rates = listOf(8_000, 11_025, 16_000, 22_050, 24_000, 44_100, 48_000)

    @Test fun `a player opens at every sample rate a voice model can have`() {
        for (rate in rates) {
            val p = PcmStreamPlayer(rate, AudioAttributes.USAGE_ASSISTANT)
            p.release()
        }
    }

    @Test fun `the device buffer is whole float frames, about a quarter second, and never below the device minimum`() {
        for (rate in rates) for (min in listOf(-2, -1, 0, 3_528, 7_057, 100_000)) {
            val bytes = PcmStreamPlayer.bufferBytes(rate, min)
            val what = "rate=$rate min=$min → $bytes"
            assertWithMessage(what).that(bytes % PcmStreamPlayer.FRAME_BYTES).isEqualTo(0)
            assertWithMessage(what).that(bytes).isAtLeast(maxOf(min, rate)) // ≥ 250 ms of mono float
            assertWithMessage(what).that(bytes).isLessThan(maxOf(min, rate) + PcmStreamPlayer.FRAME_BYTES)
        }
    }
}
