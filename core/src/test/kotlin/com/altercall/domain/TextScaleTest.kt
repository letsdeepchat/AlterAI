package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextScaleTest {
    @Test fun `a fresh install starts at compact, 0_85x`() {
        assertThat(FontSizePreset.DEFAULT).isEqualTo(FontSizePreset.COMPACT)
        assertThat(TextScale.effective(1f, FontSizePreset.DEFAULT, elder = false)).isWithin(1e-4f).of(0.85f)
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
        assertThat(TextScale.effective(1f, FontSizePreset.LARGE, elder = true)).isGreaterThan(TextScale.effective(1f, FontSizePreset.STANDARD, elder = true))
    }

    @Test fun `elder mode never starts below standard, so the compact default doesn't shrink a parent's phone`() {
        assertThat(TextScale.effective(1f, FontSizePreset.DEFAULT, elder = true))
            .isEqualTo(TextScale.effective(1f, FontSizePreset.STANDARD, elder = true))
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = true)).isWithin(0.01f).of(1.2f)
        // Without elder mode, Compact is still smaller than Standard.
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = false))
            .isLessThan(TextScale.effective(1f, FontSizePreset.STANDARD, elder = false))
    }

    @Test fun `a phone already set beyond 2x keeps its own size, a tiny one is not shrunk further than it asked`() {
        assertThat(TextScale.effective(2.2f, FontSizePreset.LARGE, elder = true)).isEqualTo(2.2f)
        assertThat(TextScale.effective(0.85f, FontSizePreset.COMPACT, elder = false)).isAtLeast(0.78f)
        assertThat(TextScale.effective(1f, FontSizePreset.COMPACT, elder = false)).isAtLeast(TextScale.MIN)
    }

    @Test fun `unknown or missing stored names fall back to compact`() {
        assertThat(FontSizePreset.fromName("HUGE")).isEqualTo(FontSizePreset.COMPACT)
        assertThat(FontSizePreset.fromName("")).isEqualTo(FontSizePreset.COMPACT)
        assertThat(FontSizePreset.fromName("standard")).isEqualTo(FontSizePreset.COMPACT) // names are exact
        assertThat(FontSizePreset.fromName(null)).isEqualTo(FontSizePreset.COMPACT)
        FontSizePreset.entries.forEach { assertThat(FontSizePreset.fromName(it.name)).isEqualTo(it) }
    }

    @Test fun `a 1_4_0 choice maps to the closest size that still exists`() {
        // Old Compact (0.92) is exactly today's Standard.
        assertThat(FontSizePreset.fromStored(null, "COMPACT")).isEqualTo(FontSizePreset.STANDARD)
        // Someone who picked Standard in 1.4.0 keeps Standard.
        assertThat(FontSizePreset.fromStored(null, "STANDARD")).isEqualTo(FontSizePreset.STANDARD)
        // Old Large (1.14) is gone: the largest size left.
        assertThat(FontSizePreset.fromStored(null, "LARGE")).isEqualTo(FontSizePreset.LARGE)
        // Nothing saved (fresh install), or garbage: the default, Compact, never a crash.
        assertThat(FontSizePreset.fromStored(null, null)).isEqualTo(FontSizePreset.COMPACT)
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
