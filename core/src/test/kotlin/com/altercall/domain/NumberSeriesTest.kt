package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NumberSeriesTest {
    @Test fun `1600 numbers in every format the network sends`() {
        for (raw in listOf("1600123456", "+911600123456", "01600123456", "911600123456", "+91 1600 123 456")) {
            assertThat(NumberSeries.classify(raw)).isEqualTo(NumberSeries.SERVICE_1600)
        }
    }

    @Test fun `1601 and 140 series`() {
        assertThat(NumberSeries.classify("+911601987654")).isEqualTo(NumberSeries.SERVICE_1601)
        assertThat(NumberSeries.classify("1401234567")).isEqualTo(NumberSeries.PROMOTIONAL_140)
        assertThat(NumberSeries.classify("+911401234567")).isEqualTo(NumberSeries.PROMOTIONAL_140)
    }

    @Test fun `ordinary mobiles, short codes and other countries are not a series`() {
        for (raw in listOf("+919876543210", "9876543210", "1600", "16001234567", "+11600123456", "+441401234567", null, "")) {
            assertThat(NumberSeries.classify(raw)).isNull()
        }
    }

    @Test fun `only 1600 and 1601 are protected service lines`() {
        assertThat(NumberSeries.SERVICE_1600.protectedService).isTrue()
        assertThat(NumberSeries.SERVICE_1601.protectedService).isTrue()
        assertThat(NumberSeries.PROMOTIONAL_140.protectedService).isFalse()
    }
}
