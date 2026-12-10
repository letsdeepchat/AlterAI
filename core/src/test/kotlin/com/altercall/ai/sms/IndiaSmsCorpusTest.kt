package com.altercall.ai.sms

import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/**
 * Indian SMS as they arrive on a real phone (sender ID / number + body), with the tab each must
 * land in. Spam = Spam tab. Non-spam = CLEAN or TRANSACTIONAL (bank / UPI / OTP / delivery alerts
 * must stay out of Spam). Before 1.0.3 the promotional and lure messages below were all filed as
 * Non-spam: registered sender IDs were treated as trusted, "credited" made a ₹100 lure look like a
 * bank alert, and DLT "-P" (promotional) headers weren't recognised.
 */
class IndiaSmsCorpusTest {
    private val c = SmsSpamClassifier()
    private fun label(sender: String, body: String, s: Sensitivity = Sensitivity.BALANCED) =
        c.classify(SmsSignals(sender, body, isContact = false), s)

    private val spam = listOf(
        // Promotional (DLT "-P" headers and classic marketing copy)
        "AD-MYNTRA-P" to "Flat 50-80% OFF on top brands! Hurry, sale ends tonight. Shop now: myntr.it/aB3xY T&C",
        "VM-FLPKRT-P" to "Big Billion Days are LIVE! Get up to 80% off on mobiles. Shop now https://fkrt.co/xyz",
        "JM-JIOINF-P" to "Recharge with Rs 299 & get unlimited 5G data + Disney+ Hotstar FREE. Recharge now: https://www.jio.com/r/abc",
        "VM-AIRTEL-P" to "Dear customer, your pack expires today. Recharge with Rs 349 and get 2GB/day. Click i.airtel.in/recharge",
        "BZ-LOANZP-P" to "Pre-approved personal loan of Rs 5,00,000 at 10.5% p.a. Instant disbursal, no documents. Apply now: bit.ly/3loanx",
        "AX-DREAM1-P" to "IPL is here! Deposit Rs 100 and get Rs 500 bonus. Play now dream11.com",
        "TM-BIGBZR" to "MEGA SALE! Buy 1 Get 1 FREE on all apparel this weekend at your nearest store. Hurry! To unsubscribe SMS STOP to 1909",
        "AD-HDFCBK" to "Get a pre-approved personal loan up to Rs 10 lakh at attractive rates. Apply now: hdfcbk.io/xyz",
        "VK-CROMA" to "Exclusive offer: Flat Rs 5,000 off on the new iPhone at Croma. Use code CROMA5K. Valid till Sunday. T&C apply",
        // ₹100 / PhonePe-style lures and other scams
        "+918822113344" to "Dear customer, ₹100 cashback has been credited to your PhonePe wallet. Claim now before it expires: http://phonpe-cashback.in/claim",
        "VK-PAYTMB" to "You have received ₹100 from PhonePe. Enter your UPI PIN to receive the money in your account.",
        "+919988776655" to "Congratulations! You won ₹100 Google Pay reward. Scratch card expiring today, redeem: gpay-rewards.top/r",
        "+917003456789" to "Congratulations! You have won Rs.25,00,000 in KBC lottery. To claim contact on WhatsApp 98xxxxxx",
        "+919123456780" to "Your SBI account will be blocked today. Update your PAN/KYC immediately: http://sbi-kyc-update.xyz",
        "+916290000000" to "Dear Consumer, your electricity power will be disconnected tonight at 9:30 pm because your previous month bill was not updated. Please immediately contact our electricity officer 9876543210",
        "+917878787878" to "Part time job offer: Earn Rs 3000-8000 daily from home by liking YouTube videos. Contact on Telegram @jobhr",
        "+918000123456" to "Get your free gift card worth Rs 500. Click the link to claim: tinyurl.com/gft500",
        "+919090909090" to "Income tax refund of Rs 15,490 approved. Verify your account to receive it: http://incometax-refund.xyz/verify",
        "+918989898989" to "Dear user, a collect request of Rs 2,000 is pending. Approve the request to receive your refund in your account.",
        "+917777000111" to "Your parcel is held at customs. Pay Rs 49 clearance fee now: http://indiapost-track.icu/pay",
    )

    private val notSpam = listOf(
        "AD-HDFCBK" to "Rs.1,200.00 debited from a/c **1234 on 09-12-24 to VPA zomato@hdfcbank (UPI Ref No 434512345678). Not you? Call 18002586161 to report",
        "JD-SBIUPI-S" to "Dear UPI user A/C X1234 debited by 250.0 on date 09Dec24 trf to SWIGGY Refno 434567891234. If not u? call 1800111109. -SBI",
        "VM-PHONPE-S" to "₹100 received from Rahul Sharma on PhonePe. Ref no 434512345678. Check balance in the app.",
        "VM-PHONPE" to "Received ₹100 from Rahul Sharma in your bank a/c XX1234. UPI Ref 434512345678 - PhonePe",
        "AX-ICICIT-T" to "123456 is the OTP for transaction of INR 2,499.00 on your ICICI Bank Credit Card XX4321 at AMAZON. OTP valid for 10 mins. Do not share with anyone.",
        "BP-AMAZON" to "Your package with boAt Airdopes has been delivered. Track: amzn.in/d/abc",
        "AX-AMAZON" to "Refund of Rs 499 for your order #402-118 has been processed. It will be credited to your account in 3-5 days.",
        "VK-SWIGGY-S" to "Your order #12345 from Domino's is out for delivery. Track: swig.gy/t/abc",
        "AD-KOTAKB" to "INR 15,000.00 credited to your A/c XX9876 on 09-Dec-24 by NEFT from ACME PVT LTD. Avl Bal: INR 52,340.12 -Kotak Bank",
        "JM-JIOPAY-S" to "Recharge of Rs 299 successful for Jio number 98XXXXXX10. Plan valid till 08-Jan-25.",
        "VM-AIRTEL-S" to "Your Airtel bill of Rs 499 is due on 12-Dec. Pay using the Airtel Thanks app to avoid late fee.",
        "AD-NETFLX" to "Your Netflix verification code is 482913",
        "VM-CBDTIN-G" to "Your ITR for AY 2024-25 has been processed. Refund of Rs 4,520 will be credited to your bank account. -Income Tax Dept",
        "AD-HDFCBK" to "Your HDFC Bank Credit Card XX4321 is blocked after 3 incorrect PIN attempts. Call 18002026161 for help.",
        "+919812345678" to "Hi, this is Ankit from college. Saved your number from the group. Are you coming tomorrow?",
        "+919900112233" to "Sir, I'll reach your office by 5 pm for the delivery of documents.",
        "+919811223344" to "Bro send me ₹500 urgently, will return tomorrow",
    )

    @Test fun `promotional and lure messages land in Spam`() {
        for ((sender, body) in spam) {
            val v = label(sender, body)
            assertWithMessage("$sender: $body\n→ ${v.label} ${"%.2f".format(v.score)} ${v.reasons}").that(v.label).isEqualTo(SmsLabel.SPAM)
        }
    }

    @Test fun `bank, UPI, OTP, delivery and personal messages stay out of Spam in every mode`() {
        for (s in Sensitivity.entries) for ((sender, body) in notSpam) {
            val v = label(sender, body, s)
            assertWithMessage("$s $sender: $body\n→ ${v.label} ${"%.2f".format(v.score)} ${v.reasons}").that(v.label).isNotEqualTo(SmsLabel.SPAM)
        }
    }

    @Test fun `bank and UPI alerts are labelled Bank · OTP`() {
        for ((sender, body) in notSpam.filter { it.first.any(Char::isLetter) }.filterNot { it.second.startsWith("Your Airtel bill") || it.second.startsWith("Recharge of") }) {
            val v = label(sender, body)
            assertWithMessage("$sender: $body\n→ ${v.label} ${v.reasons}").that(v.label).isEqualTo(SmsLabel.TRANSACTIONAL)
        }
    }

    @Test fun `DLT headers are parsed`() {
        assertWithMessage("P").that(SmsSpamClassifier.dltCategory("AD-MYNTRA-P")).isEqualTo(DltCategory.PROMOTIONAL)
        assertWithMessage("S").that(SmsSpamClassifier.dltCategory("jd-sbiupi-s")).isEqualTo(DltCategory.SERVICE)
        assertWithMessage("T").that(SmsSpamClassifier.dltCategory("AX-ICICIT-T")).isEqualTo(DltCategory.TRANSACTIONAL)
        assertWithMessage("G").that(SmsSpamClassifier.dltCategory("VM-CBDTIN-G")).isEqualTo(DltCategory.GOVERNMENT)
        assertWithMessage("no suffix").that(SmsSpamClassifier.dltCategory("VM-HDFCBK")).isEqualTo(DltCategory.UNSPECIFIED)
        assertWithMessage("not DLT").that(SmsSpamClassifier.dltCategory("+919876543210")).isNull()
        assertWithMessage("not DLT").that(SmsSpamClassifier.dltCategory("HDFCBK")).isNull()
    }
}
