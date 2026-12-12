package com.altercall.ai.inbox

import com.altercall.ai.sms.SmsLabel
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
private fun at(y: Int, m: Int, d: Int, h: Int = 0, min: Int = 0): Long =
    Calendar.getInstance(IST).apply { clear(); set(y, m - 1, d, h, min, 0) }.timeInMillis

class MoneyParserTest {

    @Test fun hdfcUpiDebitToVpa() {
        val t = MoneyParser.parse("AD-HDFCBK-S", "Rs.500.00 debited from a/c **1234 on 10-12-26 to VPA swiggy@icici (UPI Ref No 434512345678). Not you? Call 18002586161/SMS BLOCK UPI to 7308080808")!!
        assertThat(t.direction).isEqualTo(MoneyDirection.DEBIT)
        assertThat(t.amount).isEqualTo(500.0)
        assertThat(t.account).isEqualTo("1234")
        assertThat(t.counterparty).isEqualTo("swiggy@icici")
        assertThat(t.mode).isEqualTo(PayMode.UPI)
        assertThat(t.institution).isEqualTo("HDFC Bank")
    }

    @Test fun hdfcSentToMerchant() {
        val t = MoneyParser.parse("VM-HDFCBK", "Sent Rs.250.00 From HDFC Bank A/C *1234 To SWIGGY On 10/12/26 Ref 434512345678 Not You? Call 18002586161")!!
        assertThat(t.direction).isEqualTo(MoneyDirection.DEBIT)
        assertThat(t.amount).isEqualTo(250.0)
        assertThat(t.counterparty).isEqualTo("Swiggy")
    }

    @Test fun sbiDebitWithoutCurrencySymbol() {
        val t = MoneyParser.parse("JD-SBIINB-S", "Dear UPI user A/C X1234 debited by 120.0 on date 10Dec26 trf to ZOMATO Refno 434512345678. If not u? call 1800111109. -SBI")!!
        assertThat(t.direction).isEqualTo(MoneyDirection.DEBIT)
        assertThat(t.amount).isEqualTo(120.0)
        assertThat(t.counterparty).isEqualTo("Zomato")
        assertThat(t.account).isEqualTo("1234")
    }

    @Test fun iciciDebitIsNotConfusedByMerchantCredited() {
        val t = MoneyParser.parse("AX-ICICIT-S", "ICICI Bank Acct XX123 debited for Rs 1,250.00 on 10-Dec-26; AMAZON PAY credited. UPI:434512345678. Call 18002662 for dispute.")!!
        assertThat(t.direction).isEqualTo(MoneyDirection.DEBIT)
        assertThat(t.amount).isEqualTo(1250.0)
        assertThat(t.counterparty).isEqualTo("Amazon PAY")
    }

    @Test fun cardSpendSkipsAvailableLimit() {
        val t = MoneyParser.parse("AX-ICICIB", "INR 2,499.00 spent using ICICI Bank Card XX4321 on 10-Dec-26 on AMAZON. Avl Limit: INR 1,20,000.00. If not you, call 18002662.")!!
        assertThat(t.amount).isEqualTo(2499.0)
        assertThat(t.mode).isEqualTo(PayMode.CARD)
        assertThat(t.account).isEqualTo("4321")
        assertThat(t.counterparty).isEqualTo("Amazon")
    }

    @Test fun salaryCreditWithBalance() {
        val t = MoneyParser.parse("BZ-KOTAKB-S", "Your a/c no. XXXXXXXX1234 is credited by Rs.85,000.00 on 01-12-26 by a/c linked to mobile 98XXXXXX00 (IMPS Ref no 434512345678). Avl Bal: Rs.1,02,345.67")!!
        assertThat(t.direction).isEqualTo(MoneyDirection.CREDIT)
        assertThat(t.amount).isEqualTo(85000.0)
        assertThat(t.balance).isEqualTo(102345.67)
        assertThat(t.mode).isEqualTo(PayMode.IMPS)
    }

    @Test fun axisP2aNameIsCounterparty() {
        val t = MoneyParser.parse("AD-AXISBK-S", "INR 1500.00 debited A/c no. XX1234 10-12-26, 10:15:22 UPI/P2A/434512345678/RAHUL KUMAR Not you? SMS BLOCKUPI Cust ID to 919951860002 Axis Bank")!!
        assertThat(t.counterparty).isEqualTo("Rahul Kumar")
        assertThat(t.amount).isEqualTo(1500.0)
    }

    @Test fun otpRequestFutureDebitAndLuresAreNotTransactions() {
        assertThat(MoneyParser.parse("AX-HDFCBK", "123456 is your OTP for a transaction of Rs 49,999 at PAYU. Do not share it with anyone.")).isNull()
        assertThat(MoneyParser.parse("AX-HDFCBK", "Rs 2,000 will be debited from your a/c XX1234 on 05-01-27 towards SIP.")).isNull()
        assertThat(MoneyParser.parse("AX-PAYTMB", "Rahul has requested money of Rs 5,000 from you on Paytm.")).isNull()
        assertThat(MoneyParser.parse("AX-PROMOS", "Rs 100 cashback credited to your wallet! Claim now before it expires.")).isNull()
        assertThat(MoneyParser.parse("AX-HDFCBK", "Your transaction of Rs 500 at SWIGGY has failed. Amount if debited will be refunded.")).isNull()
    }

    @Test fun personalTextAboutMoneyIsIgnored() {
        assertThat(MoneyParser.parse("+919820144120", "I paid Rs 500 for dinner, send me your half")).isNull()
    }
}

class DueParserTest {

    @Test fun creditCardDueWithYear() {
        val d = DueParser.parse("Your HDFC Bank Credit Card XX4321 statement: Total Amount Due Rs 12,340.50, Minimum Amount Due Rs 620, due date 15-12-2026.", at(2026, 12, 1), IST)!!
        assertThat(d.kind).isEqualTo(DueKind.CARD)
        assertThat(d.amount).isEqualTo(12340.50)
        assertThat(d.dueAt).isEqualTo(at(2026, 12, 15))
    }

    @Test fun billWithNamedDateAndNoYearPicksTheComingOne() {
        val d = DueParser.parse("Electricity bill of Rs 1,240 for CA 123456 is due on 5th Jan. Pay via the app.", at(2026, 12, 20), IST)!!
        assertThat(d.kind).isEqualTo(DueKind.BILL)
        assertThat(d.amount).isEqualTo(1240.0)
        assertThat(d.dueAt).isEqualTo(at(2027, 1, 5))
    }

    @Test fun emiAutoDebit() {
        val d = DueParser.parse("EMI of Rs 8,450 for loan XX9876 will be debited on 05-Jan-27. Keep sufficient balance.", at(2026, 12, 28), IST)!!
        assertThat(d.kind).isEqualTo(DueKind.AUTOPAY)
        assertThat(d.amount).isEqualTo(8450.0)
        assertThat(d.dueAt).isEqualTo(at(2027, 1, 5))
    }

    @Test fun amountWithPaiseIsNotADate() {
        val d = DueParser.parse("Recharge of Rs 5.12 done. Your plan expires on 20/12.", at(2026, 12, 10), IST)!!
        assertThat(d.kind).isEqualTo(DueKind.RECHARGE)
        assertThat(d.dueAt).isEqualTo(at(2026, 12, 20))
    }

    @Test fun paidBillsAreIgnored() {
        assertThat(DueParser.parse("Thank you for your payment of Rs 1,240 towards bill due on 05-01-2027.", at(2026, 12, 20), IST)).isNull()
        assertThat(DueParser.parse("See you at 8 tonight!", at(2026, 12, 20), IST)).isNull()
    }
}

class InboxCategorizerTest {
    @Test fun folders() {
        assertThat(InboxCategorizer.categorize("+919876543210", "Dinner at 8?", isContact = true, label = SmsLabel.CLEAN, userReplied = false))
            .isEqualTo(InboxCategory.PERSONAL)
        assertThat(InboxCategorizer.categorize("AX-HDFCBK-S", "123456 is your OTP for login. Do not share it with anyone.", false, SmsLabel.TRANSACTIONAL, false))
            .isEqualTo(InboxCategory.OTP)
        assertThat(InboxCategorizer.categorize("AD-HDFCBK-S", "Rs.500.00 debited from a/c **1234 on 10-12-26 to VPA swiggy@icici", false, SmsLabel.TRANSACTIONAL, false))
            .isEqualTo(InboxCategory.TRANSACTIONS)
        assertThat(InboxCategorizer.categorize("VM-BSESRJ", "Electricity bill of Rs 1,240 is due on 5th Jan.", false, SmsLabel.TRANSACTIONAL, false))
            .isEqualTo(InboxCategory.TRANSACTIONS)
        assertThat(InboxCategorizer.categorize("AX-DLVERY", "Your order #4512 is out for delivery today.", false, SmsLabel.TRANSACTIONAL, false))
            .isEqualTo(InboxCategory.UPDATES)
        assertThat(InboxCategorizer.categorize("JM-OFFERS-P", "Flat 60% OFF on everything! Shop now. T&C apply", false, SmsLabel.SPAM, false))
            .isEqualTo(InboxCategory.PROMOTIONS)
        assertThat(InboxCategorizer.categorize("+919830122110", "Your SBI account will be blocked today. Update KYC at http://sbi-kyc.top now", false, SmsLabel.SPAM, false))
            .isEqualTo(InboxCategory.SPAM)
        assertThat(InboxCategorizer.categorize("+919830122110", "Hi, is this Deep? I got your number from Priya", false, SmsLabel.CLEAN, false))
            .isEqualTo(InboxCategory.PERSONAL)
    }
}

class NudgeEngineTest {
    @Test fun billsDueSoonAndWaitingReplies() {
        val now = at(2026, 12, 14, 9)
        val dues = listOf(
            DueInThread("HDFCBK", "HDFC Bank", Due(DueKind.CARD, at(2026, 12, 15), 12340.5), at(2026, 12, 1)),
            DueInThread("BSESRJ", "BSES", Due(DueKind.BILL, at(2026, 12, 30), 1240.0), at(2026, 12, 10)), // too far
            DueInThread("JIOINF", "Jio", Due(DueKind.RECHARGE, at(2026, 12, 10)), at(2026, 12, 5)), // already past
        )
        val threads = listOf(
            NudgeThread("+919876543210", "Mom", personal = true, lastInbound = true, lastAt = at(2026, 12, 12, 20), lastBody = "Call me when free"),
            NudgeThread("+919811122233", "Priya", personal = true, lastInbound = true, lastAt = at(2026, 12, 14, 8), lastBody = "Too recent"),
            NudgeThread("AX-AMAZON", "AX-AMAZON", personal = false, lastInbound = true, lastAt = at(2026, 12, 12), lastBody = "Delivered"),
            NudgeThread("+919800000000", "Ravi", personal = true, lastInbound = false, lastAt = at(2026, 12, 11), lastBody = "I replied"),
        )
        val n = NudgeEngine.compute(now, threads, dues, IST)
        assertThat(n.map { it.kind }).containsExactly(NudgeKind.BILL_DUE, NudgeKind.REPLY).inOrder()
        assertThat(n[0].title).isEqualTo("Credit card bill ₹12,340.50 due tomorrow")
        assertThat(n[1].title).isEqualTo("Reply to Mom?")
        assertThat(n[1].detail).startsWith("Their text from 2 days ago")
    }

    @Test fun indianGrouping() {
        assertThat(NudgeEngine.rupees(124500.0)).isEqualTo("₹1,24,500")
        assertThat(NudgeEngine.rupees(999.0)).isEqualTo("₹999")
        assertThat(NudgeEngine.rupees(12340.5)).isEqualTo("₹12,340.50")
    }
}

class AutoReplyTest {
    private val driving = AutoReplyPresets.DRIVING // 18:00–19:00 weekdays, contacts only

    @Test fun windowAndDays() {
        assertThat(AutoReplyPolicy.isActive(driving, at(2026, 12, 14, 18, 30), IST)).isTrue() // Monday
        assertThat(AutoReplyPolicy.isActive(driving, at(2026, 12, 14, 19, 0), IST)).isFalse()
        assertThat(AutoReplyPolicy.isActive(driving, at(2026, 12, 13, 18, 30), IST)).isFalse() // Sunday
    }

    @Test fun overnightWindowBelongsToTheDayItStarted() {
        val weekdayNights = AutoReplyPresets.SLEEPING.copy(days = AutoReplyRule.WEEKDAYS) // 23:00–07:00
        assertThat(AutoReplyPolicy.isActive(weekdayNights, at(2026, 12, 18, 23, 30), IST)).isTrue() // Fri night
        assertThat(AutoReplyPolicy.isActive(weekdayNights, at(2026, 12, 19, 6, 0), IST)).isTrue() // Sat early = Fri's window
        assertThat(AutoReplyPolicy.isActive(weekdayNights, at(2026, 12, 20, 6, 0), IST)).isFalse() // Sun early = Sat's window
    }

    @Test fun whoGetsAReply() {
        val now = at(2026, 12, 14, 18, 30)
        fun ok(n: String, contact: Boolean = true, spam: Boolean = false, last: Long? = null, t: AutoReplyTrigger = AutoReplyTrigger.TEXT) =
            AutoReplyPolicy.shouldReply(driving, t, n, contact, spam, last, now)
        assertThat(ok("+919876543210")).isTrue()
        assertThat(ok("+919876543210", t = AutoReplyTrigger.MISSED_CALL)).isTrue()
        assertThat(ok("+919876543210", contact = false)).isFalse() // contacts only
        assertThat(ok("+919876543210", spam = true)).isFalse()
        assertThat(ok("AX-HDFCBK")).isFalse() // business sender
        assertThat(ok("112")).isFalse() // emergency / service number
        assertThat(ok("+919876543210", last = now - 10 * 60_000)).isFalse() // 30-minute gap
        assertThat(ok("+919876543210", last = now - 31 * 60_000)).isTrue()
        assertThat(AutoReplyPolicy.shouldReply(driving.copy(texts = false), AutoReplyTrigger.TEXT, "+919876543210", true, false, null, now)).isFalse()
    }

    @Test fun description() {
        assertThat(AutoReplyPolicy.describe(driving)).isEqualTo("6:00 PM – 7:00 PM · Weekdays")
        assertThat(AutoReplyPolicy.describe(AutoReplyPresets.SLEEPING)).isEqualTo("11:00 PM – 7:00 AM · Every day")
    }
}

class MoneyDedupeTest {
    private data class E(val at: Long, val sender: String, val txn: MoneyTxn)
    private fun debit(a: Double) = MoneyTxn(MoneyDirection.DEBIT, a, PayMode.UPI)

    @Test fun bankAndUpiAppNoticeOfOnePaymentCountOnce() {
        val list = listOf(E(0, "AX-HDFCBK-S", debit(250.0)), E(60_000, "VM-PHONPE-S", debit(250.0)))
        assertThat(MoneyDedupe.dedupe(list, { it.at }, { it.sender }, { it.txn })).hasSize(1)
    }

    @Test fun twoPaymentsFromTheSameBankAreBothKept() {
        val list = listOf(E(0, "AX-HDFCBK-S", debit(20.0)), E(120_000, "AX-HDFCBK-S", debit(20.0)))
        assertThat(MoneyDedupe.dedupe(list, { it.at }, { it.sender }, { it.txn })).hasSize(2)
    }

    @Test fun samePaymentAmountHoursApartIsKept() {
        val list = listOf(E(0, "AX-HDFCBK-S", debit(250.0)), E(3 * 3_600_000L, "VM-PHONPE-S", debit(250.0)))
        assertThat(MoneyDedupe.dedupe(list, { it.at }, { it.sender }, { it.txn })).hasSize(2)
    }

    @Test fun creditAndDebitOfSameAmountAreDifferent() {
        val list = listOf(E(0, "AX-HDFCBK-S", debit(500.0)), E(1_000, "JD-SBIINB-S", MoneyTxn(MoneyDirection.CREDIT, 500.0, PayMode.UPI)))
        assertThat(MoneyDedupe.dedupe(list, { it.at }, { it.sender }, { it.txn })).hasSize(2)
    }
}

class PayeeNameTest {
    @Test fun upiIdsReadAsNames() {
        assertThat(MoneyParser.displayName("swiggy@icici")).isEqualTo("Swiggy")
        assertThat(MoneyParser.displayName("rahul.kumar@okaxis")).isEqualTo("Rahul Kumar")
    }

    @Test fun phoneNumberAndCodeHandlesStayAsTheyAre() {
        assertThat(MoneyParser.displayName("9876543210@ybl")).isEqualTo("9876543210@ybl")
        assertThat(MoneyParser.displayName("paytmqr2810050501011x9z@paytm")).isEqualTo("paytmqr2810050501011x9z@paytm")
    }

    @Test fun namesWithoutAnAtSignAreUntouched() {
        assertThat(MoneyParser.displayName("Amazon PAY")).isEqualTo("Amazon PAY")
    }
}
