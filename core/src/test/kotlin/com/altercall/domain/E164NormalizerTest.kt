package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class E164NormalizerTest {
    @Test fun formats() {
        assertThat(E164Normalizer.normalize("+91 98765-43210", "91")).isEqualTo("+919876543210")
        assertThat(E164Normalizer.normalize("098765 43210", "91")).isEqualTo("+919876543210")
        assertThat(E164Normalizer.normalize("9876543210", "91")).isEqualTo("+919876543210")
        assertThat(E164Normalizer.normalize("00919876543210", "1")).isEqualTo("+919876543210")
        assertThat(E164Normalizer.normalize("(415) 555-0132", "1")).isEqualTo("+14155550132")
        assertThat(E164Normalizer.normalize("1 415 555 0132", "1")).isEqualTo("+14155550132")
        assertThat(E164Normalizer.normalize("919876543210", "91")).isEqualTo("+919876543210")
    }

    @Test fun rejects() {
        assertThat(E164Normalizer.normalize(null, "91")).isNull()
        assertThat(E164Normalizer.normalize("*121#", "91")).isNull()
        assertThat(E164Normalizer.normalize("private", "91")).isNull()
    }
}
