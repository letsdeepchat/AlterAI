package com.altercall.domain

/**
 * Offline E.164 normaliser. Deliberately dependency-free (no libphonenumber, ~5 MB of
 * metadata) — we only need a canonical key for exact-match lookups and prefix rules,
 * not full validation/formatting.
 *
 * Rules:
 *  - strips everything except digits and a leading '+'
 *  - "00" international prefix -> '+'
 *  - national numbers (leading trunk '0' or bare NSN) get the device's default country code
 *  - returns null for empty / non-dialable / service codes (e.g. "*123#")
 */
object E164Normalizer {

    /** Country calling codes that use a leading trunk '0' for national dialling. */
    private val TRUNK_ZERO_CC = setOf(
        "44", "91", "49", "33", "39", "61", "81", "86", "92", "880", "234", "62", "63", "27", "90",
    )

    fun normalize(raw: String?, defaultCountryCode: String): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.contains('*') || trimmed.contains('#')) return null
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) return null
        val cc = defaultCountryCode.trimStart('+').filter { it.isDigit() }

        val e164 = when {
            hasPlus -> "+$digits"
            digits.startsWith("00") -> "+" + digits.removePrefix("00")
            // NANP: 11 digits starting with 1 is already country-qualified
            cc == "1" && digits.length == 11 && digits.startsWith("1") -> "+$digits"
            digits.startsWith("0") && cc in TRUNK_ZERO_CC -> "+$cc" + digits.removePrefix("0")
            // Already contains the CC without '+' (e.g. "919876543210")
            digits.startsWith(cc) && digits.length > 10 + cc.length - 1 && digits.length <= 15 -> "+$digits"
            else -> "+$cc$digits"
        }
        val body = e164.removePrefix("+")
        // E.164 max 15 digits; anything shorter than 7 is a short code — keep as-is but flagged by caller
        return if (body.length in 3..15) e164 else null
    }

    /** True for short codes / service numbers (e.g. 5-6 digit SMS/IVR shortcodes). */
    fun isShortCode(e164: String): Boolean = e164.removePrefix("+").length < 8
}
