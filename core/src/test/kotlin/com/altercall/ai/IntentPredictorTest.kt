package com.altercall.ai

import com.altercall.ai.IntentPredictor.Clues
import com.altercall.domain.CallerIntent
import com.altercall.domain.NumberSeries
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IntentPredictorTest {

    @Test fun `no clues means no badge`() {
        assertThat(IntentPredictor.predict(Clues())).isNull()
        assertThat(IntentPredictor.predict(Clues(textsFromNumber = 1))).isNull() // one weak clue isn't enough
    }

    @Test fun `a delivery text naming the caller's number predicts a delivery`() {
        val p = IntentPredictor.predict(Clues(textsMentioningNumber = listOf(
            "Your Amazon order is out for delivery today. Delivery agent: Ravi 98xxxxx210, OTP 4821",
        )))!!
        assertThat(p.category).isEqualTo(CallCategory.DELIVERY)
        assertThat(p.label).isEqualTo("Likely delivery")
        assertThat(p.why).contains("delivery text")
    }

    @Test fun `TRAI series and official helplines predict finance or promotion`() {
        assertThat(IntentPredictor.predict(Clues(series = NumberSeries.SERVICE_1600))!!.category).isEqualTo(CallCategory.FINANCIAL)
        assertThat(IntentPredictor.predict(Clues(series = NumberSeries.PROMOTIONAL_140))!!.category).isEqualTo(CallCategory.PROMOTIONAL)
        assertThat(IntentPredictor.predict(Clues(helplineOrg = "HDFC Bank"))!!.why).isEqualTo("Official helpline of HDFC Bank")
    }

    @Test fun `the network name is read for business words, and a plain name reads as a person`() {
        assertThat(IntentPredictor.predict(Clues(networkName = "BLUEDART EXPRESS LTD"))!!.category).isEqualTo(CallCategory.DELIVERY)
        assertThat(IntentPredictor.predict(Clues(networkName = "ICICI BANK"))!!.category).isEqualTo(CallCategory.FINANCIAL)
        // A person's KYC name alone is weak evidence; with an earlier call it is enough.
        assertThat(IntentPredictor.predict(Clues(networkName = "Rahul Sharma"))).isNull()
        assertThat(IntentPredictor.predict(Clues(networkName = "Rahul Sharma", earlierCalls = 1))!!.category).isEqualTo(CallCategory.PERSONAL)
        assertThat(IntentPredictor.predict(Clues(networkName = "Sharma Tech Solutions", earlierCalls = 1))).isNull()
    }

    @Test fun `what the caller told the AI before is remembered`() {
        assertThat(IntentPredictor.predict(Clues(earlierIntent = CallerIntent.TELEMARKETING))!!.category).isEqualTo(CallCategory.PROMOTIONAL)
        assertThat(IntentPredictor.predict(Clues(earlierIntent = CallerIntent.SCAM_URGENCY))).isNull() // the risk badge covers that
    }

    @Test fun `texting each other outweighs a weak business hint`() {
        val p = IntentPredictor.predict(Clues(repliedToNumber = true, textsFromNumber = 4, networkName = "City Tours"))!!
        assertThat(p.category).isEqualTo(CallCategory.PERSONAL)
        assertThat(p.confidence).isLessThan(0.8) // mixed evidence lowers confidence
    }

    @Test fun `texts mention a number written out or masked`() {
        val n = "9876543210"
        assertThat(IntentPredictor.mentions("Call your agent on +91 98765-43210", n)).isTrue()
        assertThat(IntentPredictor.mentions("Delivery agent: Ravi 98xxxxx210", n)).isTrue()
        assertThat(IntentPredictor.mentions("Delivery agent: Ravi 98xxxxx211", n)).isFalse()
        assertThat(IntentPredictor.mentions("OTP 482193 for order 12345678", n)).isFalse()
    }

    @Test fun `a risky caller is never badged personal, other badges stay`() {
        val personal = IntentPredictor.predict(Clues(repliedToNumber = true, textsFromNumber = 4))!!
        assertThat(personal.category).isEqualTo(CallCategory.PERSONAL)
        assertThat(IntentPredictor.badge(personal, 0.1)).isEqualTo(personal)
        assertThat(IntentPredictor.badge(personal, null)).isEqualTo(personal)
        assertThat(IntentPredictor.badge(personal, 0.8)).isNull()
        val bank = personal.copy(category = CallCategory.FINANCIAL)
        assertThat(IntentPredictor.badge(bank, 0.8)).isEqualTo(bank)
        assertThat(IntentPredictor.badge(null, 0.8)).isNull()
    }
}
