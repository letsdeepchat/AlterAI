package com.altercall.presentation.ui.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Dialer › Contacts: Phone / Email / Company toggles and search. */
class ContactsFilterTest {
    private val rows = listOf(
        ContactRowUi(1, "Aarav Shah", "+91 98200 11223", "aarav@example.com", "Infosys", null, false),
        ContactRowUi(2, "Deepa Iyer", null, "deepa@example.com", null, null, false),
        ContactRowUi(3, "Mom", "098765 43210", null, null, null, true),
        ContactRowUi(4, "HDFC Helpdesk", "1800 202 6161", null, "HDFC Bank", null, false),
    )

    private fun names(q: String = "", vararg f: ContactKindFilter) = filterContactRows(rows, q, f.toSet()).map { it.name }

    @Test fun `no toggle shows everyone`() { assertThat(names()).hasSize(4) }
    @Test fun `phone contacts have a number`() { assertThat(names(f = arrayOf(ContactKindFilter.PHONE))).containsExactly("Aarav Shah", "Mom", "HDFC Helpdesk") }
    @Test fun `email contacts have an address`() { assertThat(names(f = arrayOf(ContactKindFilter.EMAIL))).containsExactly("Aarav Shah", "Deepa Iyer") }
    @Test fun `company contacts have an organisation`() { assertThat(names(f = arrayOf(ContactKindFilter.COMPANY))).containsExactly("Aarav Shah", "HDFC Helpdesk") }
    @Test fun `ticked toggles combine with or`() {
        assertThat(names(f = arrayOf(ContactKindFilter.EMAIL, ContactKindFilter.COMPANY))).containsExactly("Aarav Shah", "Deepa Iyer", "HDFC Helpdesk")
    }
    @Test fun `search matches name, company, email and digits`() {
        assertThat(names("infosys")).containsExactly("Aarav Shah")
        assertThat(names("deepa@")).containsExactly("Deepa Iyer")
        assertThat(names("98765")).containsExactly("Mom")
        assertThat(names("hdfc", ContactKindFilter.EMAIL)).isEmpty()
    }
    @Test fun `a new contact needs at least one field`() {
        assertThat(NewContactUi().canSave).isFalse()
        assertThat(NewContactUi(phone = "98765").canSave).isTrue()
        assertThat(NewContactUi(first = "Ravi", saving = true).canSave).isFalse()
    }
}
