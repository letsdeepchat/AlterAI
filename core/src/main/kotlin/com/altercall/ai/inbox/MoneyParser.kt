package com.altercall.ai.inbox

import com.altercall.ai.guard.OtpGuard
import com.altercall.ai.guard.SensitiveKind
import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.ai.sms.SenderKind
import com.altercall.ai.sms.SmsSpamClassifier

enum class MoneyDirection { DEBIT, CREDIT }
enum class PayMode(val label: String) { UPI("UPI"), CARD("Card"), ATM("ATM"), NEFT("NEFT"), IMPS("IMPS"), RTGS("RTGS"), WALLET("Wallet"), BANK("Bank") }

/** One money movement read from a bank, card, UPI or wallet text. Amounts are in rupees (paise as decimals). */
data class MoneyTxn(
    val direction: MoneyDirection,
    val amount: Double,
    val mode: PayMode,
    /** Last digits of the account or card, e.g. "1234". */
    val account: String? = null,
    /** Who the money went to or came from: a merchant, a person or a UPI ID. */
    val counterparty: String? = null,
    val balance: Double? = null,
    /** The bank or app, from the sender ID or the text. */
    val institution: String? = null,
)

/**
 * Reads debits and credits from Indian bank, card, UPI and wallet SMS. Pure and offline.
 *
 * Deliberately conservative: an OTP, a payment *request*, a future debit ("will be debited"), a bill
 * reminder or a "cashback credited, claim now" lure is not a transaction and returns null.
 */
object MoneyParser {

    fun parse(sender: String, body: String): MoneyTxn? {
        // Banks, cards, UPI apps and wallets text from registered headers; a friend's "I paid Rs 500" isn't a transaction.
        val kind = SmsSpamClassifier.senderKind(sender, false)
        if (kind != SenderKind.ALPHANUMERIC && kind != SenderKind.SHORT_CODE) return null
        val text = body.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        val lower = text.lowercase()
        if (OtpGuard.kind(text) == SensitiveKind.OTP || OtpGuard.kind(text) == SensitiveKind.UPI_REQUEST) return null
        if (NOT_A_TXN.any { lower.contains(it) }) return null
        val direction = direction(lower) ?: return null
        val amount = amount(text, lower) ?: return null
        if (amount <= 0.0 || amount > 1e9) return null
        return MoneyTxn(
            direction = direction,
            amount = amount,
            mode = mode(lower),
            account = ACCOUNT.find(text)?.groupValues?.get(1)?.takeLast(4),
            counterparty = counterparty(text, direction)?.let(::tidyName),
            balance = BALANCE.find(text)?.groupValues?.get(1)?.let(::money),
            institution = institution(sender, text),
        )
    }

    /** The earliest strong cue wins: "Acct debited for Rs 1,250; AMAZON PAY credited" is a debit. */
    private fun direction(lower: String): MoneyDirection? {
        val firstDebit = DEBIT.mapNotNull { c -> Regex(c).find(lower)?.range?.first }.minOrNull()
        val firstCredit = CREDIT.mapNotNull { c -> Regex(c).find(lower)?.range?.first }.minOrNull()
        return when {
            firstDebit == null && firstCredit == null -> null
            firstCredit == null -> MoneyDirection.DEBIT
            firstDebit == null -> MoneyDirection.CREDIT
            firstDebit <= firstCredit -> MoneyDirection.DEBIT
            else -> MoneyDirection.CREDIT
        }
    }

    private fun amount(text: String, lower: String): Double? {
        val skip = BALANCE_OR_LIMIT.findAll(lower).map { it.range.last }.toList()
        CURRENCY_AMOUNT.findAll(text).forEach { m ->
            // An amount right after "Avl Bal" / "Limit" is a balance, not the transaction.
            if (skip.none { e -> m.range.first in e..(e + 14) }) return money(m.groupValues[1])
        }
        return BARE_AMOUNT.find(lower)?.groupValues?.get(2)?.let(::money)
    }

    private fun mode(lower: String) = when {
        "upi" in lower || "vpa" in lower || UPI_ID.containsMatchIn(lower) -> PayMode.UPI
        "atm" in lower || "withdrawn" in lower || "cash withdrawal" in lower -> PayMode.ATM
        "card" in lower || " spent " in " $lower" -> PayMode.CARD
        "neft" in lower -> PayMode.NEFT
        "imps" in lower -> PayMode.IMPS
        "rtgs" in lower -> PayMode.RTGS
        "wallet" in lower || "paytm balance" in lower || "amazon pay balance" in lower -> PayMode.WALLET
        else -> PayMode.BANK
    }

    private fun counterparty(text: String, dir: MoneyDirection): String? {
        P2X.find(text)?.let { return it.groupValues[1] }
        UPI_ID.find(text)?.let { m ->
            // "by a/c linked to VPA rahul@okaxis" / "to VPA swiggy@icici": the UPI ID is the other side.
            return m.value
        }
        ICICI_CREDITED.find(text)?.let { return it.groupValues[1] }
        if (dir == MoneyDirection.DEBIT) {
            DEBIT_TO.find(text)?.let { return it.groupValues[1] }
            CARD_AT.find(text)?.let { return it.groupValues[1] }
        } else {
            CREDIT_FROM.find(text)?.let { return it.groupValues[1] }
        }
        return null
    }

    private fun institution(sender: String, text: String): String? =
        VerifiedDirectory.senderFor(sender)?.name
            ?: VerifiedDirectory.claimedOrg(text)?.name
            ?: Regex("""-\s?([A-Z][A-Za-z]{2,12})\s*$""").find(text.trim())?.groupValues?.get(1)?.takeIf { it.length <= 12 }

    private fun tidyName(raw: String): String? {
        val t = raw.trim().trim('.', ',', ';', ':', '-', '(', ')').replace(Regex("\\s+"), " ")
        if (t.length < 2 || t.all { it.isDigit() } || t.lowercase() in STOP_NAMES) return null
        return if ('@' in t) t.lowercase() else t.split(' ').joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isUpperCase() }) w else w.lowercase().replaceFirstChar { it.titlecase() }
        }.take(40)
    }

    fun money(s: String): Double? = s.replace(",", "").trimEnd('.').toDoubleOrNull()

    /**
     * A readable payee for lists: "swiggy@icici" → "Swiggy", "rahul.kumar@okaxis" → "Rahul Kumar". A UPI ID whose
     * handle is a phone number or a code stays as it is, because that is the only name there is.
     */
    fun displayName(counterparty: String): String {
        val at = counterparty.indexOf('@')
        if (at <= 0) return counterparty
        val handle = counterparty.substring(0, at)
        val words = handle.split('.', '_', '-').filter { it.isNotBlank() }
        if (words.isEmpty() || words.any { w -> w.count { it.isDigit() } > 2 } || words.any { it.length > 20 }) return counterparty
        return words.joinToString(" ") { w -> w.filter { it.isLetter() }.lowercase().replaceFirstChar { it.titlecase() } }.ifBlank { counterparty }
    }

    private val NOT_A_TXN = listOf(
        "will be debited", "to be debited", "would be debited", "will be credited", "is due", "due on", "due date", "payment due",
        "minimum amount due", "min amt due", "total amt due", "requested money", "request money", "has requested", "collect request",
        "claim", "redeem", "you have won", "you've won", "pre-approved", "eligible for", "apply now", "statement is",
        "is generated", "declined", "has failed", "failed", "unsuccessful", "reversed", "reversal",
    )
    private val DEBIT = listOf(
        "\\bdebited\\b", "\\bspent\\b", "^sent\\b", "\\bsent rs", "\\bsent inr", "\\bsent ₹", "\\bpaid\\b", "\\bwithdrawn\\b",
        "\\bpurchase\\b", "\\btransferred to\\b", "\\bdr\\b", "\\bdebit of\\b",
    )
    private val CREDIT = listOf(
        "\\bcredited\\b", "\\breceived\\b", "\\bdeposited\\b", "\\brefund of\\b", "\\brefunded\\b", "\\bcr\\b", "\\bcredit of\\b",
    )
    private val CURRENCY_AMOUNT = Regex("""(?i)(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""")
    private val BARE_AMOUNT = Regex("""(debited|credited|debit of|credit of) (?:by |for |with )?([0-9][0-9,]*(?:\.\d{1,2})?)""")
    private val BALANCE_OR_LIMIT = Regex("""(avl\.? ?bal(?:ance)?|available balance|avail(?:able)? bal|\bbal(?:ance)?\b|avl\.? ?limit|available limit|credit limit)\s*(?:is|:|-)?""")
    private val BALANCE = Regex("""(?i)(?:avl\.? ?bal(?:ance)?|available balance|avail(?:able)? bal|\bbal(?:ance)?)\s*(?:is|:|-)?\s*(?:rs\.?|inr|₹)?\s*([0-9][0-9,]*(?:\.\d{1,2})?)""")
    private val ACCOUNT = Regex("""(?i)(?:a/c|\bac\b|acct|account|card)\s*(?:no\.?|number|ending(?: with)?)?\s*[:\-]?\s*[x*X]*\s*(\d{3,6})\b""")
    private val UPI_ID = Regex("""(?i)\b[a-z0-9][a-z0-9._\-]{1,40}@[a-z]{2,15}\b""")
    private val P2X = Regex("""UPI/P2[AM]/\d+/([A-Za-z][A-Za-z .]{1,30}?)(?=\s+(?:Not|Avl|Ref|UPI)\b|[/.;,]|$)""")
    private val ICICI_CREDITED = Regex(""";\s*([A-Z][A-Z0-9 &.'-]{1,30}?)\s+credited""")
    private val DEBIT_TO = Regex("""(?i)(?:trf to|transferred to|paid to|sent to|to)\s+(?!a/c|ac\b|your|vpa|mobile|account)([A-Za-z][A-Za-z0-9 &.'-]{1,30}?)(?=\s+(?:on|ref|refno|upi|avl|via|from|using|at|not|info)\b|[.;,(]|$)""")
    private val CARD_AT = Regex("""(?i)(?:\bat|\bon)\s+([A-Z][A-Z0-9 &.'*-]{1,30}?)(?=\s*(?:\.|,|;|$|avl|on\s+\d))""")
    private val CREDIT_FROM = Regex("""(?i)\b(?:from|by)\s+(?!a/c|ac\b|your|vpa|mobile|account|neft|imps|rtgs|upi|cash)([A-Za-z][A-Za-z .'-]{1,30}?)(?=\s+(?:on|ref|refno|upi|via|in|to|avl|not|info)\b|[.;,(]|$)""")
    private val STOP_NAMES = setOf("your", "you", "a/c", "ac", "account", "bank", "on", "ref", "upi", "the", "date", "linked")
}

/**
 * One payment often produces two texts: the bank's debit alert and the UPI app's "paid" note. Two entries with the
 * same direction and amount, from different senders, within [windowMs] are the same payment; the first one (by time)
 * is kept. Two from the same sender are two payments (two ₹20 teas are real).
 */
object MoneyDedupe {
    const val WINDOW_MS = 10 * 60_000L

    fun <T> dedupe(items: List<T>, at: (T) -> Long, sender: (T) -> String, txn: (T) -> MoneyTxn, windowMs: Long = WINDOW_MS): List<T> {
        val kept = ArrayList<T>(items.size)
        for (item in items.sortedBy(at)) {
            val t = txn(item)
            val dup = kept.asReversed().asSequence()
                .takeWhile { at(item) - at(it) <= windowMs }
                .any { k -> sender(k) != sender(item) && txn(k).direction == t.direction && kotlin.math.abs(txn(k).amount - t.amount) < 0.005 }
            if (!dup) kept += item
        }
        return kept
    }
}
