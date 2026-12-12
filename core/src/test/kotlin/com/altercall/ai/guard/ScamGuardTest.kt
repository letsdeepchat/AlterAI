package com.altercall.ai.guard

import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSignals
import com.altercall.ai.sms.SmsSpamClassifier
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.TimeZone

class TacticDetectorTest {
    private fun tactics(text: String, src: TextSource = TextSource.SPEECH) = TacticDetector.detect(text, src).map { it.tactic }.toSet()

    @Test fun digitalArrestScriptHitsAuthorityThreatIsolation() {
        val t = tactics("This is inspector Sharma from CBI. A parcel with drugs found in your name, an arrest warrant is issued. Don't disconnect and don't tell anyone.")
        assertThat(t).containsAtLeast(ScamTactic.AUTHORITY, ScamTactic.THREAT, ScamTactic.ISOLATION)
    }

    @Test fun hinglishIsDetected() {
        val t = tactics("Main bank se bol raha hoon, aapka account block ho jayega, turant OTP batao aur kisi ko mat batana")
        assertThat(t).containsAtLeast(ScamTactic.THREAT, ScamTactic.URGENCY, ScamTactic.SECRET_REQUEST, ScamTactic.ISOLATION, ScamTactic.IMPERSONATION)
    }

    @Test fun devanagariIsDetected() {
        val t = tactics("मैं पुलिस से बोल रहा हूँ, आपको गिरफ्तार किया जाएगा, तुरंत पैसे भेजो")
        assertThat(t).containsAtLeast(ScamTactic.AUTHORITY, ScamTactic.THREAT, ScamTactic.URGENCY, ScamTactic.MONEY_REQUEST)
    }

    @Test fun bankOtpTextIsNotASecretRequest() {
        // Real OTP texts say "OTP" and "do not share": that is a warning, not a request.
        assertThat(tactics("482913 is your OTP for a txn of Rs 2,500. Do not share it with anyone.", TextSource.SMS)).doesNotContain(ScamTactic.SECRET_REQUEST)
        assertThat(tactics("Never share your OTP or PIN with anyone, SBI never asks for it.", TextSource.SMS)).doesNotContain(ScamTactic.SECRET_REQUEST)
    }

    @Test fun smsRequestForOtpIsASecretRequest() {
        val hits = TacticDetector.detect("Dear customer, reply with the OTP to complete KYC", TextSource.SMS)
        assertThat(hits.map { it.tactic }).contains(ScamTactic.SECRET_REQUEST)
        assertThat(hits.first { it.tactic == ScamTactic.SECRET_REQUEST }.label).isEqualTo("Secret request (OTP)")
    }

    @Test fun ordinaryChatHasNoTactics() {
        assertThat(tactics("Hi, it's Priya, running ten minutes late for lunch, see you there")).isEmpty()
        assertThat(tactics("Your Amazon order has been delivered. Rate your experience.", TextSource.SMS)).isEmpty()
    }

    @Test fun remoteAccessApps() =
        assertThat(tactics("Please install AnyDesk so I can fix your refund")).contains(ScamTactic.REMOTE_ACCESS)
}

class RiskExplainerTest {
    @Test fun headlineMatchesTheRoadmapExample() {
        val r = RiskExplainer.forCall(0.4, emptyList(), listOf("This is the CBI. Arrest warrant pending. Share the OTP immediately"), live = true)
        assertThat(r.score).isAtLeast(90)
        assertThat(r.level).isEqualTo(RiskLevel.CRITICAL)
        assertThat(r.headline).startsWith("Risk ${r.score}/100 · Detected: ")
        assertThat(r.headline).contains("Secret request (OTP)")
        assertThat(r.headline).contains("Authority claim")
        assertThat(r.recommendation).contains("Hang up")
    }

    @Test fun trustedContactStaysLowEvenWithUrgency() {
        val r = RiskExplainer.explain(0.001, TacticDetector.detect("urgent, call me right now", TextSource.SMS), emptyList(), RiskContext.SMS, trusted = true)
        assertThat(r.score).isLessThan(15)
        assertThat(r.recommendation).isEqualTo("No action needed")
    }

    @Test fun smsAdviceDoesNotSayHangUp() {
        val v = SmsSpamClassifier().classify(SmsSignals("+919812345678", "Your account will be blocked today. Share your UPI PIN to keep it active bit.ly/x", false))
        val r = RiskExplainer.forSms(v, "Your account will be blocked today. Share your UPI PIN to keep it active bit.ly/x")
        assertThat(r.level).isAtLeast(RiskLevel.HIGH)
        assertThat(r.recommendation).doesNotContain("Hang up")
        assertThat(r.signals).isNotEmpty()
    }

    @Test fun realBankAlertIsSafe() {
        val body = "Rs 1,200.00 debited from A/c XX1234 on 09-Dec. Avl Bal Rs 8,400"
        val v = SmsSpamClassifier().classify(SmsSignals("AX-ICICIB", body, false))
        assertThat(v.label).isEqualTo(SmsLabel.TRANSACTIONAL)
        val r = RiskExplainer.forSms(v, body)
        assertThat(r.level).isAtMost(RiskLevel.LOW)
        assertThat(r.tactics).isEmpty()
    }
}

class OtpGuardTest {
    private val unknownCall = CallContext(onCall = true, endedAgoMs = null, callerKnown = false, callerLabel = "+91 98765 43210", callerNumber = "+919876543210", outgoing = false)

    @Test fun findsAndMasksTheCodeButNotAmountsOrAccounts() {
        val body = "482913 is your OTP for txn of Rs.2500 at AMAZON on card XX1234. Do not share it."
        assertThat(OtpGuard.codes(body)).containsExactly("482913")
        assertThat(OtpGuard.mask(body)).startsWith("•••••• is your OTP")
        assertThat(OtpGuard.mask(body)).contains("Rs.2500")
        assertThat(OtpGuard.mask(body)).contains("XX1234")
    }

    @Test fun codeAfterTheWord() {
        assertThat(OtpGuard.codes("Your verification code is 5521. Valid for 10 minutes")).containsExactly("5521")
        assertThat(OtpGuard.codes("आपका ओटीपी 778812 है")).containsExactly("778812")
    }

    @Test fun warnsDuringACallWithAnUnknownNumber() {
        val d = OtpGuard.decide("Use OTP 482913 to log in to net banking", unknownCall)!!
        assertThat(d.kind).isEqualTo(SensitiveKind.OTP)
        assertThat(d.title).isEqualTo("Don't share this code")
        assertThat(d.maskedBody).doesNotContain("482913")
        assertThat(d.live).isTrue()
    }

    @Test fun keepsGuardingForThreeMinutesAfterTheCall() {
        val ended = unknownCall.copy(onCall = false, endedAgoMs = 90_000)
        assertThat(OtpGuard.decide("OTP 112233", ended)).isNotNull()
        assertThat(OtpGuard.decide("OTP 112233", ended.copy(endedAgoMs = OtpGuard.GRACE_MS + 1))).isNull()
    }

    @Test fun silentForContactsNoCallAndYourOwnCallToARealHelpline() {
        assertThat(OtpGuard.decide("OTP 112233", null)).isNull()
        assertThat(OtpGuard.decide("OTP 112233", unknownCall.copy(callerKnown = true))).isNull()
        assertThat(OtpGuard.decide("OTP 112233", unknownCall.copy(callerKnown = true), guardContacts = true)).isNotNull()
        assertThat(OtpGuard.decide("OTP 112233", unknownCall.copy(outgoing = true, callerNumber = "18001234"))).isNull()
        // Calling a "customer care" number found online is how many scams start: still guarded.
        assertThat(OtpGuard.decide("OTP 112233", unknownCall.copy(outgoing = true, callerNumber = "+919000012345"))).isNotNull()
    }

    @Test fun upiRequestAndMoneySent() {
        assertThat(OtpGuard.decide("Raju has requested Rs 4,999 via UPI. Approve in your app", unknownCall)!!.kind).isEqualTo(SensitiveKind.UPI_REQUEST)
        assertThat(OtpGuard.decide("Rs 25,000 debited from A/c XX4421 to VPA abc@ybl", unknownCall)!!.kind).isEqualTo(SensitiveKind.MONEY_SENT)
        assertThat(OtpGuard.decide("See you at 6, bring the charger", unknownCall)).isNull()
    }
}

class VerifiedDirectoryTest {
    @Test fun helplinesMatchAnyFormat() {
        assertThat(VerifiedDirectory.helplineFor("1800 1234")!!.org).isEqualTo("SBI")
        assertThat(VerifiedDirectory.helplineFor("+91 1800-1234")!!.org).isEqualTo("SBI")
        assertThat(VerifiedDirectory.helplineFor("1930")!!.org).isEqualTo("National Cyber Crime Helpline")
        assertThat(VerifiedDirectory.helplineFor("+918068727374")!!.org).isEqualTo("PhonePe")
        assertThat(VerifiedDirectory.helplineFor("+919876543210")).isNull()
    }

    @Test fun dltHeaders() {
        assertThat(VerifiedDirectory.senderFor("AX-HDFCBK-S")!!.name).isEqualTo("HDFC Bank")
        assertThat(VerifiedDirectory.senderFor("VM-SBIINB")!!.name).isEqualTo("SBI")
        assertThat(VerifiedDirectory.senderFor("+919876543210")).isNull()
        assertThat(VerifiedDirectory.senderFor("HDFCBK")).isNull() // not a DLT header
    }

    @Test fun everyHelplineBelongsToAKnownCategoryAndHasDigits() {
        VerifiedDirectory.helplines.forEach { assertThat(it.digits.length).isAtLeast(3) }
        assertThat(VerifiedDirectory.helplines.map { it.digits }).containsNoDuplicates()
    }

    @Test fun claimedOrg() {
        assertThat(VerifiedDirectory.claimedOrg("Dear SBI customer, your YONO is blocked")!!.name).isEqualTo("SBI")
        assertThat(VerifiedDirectory.claimedOrg("Your usbinfo trial expired")).isNull()
    }
}

class CheckAnythingTest {
    @Test fun kinds() {
        assertThat(CheckAnything.kindOf("+91 98765 43210")).isEqualTo(CheckKind.NUMBER)
        assertThat(CheckAnything.kindOf("https://sbi-kyc-update.xyz/login")).isEqualTo(CheckKind.LINK)
        assertThat(CheckAnything.kindOf("bit.ly/abc")).isEqualTo(CheckKind.LINK)
        assertThat(CheckAnything.kindOf("Your KYC expires today, click bit.ly/x")).isEqualTo(CheckKind.MESSAGE)
        assertThat(CheckAnything.kindOf("   ")).isEqualTo(CheckKind.EMPTY)
    }

    @Test fun lookAlikeBankLinkIsHighRisk() {
        val r = CheckAnything.check("http://sbi-kyc-update.xyz/login")
        assertThat(r.risk.level).isAtLeast(RiskLevel.HIGH)
        assertThat(r.facts.map { it.text }).contains("Pretends to be SBI: its real site is sbi.co.in")
    }

    @Test fun officialLinksAreSafe() {
        assertThat(CheckAnything.check("https://www.hdfc.bank.in/contact-us").risk.level).isEqualTo(RiskLevel.SAFE)
        assertThat(CheckAnything.check("https://cybercrime.gov.in").risk.level).isEqualTo(RiskLevel.SAFE)
        assertThat(CheckAnything.check("https://some-bank.bank.in").risk.level).isEqualTo(RiskLevel.SAFE)
        // Big platforms are not impersonating Amazon.
        assertThat(CheckAnything.check("https://s3.amazonaws.com/file.pdf").facts.map { it.text }.none { it.startsWith("Pretends") }).isTrue()
    }

    @Test fun apkAndShortenersAreFlagged() {
        assertThat(CheckAnything.check("https://bit.ly/3xyz").risk.score).isAtLeast(35)
        assertThat(CheckAnything.check("http://45.12.8.9/PM-Kisan.apk").risk.level).isEqualTo(RiskLevel.CRITICAL)
    }

    @Test fun numbers() {
        assertThat(CheckAnything.check("1800 1080").facts.first().text).startsWith("Official number: ICICI Bank")
        assertThat(CheckAnything.check("1600123456").risk.level).isEqualTo(RiskLevel.SAFE)
        assertThat(CheckAnything.check("+44 7700 900123").risk.level).isAtLeast(RiskLevel.MEDIUM)
    }

    @Test fun pastedScamMessage() {
        val r = CheckAnything.check("Dear SBI customer your YONO account will be blocked today. Update PAN at http://sbi-yono-kyc.top/upd immediately")
        assertThat(r.kind).isEqualTo(CheckKind.MESSAGE)
        assertThat(r.risk.level).isEqualTo(RiskLevel.CRITICAL)
        assertThat(r.risk.tactics.map { it.tactic }).containsAtLeast(ScamTactic.THREAT, ScamTactic.URGENCY)
        assertThat(r.facts.map { it.text }).contains("SBI's real helpline is 1800 1234")
    }

    @Test fun pastedFriendlyMessageIsSafe() =
        assertThat(CheckAnything.check("Are we still on for dinner tomorrow at 8?").risk.level).isAtMost(RiskLevel.LOW)
}

class ScamReportsTest {
    private val ist = TimeZone.getTimeZone("Asia/Kolkata")
    private val at = 1_797_000_000_000L // 2026-12-11 IST

    @Test fun trai1909Format() {
        val s = ScamReports.trai1909(com.altercall.ai.guard.ReportMedium.SMS, "VM-OFFERZ-P", at, "Flat 70% off!\nShop now", ist)
        assertThat(s).matches("Flat 70% off! Shop now, VM-OFFERZ-P, \\d{2}/\\d{2}/\\d{2}")
        assertThat(ScamReports.trai1909(ReportMedium.CALL, "+919876543210", at, null, ist)).startsWith("Unsolicited commercial call, +919876543210, ")
    }

    @Test fun chakshuCategoryAndSummary() {
        val tactics = TacticDetector.detect("CBI officer: arrest warrant, pay now", TextSource.SPEECH)
        assertThat(ScamReports.chakshuCategory(tactics, null)).startsWith("Impersonation as government official")
        assertThat(ScamReports.chakshuCategory(emptyList(), "Your KYC is pending")).startsWith("KYC update")
        val s = ScamReports.chakshuSummary(ReportMedium.SMS, "+919876543210", at, "Your KYC is pending", emptyList(), ist)
        assertThat(s).contains("Medium: SMS")
        assertThat(s).contains("Number / sender: +919876543210")
        assertThat(s).contains("Message: Your KYC is pending")
    }
}
