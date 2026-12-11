package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CallPreferencesTest {
    @Test fun `quick responses are trimmed, de-duplicated and capped`() {
        val raw = listOf("  Busy  ", "", "Busy", "x".repeat(200)) + (1..10).map { "Reply $it" }
        val out = QuickResponses.sanitize(raw)
        assertThat(out.first()).isEqualTo("Busy")
        assertThat(out.size).isEqualTo(QuickResponses.MAX)
        assertThat(out[1].length).isEqualTo(QuickResponses.MAX_LENGTH)
    }

    @Test fun `an empty list falls back to the defaults`() {
        assertThat(QuickResponses.sanitize(listOf(" ", ""))).isEqualTo(QuickResponses.DEFAULTS)
    }

    @Test fun `last name first`() {
        assertThat(formatName("Priya Sharma", NameFormat.LAST_FIRST)).isEqualTo("Sharma, Priya")
        assertThat(formatName("Arjun Kumar Mehta", NameFormat.LAST_FIRST)).isEqualTo("Mehta, Arjun Kumar")
        assertThat(formatName("Mom", NameFormat.LAST_FIRST)).isEqualTo("Mom")
        assertThat(formatName("+91 98765 43210", NameFormat.LAST_FIRST)).isEqualTo("+91 98765 43210")
        assertThat(formatName("Priya Sharma", NameFormat.FIRST_FIRST)).isEqualTo("Priya Sharma")
    }

    @Test fun `sort by last name`() {
        val names = listOf("Priya Sharma", "Arjun Mehta", "Mom", "Zoya Ali")
        assertThat(names.sortedBy { sortKey(it, ContactSort.LAST_NAME) }).containsExactly("Zoya Ali", "Arjun Mehta", "Mom", "Priya Sharma").inOrder()
        assertThat(names.sortedBy { sortKey(it, ContactSort.FIRST_NAME) }).containsExactly("Arjun Mehta", "Mom", "Priya Sharma", "Zoya Ali").inOrder()
    }
}
