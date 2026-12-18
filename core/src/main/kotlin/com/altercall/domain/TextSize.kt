package com.altercall.domain

/**
 * Settings › Font size (1.4.0): Callion's own text size, on top of the phone's font size. The scales were tuned on the
 * rebalanced type scale so Compact still fits a 360 dp phone at the phone's 130 % font and Large matches the old
 * (pre-1.4.0) sizes for people who liked them.
 */
enum class FontSizePreset(val scale: Float) {
    COMPACT(0.92f),
    STANDARD(1.0f),
    LARGE(1.14f),
    ;

    companion object {
        val DEFAULT = STANDARD
        fun fromName(name: String?): FontSizePreset = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

object TextScale {
    /** Elder mode (1.3.0): about 20 % larger text everywhere in Callion. */
    const val ELDER_BOOST = 1.2f
    const val MIN = 0.8f
    /** Every screen is checked at 2×; a phone already set larger than that keeps its own size. */
    const val MAX = 2.0f

    /** The font scale Callion's screens use: the phone's [system] scale × the preset × elder mode, clamped. */
    fun effective(system: Float, preset: FontSizePreset, elder: Boolean): Float {
        val wanted = system * preset.scale * (if (elder) ELDER_BOOST else 1f)
        return wanted.coerceIn(minOf(MIN, system), maxOf(MAX, system))
    }
}
