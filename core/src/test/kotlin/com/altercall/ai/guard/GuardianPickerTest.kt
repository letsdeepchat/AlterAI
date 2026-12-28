package com.altercall.ai.guard

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GuardianPickerTest {
    private val rows = listOf(
        PhoneRow(1, "Rahul Sharma", "+91 98123 45678", "Mobile", isPrimary = true),
        PhoneRow(1, "Rahul Sharma", "098123 45678", "Mobile"),            // same number, synced twice
        PhoneRow(1, "Rahul Sharma", "+91 80 4123 4567", "Work"),
        PhoneRow(2, "mom", "09876543210", "Mobile"),
        PhoneRow(3, "Priya", "+91 99999 00001", "Home"),
        PhoneRow(4, "Bank IVR", "1800 266 1234", "Work"),                 // too short for a text? 11 digits: allowed
        PhoneRow(5, "Short code", "56161", "Other"),
        PhoneRow(6, "", "+91 91234 56789", "Mobile"),
    )

    private val built = GuardianPicker.build(rows, existingGuardianNumbers = listOf("+919999900001"), countryCode = "91")

    @Test fun `contacts are grouped, sorted by name and duplicates within a contact collapse`() {
        assertThat(built.map { it.name }).containsExactly("+91 91234 56789", "Bank IVR", "mom", "Priya", "Rahul Sharma", "Short code").inOrder()
        val rahul = built.single { it.contactId == 1L }
        assertThat(rahul.numbers.map { it.typeLabel }).containsExactly("Mobile", "Work").inOrder()
        assertThat(rahul.numbers.first().key).isEqualTo("+919812345678")
    }

    @Test fun `numbers already guardians are marked and not selectable`() {
        val priya = built.single { it.name == "Priya" }.numbers.single()
        assertThat(priya.alreadyAdded).isTrue()
        assertThat(priya.selectable).isFalse()
    }

    @Test fun `an existing guardian saved in another format still counts as added`() {
        val b = GuardianPicker.build(rows, listOf("98123 45678"), "91")
        assertThat(b.single { it.contactId == 1L }.numbers.first().alreadyAdded).isTrue()
    }

    @Test fun `short codes are listed but not selectable`() {
        val s = built.single { it.name == "Short code" }.numbers.single()
        assertThat(s.valid).isFalse()
        assertThat(s.selectable).isFalse()
    }

    @Test fun `search by name or by digits, ignoring +91, spaces and a leading 0`() {
        assertThat(GuardianPicker.filter(built, "RAH").map { it.name }).containsExactly("Rahul Sharma")
        assertThat(GuardianPicker.filter(built, "098765").map { it.name }).containsExactly("mom")
        assertThat(GuardianPicker.filter(built, "+91 98123").map { it.name }).containsExactly("Rahul Sharma")
        // A number hit keeps only the matching number of that contact.
        assertThat(GuardianPicker.filter(built, "4123 4567").single().numbers.map { it.typeLabel }).containsExactly("Work")
        assertThat(GuardianPicker.filter(built, "zzz")).isEmpty()
        assertThat(GuardianPicker.filter(built, "  ")).isEqualTo(built)
    }

    @Test fun `selected keys become one guardian per number, skipping already-added ones`() {
        val keys = setOf("+919812345678", "+918041234567", "+919876543210", "+919999900001")
        val g = GuardianPicker.guardiansFor(keys, built)
        assertThat(g.map { it.name to it.number }).containsExactly(
            "mom" to "09876543210",
            "Rahul Sharma" to "+91 98123 45678",
            "Rahul Sharma" to "+91 80 4123 4567",
        ).inOrder()
    }

    @Test fun `room left for more guardians never goes negative`() {
        assertThat(GuardianPicker.remaining(0)).isEqualTo(GuardianAlerts.MAX_GUARDIANS)
        assertThat(GuardianPicker.remaining(GuardianAlerts.MAX_GUARDIANS + 3)).isEqualTo(0)
        assertThat(GuardianAlerts.MAX_GUARDIANS).isAtLeast(10)
    }

    @Test fun `family only has to be able to call, so landlines count and short codes don't`() {
        for (n in listOf("+91 98123 45678", "080-4123 4567", "+1 (415) 555-0100", "412345")) assertThat(GuardianPicker.canCall(n)).isTrue()
        for (n in listOf("", "139", "12345", "JioPay", "VM-HDFCBK", "1234567890123456")) assertThat(GuardianPicker.canCall(n)).isFalse()
        val rows = listOf(PhoneRow(7, "Home", "080 4123 4567", "Home"), PhoneRow(8, "Tax helpline", "1961", "Work"))
        val family = GuardianPicker.build(rows, emptyList(), "91", GuardianPicker::canCall).associate { it.name to it.numbers.single() }
        assertThat(family.getValue("Home").selectable).isTrue()
        assertThat(family.getValue("Tax helpline").selectable).isFalse()
        assertThat(GuardianPicker.remaining(existing = 18, max = 20)).isEqualTo(2)
    }
}
