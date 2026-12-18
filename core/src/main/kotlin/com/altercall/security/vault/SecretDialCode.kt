package com.altercall.security.vault

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The private vault's dialer code (1.4.0): typed into Callion's own keypad, for example `#2580#` or `##2580##`, it
 * opens the vault instead of placing a call.
 *
 * Only a keyed hash of the code is stored: HMAC-SHA256 over a random per-code salt and the code, keyed by a random
 * secret that is itself sealed by the Android Keystore master key (see the app's VaultSecretStore). A copy of the
 * app's files is useless for guessing the code without this phone's secure hardware.
 *
 * What is never touched:
 *  - Emergency numbers. They have no '#', so they never have the code's shape, and [isCandidate] also refuses them.
 *  - Carrier USSD / MMI codes (`*#06#`, `*123#`, `#31#`, `##002#`, `*#*#4636#*#*`): a code must be one or two '#',
 *    4 to 12 digits, then the same number of '#'. No 3GPP TS 22.030 procedure has that shape, and anything that is
 *    not exactly the saved code goes to the carrier as before.
 */
object SecretDialCode {
    const val MIN_DIGITS = 4
    const val MAX_DIGITS = 12
    private const val HMAC = "HmacSHA256"
    private val DOMAIN = "callion/vault-dial-code/v1".toByteArray(Charsets.UTF_8)
    private val SHAPE = Regex("^(#{1,2})([0-9]{$MIN_DIGITS,$MAX_DIGITS})(#{1,2})$")

    enum class Problem { SHAPE, TOO_SHORT, TOO_LONG, EMERGENCY, CARRIER_CODE, MISMATCH }

    /** The code for what the user typed in setup: digits become `#digits#` (stray '#' and spaces are dropped). */
    fun fromDigits(digits: String): String = "#" + digits.filter(Char::isDigit) + "#"

    /** [input] without spaces when it has the code's shape (`#1234#` or `##1234##`), else null. */
    fun canonical(input: String): String? {
        val t = input.filterNot(Char::isWhitespace)
        val m = SHAPE.matchEntire(t) ?: return null
        val (open, _, close) = m.destructured
        return if (open.length == close.length) t else null
    }

    /** True when [dialed] could be the vault code, so the dialer checks it before calling. Never for emergency or carrier codes. */
    fun isCandidate(dialed: String): Boolean {
        val c = canonical(dialed) ?: return false
        return !UssdMmi.isServiceCode(c) && !EmergencyNumbers.isEmergency(c.trim('#'))
    }

    /** Why [code] can't be a vault code (null = fine). [confirm], when given, must be the same code typed again. */
    fun validate(code: String, confirm: String? = null): Problem? {
        val t = code.filterNot(Char::isWhitespace)
        val inner = t.trim('#')
        return when {
            !t.startsWith("#") || !t.endsWith("#") || inner.isEmpty() || !inner.all(Char::isDigit) -> Problem.SHAPE
            inner.length < MIN_DIGITS -> Problem.TOO_SHORT
            inner.length > MAX_DIGITS -> Problem.TOO_LONG
            canonical(t) == null -> Problem.SHAPE
            EmergencyNumbers.isEmergency(inner) -> Problem.EMERGENCY
            UssdMmi.isServiceCode(t) -> Problem.CARRIER_CODE
            confirm != null && confirm.filterNot(Char::isWhitespace) != t -> Problem.MISMATCH
            else -> null
        }
    }

    /** HMAC-SHA256(secret, domain ‖ salt ‖ code). [code] must already be [canonical]. */
    fun digest(code: String, salt: ByteArray, secret: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC)
        mac.init(SecretKeySpec(secret, HMAC))
        mac.update(DOMAIN)
        mac.update(salt)
        return mac.doFinal(code.toByteArray(Charsets.UTF_8))
    }

    /** Constant-time check of what was dialed against the stored digest. */
    fun matches(dialed: String, salt: ByteArray, secret: ByteArray, expected: ByteArray): Boolean {
        if (!isCandidate(dialed)) return false
        val c = canonical(dialed) ?: return false
        return MessageDigest.isEqual(digest(c, salt, secret), expected)
    }
}

/** 3GPP TS 22.030 shapes the dialer must hand to the carrier untouched. */
object UssdMmi {
    // Supplementary services: *SC#, #SC#, *#SC#, **SC*…#, ##SC#, with a 2–3 digit service code (call forwarding, CLIR…).
    private val SUPPLEMENTARY = Regex("^(\\*|#|\\*#|\\*\\*|##)[0-9]{2,3}(\\*[^#]*)*#$")
    // USSD: 1–3 of '*'/'#', then 1X or 1XY (X 0–4), optional "*…", then '#'. Operators also use any *…# string.
    private val USSD = Regex("^[*#]{1,3}1[0-4][0-9]?(\\*[^#]*)?#$")
    // Device codes such as *#06# (IMEI) and *#*#4636#*#* (testing menu).
    private val DEVICE = Regex("^\\*#.*#$|^\\*#\\*#.*#\\*#\\*$")

    fun isServiceCode(dialed: String): Boolean {
        val t = dialed.filterNot(Char::isWhitespace)
        if (t.isEmpty()) return false
        if (t.startsWith("*")) return t.endsWith("#") || t.endsWith("*") // every '*…#' string is the carrier's or the phone's
        return SUPPLEMENTARY.matches(t) || USSD.matches(t) || DEVICE.matches(t)
    }
}

/**
 * Emergency and public-safety numbers the vault code may never equal. The dialer also asks Android
 * (TelephonyManager.isEmergencyNumber), which knows the SIM's own list; this table is the offline floor.
 */
object EmergencyNumbers {
    val COMMON: Set<String> = setOf(
        "112", "911", "999", "000", "08", "110", "118", "119", "120", "122", "15", "17", "18", "190", "192", "193", "061",
        // India: police, fire, ambulance, disaster, women, child, cyber fraud, senior citizens.
        "100", "101", "102", "103", "104", "108", "1070", "1078", "1091", "1098", "1930", "14567", "181",
    )

    fun isEmergency(number: String): Boolean = number.filter(Char::isDigit).let { it.isNotEmpty() && it in COMMON }
}
