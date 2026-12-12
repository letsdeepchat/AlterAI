package com.altercall.telecom

import com.altercall.domain.CallerIntent
import com.altercall.domain.NumberSeries

/**
 * Offline caller ID for numbers that aren't in your contacts. Everything here comes from the call itself or from
 * Callion's own encrypted history; nothing is looked up online.
 *
 *  - the name the network presents (CNAP), shown in place of the bare number;
 *  - India's regulated series: 1600 / 1601 service lines and 140 promotional callers;
 *  - how the caller introduced themselves to the AI screener on an earlier call.
 */
object CallerInfo {
    const val FROM_NETWORK = "Name from your network"

    /** The lines shown under the caller's name on the call screen, most useful first. */
    fun lines(
        nameFromNetwork: Boolean, series: NumberSeries?, introduction: String?,
        helpline: com.altercall.ai.guard.Helpline? = null,
    ): List<String> = buildList {
        // 1.0.9: a number from Callion's offline table of official helplines (checked against each organisation's site).
        helpline?.let { add("Official ${it.org} number · ${it.purpose}") }
        if (nameFromNetwork) add(FROM_NETWORK)
        series?.let { add(it.label) }
        introduction?.let { add("Introduced as $it on an earlier call") }
    }

    /** "Ravi · Delivery" from what the AI screener heard; null when the caller never gave a name. */
    fun introduction(statedName: String?, intent: CallerIntent?): String? {
        val name = statedName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val why = when (intent) {
            CallerIntent.DELIVERY -> "Delivery"
            CallerIntent.BANK_VERIFIED -> "Bank"
            CallerIntent.PERSONAL -> "Personal"
            CallerIntent.TELEMARKETING -> "Telemarketing"
            CallerIntent.SCAM_URGENCY -> "Possible scam"
            CallerIntent.SILENCE, CallerIntent.UNKNOWN, null -> null
        }
        return if (why == null) name else "$name · $why"
    }
}
