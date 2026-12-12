package com.altercall.ai.guard

/** What kind of sensitive text arrived during the call. */
enum class SensitiveKind { OTP, UPI_REQUEST, MONEY_SENT }

/** The call the phone is on (or just ended) when a text arrives. Built by the app from CallManager. */
data class CallContext(
    /** The call is still connected (active, on hold or dialling). */
    val onCall: Boolean,
    /** Milliseconds since the call ended; null while it is still on. */
    val endedAgoMs: Long?,
    /** A saved contact (or an allow rule). */
    val callerKnown: Boolean,
    val callerLabel: String,
    val callerNumber: String?,
    /** The user placed this call. */
    val outgoing: Boolean,
)

data class GuardDecision(
    val kind: SensitiveKind,
    val title: String,
    val advice: String,
    /** The text with the code(s) blanked out. */
    val maskedBody: String,
    val callerLabel: String,
    val callerNumber: String?,
    /** Still on the call (the warning offers "Hang up"). */
    val live: Boolean,
)

/**
 * OTP-on-call guard. The single most common Indian fraud ends with the victim reading an OTP to a caller, or
 * approving a UPI request while the caller talks them through it. When such a text arrives during a call with an
 * unknown number (or within [GRACE_MS] of one ending), Callion hides the code and shows a full-screen warning.
 *
 * Pure: the app passes the text and the call; this decides.
 */
object OtpGuard {
    /** The caller often rings back right after hanging up: keep guarding for 3 minutes. */
    const val GRACE_MS = 3 * 60_000L

    private val OTP_WORDS = Regex("""(?i)\b(otp|one[ -]time[ -]password|verification code|security code|passcode|auth(?:entication)? code|code|pin)\b|ओटीपी|कोड""")
    private val CODE = Regex("""(?<![\d₹.,])\d{4,8}(?![\d,]|\.\d)""")
    private val UPI_REQUEST = Regex("""(?i)\b(collect request|payment request|requested (?:rs|inr|₹)|has requested|approve|mandate|autopay|upi pin)\b""")
    private val MONEY_SENT = Regex("""(?i)\b(debited|sent rs|sent inr|paid rs|paid inr|transferred|withdrawn|spent)\b|डेबिट""")
    private val AMOUNT = Regex("""(?i)(₹|\brs\.?|\binr)\s?\d""")

    fun kind(body: String): SensitiveKind? {
        val t = body.lowercase()
        return when {
            codes(body).isNotEmpty() -> SensitiveKind.OTP
            UPI_REQUEST.containsMatchIn(t) && (t.contains("upi") || AMOUNT.containsMatchIn(t)) -> SensitiveKind.UPI_REQUEST
            MONEY_SENT.containsMatchIn(t) && AMOUNT.containsMatchIn(t) -> SensitiveKind.MONEY_SENT
            else -> null
        }
    }

    /** One-time codes in [body]: 4–8 digit numbers within a few words of "OTP", "code", "PIN"… (amounts excluded). */
    fun codes(body: String): List<String> {
        val words = OTP_WORDS.findAll(body).map { it.range }.toList()
        if (words.isEmpty()) return emptyList()
        return CODE.findAll(body).filter { m ->
            val near = words.any { w -> m.range.first - w.last in 0..40 || w.first - m.range.last in 0..30 }
            // "Rs 5000", "₹ 1234", "a/c XX1234" are not codes.
            val before = body.substring((m.range.first - 4).coerceAtLeast(0), m.range.first).lowercase()
            near && !before.contains("rs") && !before.contains("₹") && !before.contains("inr") && !before.trimEnd().endsWith("x") && !before.contains("*")
        }.map { it.value }.toList()
    }

    /** "Your OTP is 482913" → "Your OTP is ••••••". */
    fun mask(body: String): String {
        var out = body
        codes(body).distinct().forEach { c -> out = out.replace(c, "•".repeat(c.length)) }
        return out
    }

    fun decide(body: String, call: CallContext?, guardContacts: Boolean = false): GuardDecision? {
        call ?: return null
        val recent = call.onCall || (call.endedAgoMs != null && call.endedAgoMs in 0..GRACE_MS)
        if (!recent) return null
        if (call.callerKnown && !guardContacts) return null
        // You rang your bank's real helpline and its IVR texts you a code to verify you: that's expected.
        if (call.outgoing && VerifiedDirectory.isHelpline(call.callerNumber)) return null
        val k = kind(body) ?: return null
        val who = if (call.callerKnown) call.callerLabel else "an unknown number (${call.callerLabel})"
        val onOrJust = if (call.onCall) "You're on a call with $who." else "You were just on a call with $who."
        val (title, advice) = when (k) {
            SensitiveKind.OTP -> "Don't share this code" to
                "$onOrJust Banks, police, couriers and customer care never ask for an OTP on a call. " +
                "Whoever gets this code can take money from your account or take over your account."
            SensitiveKind.UPI_REQUEST -> "Don't approve this request" to
                "$onOrJust Approving a UPI request or entering your UPI PIN sends money out of your account. " +
                "You never need a PIN to receive money."
            SensitiveKind.MONEY_SENT -> "Money just left your account" to
                "$onOrJust If you didn't mean to pay, hang up and call 1930 now: money reported in the first hour can often be frozen."
        }
        return GuardDecision(k, title, advice, mask(body), call.callerLabel, call.callerNumber, live = call.onCall)
    }
}
