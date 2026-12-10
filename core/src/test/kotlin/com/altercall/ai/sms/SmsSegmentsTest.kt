package com.altercall.ai.sms

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmsSegmentsTest {
    @Test fun gsmSingleAndMulti() {
        assertThat(SmsSegments.of("a".repeat(160)).parts).isEqualTo(1)
        assertThat(SmsSegments.of("a".repeat(161)).parts).isEqualTo(2)
        assertThat(SmsSegments.of("a".repeat(306)).parts).isEqualTo(2)
        assertThat(SmsSegments.of("a".repeat(307)).parts).isEqualTo(3)
    }

    @Test fun extensionCharsCostTwo() = assertThat(SmsSegments.of("€".repeat(80)).used).isEqualTo(160)

    @Test fun unicodeSwitchesTo70() {
        val i = SmsSegments.of("Hi 👋")
        assertThat(i.unicode).isTrue()
        assertThat(i.perPart).isEqualTo(70)
        assertThat(SmsSegments.of("ü".repeat(10) + "ł".repeat(61)).parts).isEqualTo(2)
    }

    @Test fun emptyIsOnePart() = assertThat(SmsSegments.of("").parts).isEqualTo(1)
}
