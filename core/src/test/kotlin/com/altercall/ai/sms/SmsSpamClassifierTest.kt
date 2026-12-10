package com.altercall.ai.sms

import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SmsSpamClassifierTest {
    private val c = SmsSpamClassifier()
    private fun v(sender: String, body: String, contact: Boolean = false, replied: Boolean = false, rule: SmsRuleVerdict = SmsRuleVerdict.NONE, s: Sensitivity = Sensitivity.BALANCED) =
        c.classify(SmsSignals(sender, body, contact, replied, rule), s)

    @Test fun smishingWithShortLinkIsSpam() {
        val r = v("+14155550123", "URGENT: your account will be suspended. Verify your details at bit.ly/3xYz now")
        assertThat(r.label).isEqualTo(SmsLabel.SPAM)
        assertThat(r.reasons).contains("Shortened link hides the destination")
    }

    @Test fun tollScamIsSpam() =
        assertThat(v("+12025550199", "Unpaid toll of \$3.75 due. Final notice: pay at http://ezdrive-pay.xyz/a to avoid fees").label).isEqualTo(SmsLabel.SPAM)

    @Test fun rawIpLinkIsSpam() =
        assertThat(v("+447700900123", "Your parcel redelivery: http://192.168.4.20/track click to confirm your address").label).isEqualTo(SmsLabel.SPAM)

    @Test fun contactIsClean() =
        assertThat(v("+14155550100", "Running late, see you at 7! https://maps.app/xyz", contact = true).label).isEqualTo(SmsLabel.CLEAN)

    @Test fun plainUnknownTextIsClean() =
        assertThat(v("+14155550111", "Hi, this is Sam from the dentist, can you call us back about Tuesday?").label).isEqualTo(SmsLabel.CLEAN)

    @Test fun bankOtpIsTransactionalNotSpam() {
        assertThat(v("VM-HDFCBK", "123456 is your OTP for txn of Rs.2,500 at AMAZON. Do not share it with anyone.").label).isEqualTo(SmsLabel.TRANSACTIONAL)
        assertThat(v("AX-ICICIB", "Rs 1,200.00 debited from A/c XX1234 on 09-Dec. Avl Bal Rs 8,400").label).isEqualTo(SmsLabel.TRANSACTIONAL)
    }

    @Test fun fakeBankWithShortLinkStillSpam() =
        assertThat(v("+919876543210", "Your KYC is pending, account will be blocked today. Update at bit.ly/kyc-upd8 OTP 4433").label).isEqualTo(SmsLabel.SPAM)

    @Test fun rulesWin() {
        assertThat(v("+14155550123", "hello", rule = SmsRuleVerdict.BLOCK).label).isEqualTo(SmsLabel.SPAM)
        assertThat(v("+14155550123", "Claim your prize bit.ly/x", rule = SmsRuleVerdict.ALLOW).label).isEqualTo(SmsLabel.CLEAN)
    }

    @Test fun replyingMakesConversationClean() =
        assertThat(v("+14155550123", "Click here to see the photos www.example.com/p", replied = true).label).isEqualTo(SmsLabel.CLEAN)

    @Test fun strictIsMoreAggressiveThanBalanced() {
        val body = "Limited time offer! Visit www.deals-today.shop"
        val balanced = v("+14155550123", body).label
        val strict = v("+14155550123", body, s = Sensitivity.STRICT).label
        assertThat(strict.ordinal).isAtLeast(balanced.ordinal)
        assertThat(strict).isAnyOf(SmsLabel.SUSPICIOUS, SmsLabel.SPAM)
    }

    @Test fun senderKinds() {
        assertThat(SmsSpamClassifier.senderKind("VM-HDFCBK", false)).isEqualTo(SenderKind.ALPHANUMERIC)
        assertThat(SmsSpamClassifier.senderKind("72727", false)).isEqualTo(SenderKind.SHORT_CODE)
        assertThat(SmsSpamClassifier.senderKind("+14155550123", false)).isEqualTo(SenderKind.PHONE_NUMBER)
        assertThat(SmsSpamClassifier.senderKind("a@b.com", false)).isEqualTo(SenderKind.EMAIL)
    }
}
