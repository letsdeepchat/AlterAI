package com.altercall.data.repository

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Messaging groups store "number<TAB>name" lines in the encrypted messages database. */
class GroupMembersTest {
    @Test fun `members round-trip`() {
        val members = listOf("+919876543210" to "Mom", "+919820044120" to "Arjun Mehta")
        assertThat(SmsRepository.decodeMembers(SmsRepository.encodeMembers(members))).isEqualTo(members)
    }

    @Test fun `tabs and newlines in names can't break the format`() {
        val encoded = SmsRepository.encodeMembers(listOf("+91 98765" to "A\tB\nC"))
        assertThat(SmsRepository.decodeMembers(encoded)).containsExactly("+91 98765" to "A B C")
    }

    @Test fun `a member without a name shows the number`() {
        assertThat(SmsRepository.decodeMembers("+919876543210\t\n\n")).containsExactly("+919876543210" to "+919876543210")
    }
}
