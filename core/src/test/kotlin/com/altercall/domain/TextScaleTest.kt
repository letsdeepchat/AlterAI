package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextScaleTest {
    @Test fun `standard at the phone's default size is exactly 1`() =
        assertThat(TextScale.effective(1f, FontSizePreset.STANDARD, elder = false)).isEqualTo(1f)

    @Test fun `presets are ordered compact, standard, large`() {
        val s = FontSizePreset.entries.map { TextScale.effective(1f, it, false) }
        assertThat(s).isInStrictOrder()
    }

    @Test fun `elder mode multiplies and the result is capped at 2x`() {
        assertThat(TextScale.effective(1f, FontSizePreset.STANDARD, elder = true)).isWithin(1e-4f).of(1.2f)
        assertThat(TextScale.effective(1.8f, FontSizePreset.LARGE, elder = true)).isEqualTo(TextScale.MAX)
    }

    @Test fun `a phone already set beyond 2x keeps its own size, a tiny one is not shrunk further than it asked`() {
        assertThat(TextScale.effective(2.2f, FontSizePreset.LARGE, elder = true)).isEqualTo(2.2f)
        assertThat(TextScale.effective(0.85f, FontSizePreset.COMPACT, elder = false)).isAtLeast(0.78f)
    }

    @Test fun `unknown stored names fall back to standard`() {
        assertThat(FontSizePreset.fromName("HUGE")).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName(null)).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName("COMPACT")).isEqualTo(FontSizePreset.COMPACT)
    }
}
