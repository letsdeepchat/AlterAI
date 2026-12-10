package com.altercall.ai.tts

import com.altercall.ai.ScreeningStateMachine
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TtsCoreTest {

    @Test fun `greeting first chunk is the short opening sentence`() {
        val g = ScreeningStateMachine.Script("Deep").renderedGreeting()
        val chunks = SentenceChunker.chunk(g)
        assertThat(chunks.first()).isEqualTo("Hi, you've reached the AI call assistant for Deep.")
        assertThat(chunks.joinToString(" ")).isEqualTo(g)
        assertThat(chunks.first().length).isAtMost(60)
    }

    @Test fun `long first sentence is split at its first clause`() {
        val c = SentenceChunker.chunk("Thank you for calling, the person you are trying to reach is screening calls right now. Please hold.")
        assertThat(c.first()).isEqualTo("Thank you for calling,")
    }

    @Test fun `sentences are split and rejoin losslessly`() {
        val t = "This number does not accept unsolicited calls. Goodbye."
        val c = SentenceChunker.chunk(t)
        assertThat(c).containsExactly("This number does not accept unsolicited calls.", "Goodbye.").inOrder()
    }

    @Test fun `abbreviations do not split sentences`() {
        val c = SentenceChunker.chunk("Please hold for Dr. Rao. Thanks.")
        assertThat(c.first()).isEqualTo("Please hold for Dr. Rao.")
    }

    @Test fun `run-on text is hard wrapped under max`() {
        val t = (1..80).joinToString(" ") { "word" }
        assertThat(SentenceChunker.chunk(t, maxChars = 100).all { it.length <= 100 }).isTrue()
    }

    @Test fun `empty text yields no chunks`() = assertThat(SentenceChunker.chunk("   ")).isEmpty()

    private val ok = TtsTierPolicy.ModelState(installed = true, intact = true, rtf = 0.4)

    @Test fun `kokoro preferred when fast enough`() =
        assertThat(TtsTierPolicy().choose(ok, ok)).isEqualTo(TtsTier.KOKORO)

    @Test fun `slow kokoro falls back to piper above 0_8 RTF`() =
        assertThat(TtsTierPolicy().choose(ok.copy(rtf = 0.95), ok)).isEqualTo(TtsTier.PIPER)

    @Test fun `corrupted kokoro falls back to piper`() =
        assertThat(TtsTierPolicy().choose(ok.copy(intact = false), ok)).isEqualTo(TtsTier.PIPER)

    @Test fun `nothing installed falls back to system`() {
        val none = TtsTierPolicy.ModelState(false, false, null)
        assertThat(TtsTierPolicy().choose(none, none)).isEqualTo(TtsTier.SYSTEM)
    }

    @Test fun `unmeasured kokoro is used optimistically`() =
        assertThat(TtsTierPolicy().choose(ok.copy(rtf = null), ok)).isEqualTo(TtsTier.KOKORO)

    @Test fun `user preference for piper is honoured`() =
        assertThat(TtsTierPolicy().choose(ok, ok, TtsTier.PIPER)).isEqualTo(TtsTier.PIPER)

    @Test fun `rtf math`() {
        assertThat(TtsTierPolicy.rtf(500, 24_000, 24_000)).isWithin(1e-9).of(0.5)
        assertThat(TtsTierPolicy.rtf(10, 0, 24_000)).isPositiveInfinity()
    }

    @Test fun `catalog default and lookup`() {
        assertThat(VoiceCatalog.byId(null).id).isEqualTo("kokoro:af_heart")
        assertThat(VoiceCatalog.byId("kokoro:bf_emma").speaker).isEqualTo("bf_emma")
        assertThat(VoiceCatalog.clampSpeed(3f)).isEqualTo(1.35f)
    }

    @Test fun `low memory prefers piper when usable`() {
        assertThat(TtsTierPolicy().choose(ok, ok, lowMemory = true)).isEqualTo(TtsTier.PIPER)
        val none = TtsTierPolicy.ModelState(false, false, null)
        assertThat(TtsTierPolicy().choose(ok, none, lowMemory = true)).isEqualTo(TtsTier.KOKORO)
    }

    @Test fun `system voice is not selectable and legacy id maps to default`() {
        assertThat(VoiceCatalog.SELECTABLE.none { it.family == TtsTier.SYSTEM }).isTrue()
        assertThat(VoiceCatalog.byId("system:default").id).isEqualTo(VoiceCatalog.DEFAULT_ID)
    }
}
