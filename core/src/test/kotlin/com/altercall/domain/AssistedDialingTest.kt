package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AssistedDialingTest {
    @Test fun `roaming rewrites a national number to the home country code`() {
        assertThat(AssistedDialing.rewrite("098765 43210", "91", "in", "ae")).isEqualTo("+919876543210")
        assertThat(AssistedDialing.rewrite("98765 43210", "91", "in", "ae")).isEqualTo("+919876543210")
        assertThat(AssistedDialing.rewrite("919876543210", "91", "in", "ae")).isEqualTo("+919876543210")
    }

    @Test fun `no rewrite at home, for international numbers, short codes or emergencies`() {
        assertThat(AssistedDialing.rewrite("98765 43210", "91", "in", "in")).isEqualTo("98765 43210")
        assertThat(AssistedDialing.rewrite("+971 50 123 4567", "91", "in", "ae")).isEqualTo("+971 50 123 4567")
        assertThat(AssistedDialing.rewrite("0097150123456", "91", "in", "ae")).isEqualTo("0097150123456")
        assertThat(AssistedDialing.rewrite("121", "91", "in", "ae")).isEqualTo("121")
        assertThat(AssistedDialing.rewrite("*121#", "91", "in", "ae")).isEqualTo("*121#")
        assertThat(AssistedDialing.rewrite("112", "91", "in", "ae", isEmergency = true)).isEqualTo("112")
        assertThat(AssistedDialing.rewrite("98765 43210", "91", "", "ae")).isEqualTo("98765 43210")
    }
}
