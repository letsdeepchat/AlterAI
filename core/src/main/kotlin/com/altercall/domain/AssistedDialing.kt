package com.altercall.domain

/**
 * Assisted dialing: while roaming abroad, a number typed in the home country's national format
 * ("098765 43210", "98765 43210") would reach the wrong country. When the network country differs
 * from the SIM's country, the number is rewritten to international format with the home country
 * code, the way the stock Android dialer does it. Pure function, unit-tested.
 */
object AssistedDialing {

    /**
     * @param number what the user dialled
     * @param homeCallingCode the SIM country's calling code, e.g. "91"
     * @param simIso / networkIso ISO country codes ("in", "ae"); blank when unknown
     * @return the number to place, or [number] unchanged when no rewrite applies
     */
    fun rewrite(number: String, homeCallingCode: String, simIso: String?, networkIso: String?, isEmergency: Boolean = false): String {
        val sim = simIso?.trim()?.lowercase().orEmpty()
        val net = networkIso?.trim()?.lowercase().orEmpty()
        if (isEmergency || sim.isEmpty() || net.isEmpty() || sim == net) return number
        val t = number.trim()
        if (t.startsWith("+") || t.contains('*') || t.contains('#')) return number
        val digits = t.filter(Char::isDigit)
        if (digits.startsWith("00")) return number          // already international (00 prefix)
        val cc = homeCallingCode.trimStart('+').filter(Char::isDigit).ifEmpty { return number }
        val national = digits.trimStart('0')
        // Too short to be a subscriber number (short codes, service numbers): leave it to the network.
        if (national.length < 7) return number
        // Already carries the home country code without "+" (e.g. "919876543210").
        if (national.startsWith(cc) && national.length > 10) return "+$national"
        return "+$cc$national"
    }
}
