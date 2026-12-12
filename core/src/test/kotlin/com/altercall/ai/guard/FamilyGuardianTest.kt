package com.altercall.ai.guard

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FamilyGuardianTest {
    private val ist: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    private val at = Calendar.getInstance(ist).apply { clear(); set(2026, 11, 12, 18, 14) }.timeInMillis

    @Test fun alertNamesTheOwnerAndNeverTheCode() {
        val s = GuardianAlerts.alert("Asha", SensitiveKind.OTP, "+91 98301 22110", at, ist)
        assertThat(s).isEqualTo("Callion: Asha got a one-time code during a call from an unknown number ending 2110 at 6:14 PM. It may be a scam. Please call Asha now.")
        assertThat(s.length).isAtMost(160) // one SMS
    }

    @Test fun placeholderNameBecomesNeutral() {
        val s = GuardianAlerts.alert("the owner", SensitiveKind.UPI_REQUEST, null, at, ist)
        assertThat(s).startsWith("Callion: Your family member got a UPI payment request during a call from an unknown number at 6:14 PM.")
        assertThat(s).endsWith("Please call them now.")
        assertThat(s.length).isAtMost(160)
    }

    @Test fun inviteExplainsWhatIsNeverShared() {
        assertThat(GuardianAlerts.invite("Asha")).contains("Codes and messages are never shared")
        assertThat(GuardianAlerts.invite("")).startsWith("Callion: Your family member added you")
    }

    @Test fun atMostOneAlertEveryTenMinutesAndFiveADay() {
        val now = 10 * 86_400_000L
        assertThat(GuardianAlerts.mayAlert(emptyList(), now)).isTrue()
        assertThat(GuardianAlerts.mayAlert(listOf(now - 5 * 60_000L), now)).isFalse()
        assertThat(GuardianAlerts.mayAlert(listOf(now - 11 * 60_000L), now)).isTrue()
        val five = (1..5).map { now - it * 3_600_000L }
        assertThat(GuardianAlerts.mayAlert(five, now)).isFalse()
        val yesterday = (1..5).map { now - 86_400_000L - it * 3_600_000L }
        assertThat(GuardianAlerts.mayAlert(yesterday, now)).isTrue()
    }

    @Test fun onlyPhoneNumbersCanBeGuardians() {
        assertThat(GuardianAlerts.validNumber("+91 98765 43210")).isTrue()
        assertThat(GuardianAlerts.validNumber("9876543210")).isTrue()
        assertThat(GuardianAlerts.validNumber("AX-HDFCBK")).isFalse()
        assertThat(GuardianAlerts.validNumber("56161")).isFalse()
    }
}
