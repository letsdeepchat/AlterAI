package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextScaleTest {

    @Test fun `standard is the default and draws text exactly at the phone's own size`() {
        assertThat(FontSizePreset.DEFAULT).isEqualTo(FontSizePreset.STANDARD)
        for (system in listOf(0.85f, 1f, 1.15f, 1.3f, 2f)) {
            assertThat(TextScale.effective(system, FontSizePreset.STANDARD)).isEqualTo(system)
            assertThat(TextScale.factor(system, FontSizePreset.STANDARD)).isEqualTo(1f)
        }
    }

    @Test fun `compact and large stay inside their ranges`() {
        assertThat(FontSizePreset.COMPACT.scale).isAtLeast(0.88f)
        assertThat(FontSizePreset.COMPACT.scale).isAtMost(0.90f)
        assertThat(FontSizePreset.LARGE.scale).isAtLeast(1.15f)
        assertThat(FontSizePreset.LARGE.scale).isAtMost(1.25f)
    }

    @Test fun `the preset is applied once, whatever the phone's own size`() {
        for (system in listOf(1f, 1.15f, 1.3f)) for (p in FontSizePreset.entries) {
            assertThat(TextScale.effective(system, p)).isWithin(1e-4f).of(system * p.scale)
            assertThat(TextScale.factor(system, p)).isWithin(1e-4f).of(p.scale)
        }
    }

    @Test fun `text stops growing at 2x, and a phone already beyond that keeps its own size`() {
        assertThat(TextScale.effective(1.8f, FontSizePreset.LARGE)).isEqualTo(TextScale.MAX)
        assertThat(TextScale.effective(2.2f, FontSizePreset.LARGE)).isEqualTo(2.2f)
        assertThat(TextScale.factor(2.2f, FontSizePreset.LARGE)).isEqualTo(1f)
    }

    @Test fun `compact never shrinks below the floor`() {
        assertThat(TextScale.effective(0.85f, FontSizePreset.COMPACT)).isEqualTo(TextScale.MIN)
        assertThat(TextScale.effective(0.7f, FontSizePreset.COMPACT)).isEqualTo(0.7f)
    }

    @Test fun `unknown or missing stored names fall back to standard`() {
        for (bad in listOf("HUGE", "", "compact", null)) assertThat(FontSizePreset.fromName(bad)).isEqualTo(FontSizePreset.STANDARD)
        FontSizePreset.entries.forEach { assertThat(FontSizePreset.fromName(it.name)).isEqualTo(it) }
    }
}
