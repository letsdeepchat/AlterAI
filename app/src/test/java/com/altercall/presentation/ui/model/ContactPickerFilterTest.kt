package com.altercall.presentation.ui.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ContactPickerFilterTest {
    private val all = listOf(
        ContactUi(1, "Rahul Sharma", "+91 98123 45678"),
        ContactUi(2, "Priya (Clinic)", "080-4123 4567"),
        ContactUi(3, "Mom", "09876543210"),
        ContactUi(4, "rahul office", "+1 415 555 0100"),
    )

    private fun names(q: String) = filterContacts(all, q).map { it.name }

    @Test fun `blank query lists everyone`() = assertThat(names("  ")).hasSize(4)
    @Test fun `name search is case-insensitive and matches anywhere`() {
        assertThat(names("RAHUL")).containsExactly("Rahul Sharma", "rahul office")
        assertThat(names("clin")).containsExactly("Priya (Clinic)")
    }
    @Test fun `number search ignores spaces, dashes, +91 and a leading 0`() {
        assertThat(names("98123")).containsExactly("Rahul Sharma")
        assertThat(names("+91 98123 45678")).containsExactly("Rahul Sharma")
        assertThat(names("09876")).containsExactly("Mom")
        assertThat(names("41234")).containsExactly("Priya (Clinic)")
        assertThat(names("415 555")).containsExactly("rahul office")
    }
    @Test fun `no match is empty`() = assertThat(names("zzz")).isEmpty()
}
