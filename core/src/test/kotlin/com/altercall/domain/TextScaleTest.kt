package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextScaleTest {
    @Test fun `the default is standard and draws the type scale at 0_92x, 1_4_0's compact size`() {
        assertThat(FontSizePreset.DEFAULT).isEqualTo(FontSizePreset.STANDARD)
        assertThat(TextScale.effective(1f, FontSizePreset.DEFAULT, elder = false)).isWithin(1e-4f).of(0.92f)
    }

    @Test fun `every tier moved down one step from 1_4_0`() {
        // 1.4.0 was Compact 0.92, Standard 1.0, Large 1.14.
        assertThat(FontSizePreset.COMPACT.scale).isLessThan(0.92f)
        assertThat(FontSizePreset.COMPACT.scale).isAtLeast(0.85f)
        assertThat(FontSizePreset.STANDARD.scale).isEqualTo(0.92f)
        assertThat(FontSizePreset.LARGE.scale).isEqualTo(1.0f)
    }

    @Test fun `presets are ordered compact, standard, large`() {
        val s = FontSizePreset.entries.map { TextScale.effective(1f, it, false) }
        assertThat(s).isInStrictOrder()
    }

    @Test fun `elder mode multiplies and the result is capped at 2x`() {
        // Standard + elder stays about where 1.4.0 had it (1.0 × 1.2), so elder mode text didn't shrink.
        assertThat(TextScale.effective(1f, FontSizePreset.STANDARD, elder = true)).isWithin(0.01f).of(1.2f)
        assertThat(TextScale.effective(1.8f, FontSizePreset.LARGE, elder = true)).isEqualTo(TextScale.MAX)
    }

    @Test fun `a phone already set beyond 2x keeps its own size, a tiny one is not shrunk further than it asked`() {
        assertThat(TextScale.effective(2.2f, FontSizePreset.LARGE, elder = true)).isEqualTo(2.2f)
        assertThat(TextScale.effective(0.85f, FontSizePreset.COMPACT, elder = false)).isAtLeast(0.78f)
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = false)).isAtLeast(TextScale.MIN)
    }

    @Test fun `unknown stored names fall back to standard`() {
        assertThat(FontSizePreset.fromName("HUGE")).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName(null)).isEqualTo(FontSizePreset.STANDARD)
        assertThat(FontSizePreset.fromName("COMPACT")).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun `a 1_4_0 choice maps to the closest size that still exists`() {
        // Old Compact (0.92) is exactly today's Standard.
        assertThat(FontSizePreset.fromStored(null, "COMPACT")).isEqualTo(FontSizePreset.STANDARD)
        // Old Standard was the old default: it becomes the new default.
        assertThat(FontSizePreset.fromStored(null, "STANDARD")).isEqualTo(FontSizePreset.STANDARD)
        // Old Large (1.14) is gone: the largest size left.
        assertThat(FontSizePreset.fromStored(null, "LARGE")).isEqualTo(FontSizePreset.LARGE)
        // Nothing saved, or garbage: the default, never a crash.
        assertThat(FontSizePreset.fromStored(null, null)).isEqualTo(FontSizePreset.DEFAULT)
        assertThat(FontSizePreset.fromStored(null, "HUGE")).isEqualTo(FontSizePreset.DEFAULT)
        assertThat(FontSizePreset.fromStored(null, "")).isEqualTo(FontSizePreset.DEFAULT)
    }

    @Test fun `a choice saved on today's tiers wins over any 1_4_0 one`() {
        FontSizePreset.entries.forEach { p ->
            assertThat(FontSizePreset.fromStored(p.name, "LARGE")).isEqualTo(p)
            assertThat(FontSizePreset.fromStored(p.name, null)).isEqualTo(p)
        }
        assertThat(FontSizePreset.fromStored("HUGE", "LARGE")).isEqualTo(FontSizePreset.DEFAULT)
    }
}
