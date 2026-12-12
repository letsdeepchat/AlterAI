package com.altercall.domain

/**
 * India's regulated calling-number series (TRAI, TCCCPR).
 *
 *  - **1600xx**: service and transactional calls from banks and other RBI / SEBI / IRDAI / PFRDA regulated entities,
 *    and government-to-citizen calls. TRAI's framework says these calls must not be tagged, blocked or filtered.
 *  - **1601xx**: service and transactional calls from other sectors (utilities, logistics, …), added in 2026.
 *  - **140xx**: registered promotional (telemarketing) calls.
 *
 * Works on what the network sends: "1600123456", "+911600123456", "01600123456" or "91 1600 123 456".
 */
enum class NumberSeries(val label: String, val shortLabel: String, val protectedService: Boolean) {
    SERVICE_1600("Bank, insurer or government service line (1600 series)", "1600 service line", true),
    SERVICE_1601("Business service line (1601 series)", "1601 service line", true),
    PROMOTIONAL_140("Registered promotional caller (140 series)", "140 promotional", false);

    companion object {
        fun classify(raw: String?): NumberSeries? {
            if (raw.isNullOrBlank()) return null
            val international = raw.trim().startsWith("+")
            var d = raw.filter { it.isDigit() }
            if (international) {
                if (!d.startsWith("91")) return null // another country's number
                d = d.removePrefix("91")
            } else {
                if (d.startsWith("0") && d.length == 11) d = d.removePrefix("0")
                if (d.startsWith("91") && d.length == 12) d = d.removePrefix("91")
            }
            if (d.length != 10) return null
            return when {
                d.startsWith("1600") -> SERVICE_1600
                d.startsWith("1601") -> SERVICE_1601
                d.startsWith("140") -> PROMOTIONAL_140
                else -> null
            }
        }
    }
}
