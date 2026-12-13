package com.altercall.ai.sms

import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * 1.3.0: the scam scripts Indian phones actually get in 2025-26 (e-challan APKs, TRAI and DoT
 * "disconnection", digital arrest, screen-sharing apps, India Post address, reward points, stock
 * tips groups, review jobs, loan apps, 5G SIM upgrade) in English, Hinglish and Hindi, next to the
 * real alerts and awareness messages that share their words.
 */
class IndiaScamPatternsTest {
    private val c = SmsSpamClassifier()
    private fun v(sender: String, body: String, s: Sensitivity = Sensitivity.BALANCED) =
        c.classify(SmsSignals(sender, body, isContact = false), s)

    private val scams = listOf(
        "+919812233445" to "Dear vehicle owner, your vehicle has an unpaid e-challan of Rs 500. Download the RTO Traffic Challan app to pay: https://bit.ly/rto-challan",
        "+917012345678" to "Traffic violation detected for your vehicle MH12AB1234. Fine Rs 1000. Pay within 24 hrs or face court action: echallan-parivahan.in/pay",
        "+919234567890" to "RTO Traffic Challan.apk - your challan is pending, install the file to see the photo of your vehicle",
        "+918877665544" to "Dear SBI user, your YONO reward points worth Rs 7,250 expire today. Install SBI Rewards.apk to redeem: http://sbi-rwd.in/app.apk",
        "+919001122334" to "TRAI: Your mobile number will be blocked within 2 hours due to illegal activity. Call 9876543210 to avoid disconnection.",
        "+918765432109" to "This is from Department of Telecommunications. All your numbers will be deactivated today. Call our officer immediately on 9123456789",
        "+917890123456" to "Mumbai Police Cyber Crime: a FedEx parcel in your name with drugs and fake passports was seized. Join the video call now on Skype or face digital arrest.",
        "+919345678901" to "Your Indian Oil LPG gas connection KYC is pending and will be blocked tonight. Update now: http://lpg-kyc.online",
        "+916789012345" to "Dear customer, to stop your card from being blocked, install AnyDesk from Play Store and share the 9-digit code with our executive.",
        "+918123498765" to "India Post: your package is on hold due to incomplete address. Update within 12 hours: https://indiapost.gov-in-track.top/u",
        "+917654321098" to "Join our VIP stock market WhatsApp group for daily intraday tips. Guaranteed 300% profit with SEBI-registered experts. chat.whatsapp.com/AbCdEf",
        "+919876012345" to "Earn ₹5,000 daily: give 5-star Google Maps reviews to hotels. Simple task, salary paid same day. Message HR on WhatsApp wa.me/919812345678",
        "+918090807060" to "Loan approved without CIBIL check! Get ₹50,000 in 5 minutes, no documents. Download app: loanfast.site/app",
        "+919191919191" to "Upgrade your SIM to 5G for free. Reply with the code sent to your number or click https://jio5g-upgrade.top",
        "+919812312312" to "Aapka SBI khata aaj band ho jayega. Turant KYC update karein: http://sbi-kyc.vip",
        "+919812398765" to "प्रिय ग्राहक, आपका बिजली कनेक्शन आज रात 9:30 बजे कट जाएगा। तुरंत बिजली अधिकारी से संपर्क करें 9876543210",
        "+919800098000" to "बधाई हो! आपने ₹25,00,000 की लॉटरी जीती है। इनाम पाने के लिए लिंक पर क्लिक करें bit.ly/inaam",
        "+919700097000" to "Mubarak ho! Aapne KBC me 25 lakh ka inaam jeeta hai. Claim karne ke liye WhatsApp karein 9876543210",
        "+919600096000" to "HDFC credit card reward points of 4,950 are expiring today. Redeem now at hdfc-rewardz.in to get cash",
        "+919500095000" to "Your electricity bill payment is not updated. Power supply will be cut tonight. Download the app to pay: https://bit.ly/ebill-pay",
        "VM-RTOINF" to "Your vehicle challan of Rs 2,000 is pending. Download mParivahan.apk from this link to pay: http://rto-pay.in/m.apk",
    )

    private val notScams = listOf(
        "VM-PARIVN-G" to "e-Challan No. MH12345678 for Rs 500 issued to vehicle MH12AB1234. Pay at https://echallan.parivahan.gov.in",
        "AD-TRAIND-G" to "TRAI never calls or sends SMS to disconnect your number. Beware of fraud calls. Report at sancharsaathi.gov.in",
        "VM-SBIBNK-S" to "SBI never asks you to install AnyDesk, TeamViewer or any screen sharing app. Beware of fraudsters. Report cyber fraud on 1930.",
        "AX-INDPST-S" to "Your Speed Post article EU123456789IN is out for delivery today. Track at indiapost.gov.in",
        "JD-BESCOM-S" to "Dear consumer, power supply in your area will be interrupted on 14-Dec from 10:00 to 14:00 due to maintenance. -BESCOM",
        "VM-ZERODH-S" to "Your order to buy 10 shares of INFY was executed at Rs 1,850. -Zerodha",
        "+919812345670" to "Bhai, kal 9:30 baje power cut hai society me, pump band rahega",
        "+919812345672" to "Aaj ka match dekhne aa raha hai? 7 baje tak aa jana",
        "+919812345673" to "Papa, gas booking ho gayi, cylinder kal aayega",
        "+919812345674" to "मम्मी, मैं 6 बजे तक घर पहुँच जाऊँगा। खाना मत बनाना",
        "+919812345675" to "Forwarding: Police say never join a video call with anyone claiming digital arrest. Call 1930 if it happens.",
        "VM-HDFCBK-S" to "You have 4,950 reward points on your HDFC Bank Credit Card XX4321. Redeem on the HDFC Bank app or hdfcbank.com",
    )

    @Test fun `current Indian scam scripts land in Spam`() {
        val missed = scams.map { (sender, body) -> Triple(sender, body, v(sender, body)) }.filter { it.third.label != SmsLabel.SPAM }
            .map { (sender, body, r) -> "$sender: $body\n→ ${r.label} ${"%.2f".format(r.score)} ${r.reasons}" }
        assertWithMessage(missed.joinToString("\n\n")).that(missed).isEmpty()
    }

    @Test fun `real alerts, awareness texts and family chat in Hindi stay out of Spam in every mode`() {
        val wrong = listOf(Sensitivity.BALANCED, Sensitivity.STRICT).flatMap { s -> notScams.map { (sender, body) -> Triple(s, "$sender: $body", v(sender, body, s)) } }
            .filter { it.third.label == SmsLabel.SPAM }
            .map { (s, msg, r) -> "$s $msg\n→ ${r.label} ${"%.2f".format(r.score)} ${r.reasons}" }
        assertWithMessage(wrong.joinToString("\n\n")).that(wrong).isEmpty()
    }

    @Test fun `the top reason names the scam`() {
        assertThat(v(scams[2].first, scams[2].second).topReason).contains(".apk")
        assertThat(v(scams[4].first, scams[4].second).topReason).contains("TRAI")
        assertThat(v(scams[6].first, scams[6].second).topReason).contains("arrest")
        assertThat(v(scams[8].first, scams[8].second).topReason).contains("screen-sharing")
    }
}
