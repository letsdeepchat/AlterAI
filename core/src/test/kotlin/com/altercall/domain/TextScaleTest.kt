package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextScaleTest {
    @Test fun `a fresh install is standard, which draws the type scale as written`() {
        assertThat(FontSizePreset.DEFAULT).isEqualTo(FontSizePreset.STANDARD)
        assertThat(TextScale.effective(1f, FontSizePreset.DEFAULT, elder = false)).isEqualTo(1f)
    }

    @Test fun `compact is 0_88 to 0_90 of standard and large is 1_15 to 1_25`() {
        assertThat(FontSizePreset.COMPACT.scale).isAtLeast(0.88f)
        assertThat(FontSizePreset.COMPACT.scale).isAtMost(0.90f)
        assertThat(FontSizePreset.STANDARD.scale).isEqualTo(1.0f)
        assertThat(FontSizePreset.LARGE.scale).isAtLeast(1.15f)
        assertThat(FontSizePreset.LARGE.scale).isAtMost(1.25f)
    }

    @Test fun `standard body text is 15 sp, large is clearly larger, compact still readable`() {
        // bodyLarge / titleMedium are 15 sp in Theme.kt.
        assertThat(15f * TextScale.effective(1f, FontSizePreset.STANDARD, false)).isEqualTo(15f)
        assertThat(15f * TextScale.effective(1f, FontSizePreset.LARGE, false)).isAtLeast(17.5f)
        assertThat(15f * TextScale.effective(1f, FontSizePreset.COMPACT, false)).isAtLeast(13f)
    }

    @Test fun `presets are ordered compact, standard, large`() {
        val s = FontSizePreset.entries.map { TextScale.effective(1f, it, false) }
        assertThat(s).isInStrictOrder()
    }

    @Test fun `elder mode adds 20 percent from at least standard, capped at 2x`() {
        assertThat(TextScale.effective(1f, FontSizePreset.STANDARD, elder = true)).isWithin(1e-4f).of(1.2f)
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = true)).isWithin(1e-4f).of(1.2f)
        assertThat(TextScale.effective(1f, FontSizePreset.LARGE, elder = true)).isWithin(1e-4f).of(1.44f)
        assertThat(TextScale.effective(1.8f, FontSizePreset.LARGE, elder = true)).isEqualTo(TextScale.MAX)
    }

    @Test fun `a phone already set beyond 2x keeps its own size, a tiny one is not shrunk further than it asked`() {
        assertThat(TextScale.effective(2.2f, FontSizePreset.LARGE, elder = true)).isEqualTo(2.2f)
        assertThat(TextScale.effective(0.85f, FontSizePreset.COMPACT, elder = false)).isAtLeast(0.78f)
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = false)).isAtLeast(TextScale.MIN)
    }

    @Test fun `unknown or missing stored names fall back to standard`() {
        assertThat(FontSizePreset.fromName("HUGE")).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName("")).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName("compact")).isEqualTo(FontSizePreset.STANDARD) // names are exact
        assertThat(FontSizePreset.fromName(null)).isEqualTo(FontSizePreset.STANDARD)
        FontSizePreset.entries.forEach { assertThat(FontSizePreset.fromName(it.name)).isEqualTo(it) }
    }
}
