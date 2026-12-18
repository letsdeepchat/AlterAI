package com.altercall.domain

/**
 * A comparable key for one phone number, so "+91 98765 43210", "098765 43210" and "9876543210" are the same person.
 *
 * The key is the E.164 form when [E164Normalizer] can produce one, else "#" plus the last 10 digits (a number with a
 * '*' or '#' in it, or a stray format). [same] also treats two numbers as one when their last 10 digits match, which
 * covers a contact saved without a country code on a phone whose SIM country differs from the number's.
 */
object PhoneKey {
    private const val SUBSCRIBER_DIGITS = 10

    fun of(raw: String?, countryCode: String): String? {
        if (raw.isNullOrBlank()) return null
        E164Normalizer.normalize(raw, countryCode)?.let { return it }
        val digits = raw.filter(Char::isDigit)
        return if (digits.length >= 3) "#" + digits.takeLast(SUBSCRIBER_DIGITS) else null
    }

    /** The last ten digits, or every digit for a shorter number. Used as a looser second match. */
    fun tail(raw: String?): String = raw.orEmpty().filter(Char::isDigit).takeLast(SUBSCRIBER_DIGITS)

    fun same(a: String?, b: String?, countryCode: String): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val ka = of(a, countryCode)
        if (ka != null && ka == of(b, countryCode)) return true
        val ta = tail(a)
        return ta.length == SUBSCRIBER_DIGITS && ta == tail(b)
    }
}
