package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PhoneKeyTest {
    @Test fun `one Indian mobile written four ways is one key`() {
        val keys = listOf("+91 98765 43210", "098765-43210", "9876543210", "0091 9876543210").map { PhoneKey.of(it, "91") }
        assertThat(keys.toSet()).containsExactly("+919876543210")
    }

    @Test fun `codes with star or hash fall back to the digits`() {
        assertThat(PhoneKey.of("*121#", "91")).isEqualTo("#121")
        assertThat(PhoneKey.of("", "91")).isNull()
    }

    @Test fun `same matches on the last ten digits across country codes`() {
        // Saved as +1 by mistake on an Indian SIM: the subscriber number is still the same person.
        assertThat(PhoneKey.same("+1 98765 43210", "98765 43210", "91")).isTrue()
        assertThat(PhoneKey.same("+919876543210", "+919876543211", "91")).isFalse()
        assertThat(PhoneKey.same(null, "+919876543210", "91")).isFalse()
    }
}
