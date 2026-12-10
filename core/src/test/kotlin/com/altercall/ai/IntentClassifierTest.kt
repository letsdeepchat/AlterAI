package com.altercall.ai

import com.altercall.domain.CallerIntent
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IntentClassifierTest {
    private val c = IntentClassifier()

    @Test fun silence() = assertThat(c.classify("  ").intent).isEqualTo(CallerIntent.SILENCE)

    @Test fun delivery() {
        val r = c.classify("Hi this is Ravi from Amazon, I have a parcel delivery at your door")
        assertThat(r.intent).isEqualTo(CallerIntent.DELIVERY)
        assertThat(r.extractedName).isEqualTo("Ravi")
    }

    @Test fun scamBeatsTelemarketing() {
        val r = c.classify("Special offer! Your KYC is pending, your account will be blocked, share the OTP immediately")
        assertThat(r.intent).isEqualTo(CallerIntent.SCAM_URGENCY)
        assertThat(r.confidence).isGreaterThan(0.9)
    }

    @Test fun telemarketing() =
        assertThat(c.classify("We have a limited time pre-approved credit card offer for you").intent).isEqualTo(CallerIntent.TELEMARKETING)

    @Test fun personal() =
        assertThat(c.classify("Hey it's me, your brother, this is my new number").intent).isEqualTo(CallerIntent.PERSONAL)

    @Test fun vagueIsUnknown() =
        assertThat(c.classify("hello hello can you hear me").intent).isEqualTo(CallerIntent.UNKNOWN)

    @Test fun wordBoundaries() {
        // "ups" must not match inside "groups"; "free" not inside "freedom"
        assertThat(c.classify("groups of freedom").matchedTerms).isEmpty()
    }

    @Test fun myNameIs() = assertThat(c.extractName("my name is priya sharma")).isEqualTo("Priya sharma")
}
