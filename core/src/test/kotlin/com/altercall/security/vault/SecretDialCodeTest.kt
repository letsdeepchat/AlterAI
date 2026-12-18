package com.altercall.security.vault

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SecretDialCodeTest {
    private val salt = ByteArray(16) { it.toByte() }
    private val secret = ByteArray(32) { (it * 7).toByte() }
    private val stored = SecretDialCode.digest("#2580#", salt, secret)

    @Test fun `the exact code matches, nothing else does`() {
        assertThat(SecretDialCode.matches("#2580#", salt, secret, stored)).isTrue()
        assertThat(SecretDialCode.matches(" #25 80# ", salt, secret, stored)).isTrue() // spaces from paste are ignored
        assertThat(SecretDialCode.matches("##2580##", salt, secret, stored)).isFalse()
        assertThat(SecretDialCode.matches("#2581#", salt, secret, stored)).isFalse()
        assertThat(SecretDialCode.matches("2580", salt, secret, stored)).isFalse()
    }

    @Test fun `the hash depends on the salt and the sealed secret, and never contains the code`() {
        val other = SecretDialCode.digest("#2580#", ByteArray(16), secret)
        assertThat(other).isNotEqualTo(stored)
        assertThat(SecretDialCode.digest("#2580#", salt, ByteArray(32))).isNotEqualTo(stored)
        assertThat(String(stored, Charsets.ISO_8859_1)).doesNotContain("2580")
        assertThat(stored).hasLength(32)
    }

    @Test fun `emergency numbers are never candidates`() {
        listOf("112", "911", "100", "101", "102", "108", "999", "1930", "#112#", "#1098#").forEach {
            assertThat(SecretDialCode.isCandidate(it)).isFalse()
        }
    }

    @Test fun `carrier USSD and MMI codes are never candidates`() {
        listOf("*#06#", "*123#", "*121*1#", "#31#", "*#31#", "##002#", "**21*9876543210#", "*#*#4636#*#*", "#121#", "##4636#")
            .forEach { assertThat(SecretDialCode.isCandidate(it)).isFalse() }
        assertThat(UssdMmi.isServiceCode("*#06#")).isTrue()
        assertThat(UssdMmi.isServiceCode("#31#")).isTrue()
        assertThat(UssdMmi.isServiceCode("##002#")).isTrue()
        assertThat(UssdMmi.isServiceCode("#121#")).isTrue()
        assertThat(UssdMmi.isServiceCode("#2580#")).isFalse()
        assertThat(UssdMmi.isServiceCode("##2580##")).isFalse()
    }

    @Test fun `vault code shapes are #digits# or ##digits## with 4 to 12 digits`() {
        assertThat(SecretDialCode.isCandidate("#2580#")).isTrue()
        assertThat(SecretDialCode.isCandidate("##2580##")).isTrue()
        assertThat(SecretDialCode.isCandidate("##2580#")).isFalse()   // asymmetric, like carrier ##SC# codes
        assertThat(SecretDialCode.isCandidate("#258#")).isFalse()
        assertThat(SecretDialCode.isCandidate("#1234567890123#")).isFalse()
        assertThat(SecretDialCode.isCandidate("#12*4#")).isFalse()
    }

    @Test fun `setup explains what is wrong with a code`() {
        assertThat(SecretDialCode.validate("#2580#")).isNull()
        assertThat(SecretDialCode.validate("##123456##")).isNull()
        assertThat(SecretDialCode.validate("2580")).isEqualTo(SecretDialCode.Problem.SHAPE)
        assertThat(SecretDialCode.validate("#25a0#")).isEqualTo(SecretDialCode.Problem.SHAPE)
        assertThat(SecretDialCode.validate("###2580###")).isEqualTo(SecretDialCode.Problem.SHAPE)
        assertThat(SecretDialCode.validate("#258#")).isEqualTo(SecretDialCode.Problem.TOO_SHORT)
        assertThat(SecretDialCode.validate("#1234567890123#")).isEqualTo(SecretDialCode.Problem.TOO_LONG)
        assertThat(SecretDialCode.validate("#1098#")).isEqualTo(SecretDialCode.Problem.EMERGENCY)
        assertThat(SecretDialCode.validate("#2580#", confirm = "#2581#")).isEqualTo(SecretDialCode.Problem.MISMATCH)
        assertThat(SecretDialCode.validate("#2580#", confirm = "#2580#")).isNull()
    }

    @Test fun `setup digits become the dialled code`() {
        assertThat(SecretDialCode.fromDigits("2580")).isEqualTo("#2580#")
        assertThat(SecretDialCode.fromDigits(" #25 80# ")).isEqualTo("#2580#")
        assertThat(SecretDialCode.validate(SecretDialCode.fromDigits("12"))).isEqualTo(SecretDialCode.Problem.TOO_SHORT)
        assertThat(SecretDialCode.validate(SecretDialCode.fromDigits(""))).isEqualTo(SecretDialCode.Problem.SHAPE)
    }
}
