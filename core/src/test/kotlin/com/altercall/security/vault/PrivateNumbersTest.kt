package com.altercall.security.vault

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PrivateNumbersTest {
    private val p = PrivateNumbers.of(listOf("+919876543210", "+14155550123"), "91")

    @Test fun `matches the same number in any format`() {
        assertThat(p.hides("+91 98765 43210")).isTrue()
        assertThat(p.hides("098765 43210")).isTrue()
        assertThat(p.hides("9876543210")).isTrue()
        assertThat(p.hides("+1 (415) 555-0123")).isTrue()
    }

    @Test fun `other numbers, blanks and short codes are not hidden`() {
        assertThat(p.hides("+919876543211")).isFalse()
        assertThat(p.hides(null)).isFalse()
        assertThat(p.hides("")).isFalse()
        assertThat(p.hides("121")).isFalse()
        assertThat(PrivateNumbers.NONE.hides("+919876543210")).isFalse()
    }

    @Test fun `size counts distinct numbers`() {
        assertThat(PrivateNumbers.of(listOf("+919876543210", "09876543210"), "91").size).isEqualTo(1)
        assertThat(PrivateNumbers.of(emptyList(), "91").isEmpty).isTrue()
    }
}
