package com.altercall.ai.sms

/**
 * How many SMS parts a draft will be sent as (shown under the compose box, like "142 / 160 · 1 SMS").
 * GSM 03.38 7-bit: 160 chars single / 153 per part; anything outside the GSM alphabet forces
 * UCS-2: 70 single / 67 per part. Extension-table chars (€ [ ] { } \ ^ ~ |) cost two septets.
 */
object SmsSegments {
    data class Info(val parts: Int, val used: Int, val perPart: Int, val unicode: Boolean) {
        val remaining get() = perPart * parts - used
    }

    private const val GSM_BASIC =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
    private const val GSM_EXT = "^{}\\[~]|€\u000C"

    fun of(text: String): Info {
        var septets = 0
        var unicode = false
        for (ch in text) {
            when {
                GSM_BASIC.indexOf(ch) >= 0 -> septets += 1
                GSM_EXT.indexOf(ch) >= 0 -> septets += 2
                else -> { unicode = true; break }
            }
        }
        if (unicode) {
            val units = text.length // UTF-16 code units == UCS-2 slots (surrogate pairs cost 2)
            val parts = if (units <= 70) 1 else (units + 66) / 67
            return Info(parts.coerceAtLeast(1), units, if (parts <= 1) 70 else 67, true)
        }
        val parts = if (septets <= 160) 1 else (septets + 152) / 153
        return Info(parts.coerceAtLeast(1), septets, if (parts <= 1) 160 else 153, false)
    }
}
