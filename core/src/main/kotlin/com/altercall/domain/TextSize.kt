package com.altercall.domain

/**
 * Settings › Font size: Callion's own text size, on top of the phone's font size. Each preset multiplies the type
 * scale in Theme.kt, which is drawn at 1.0× by [LARGE].
 *
 * The tiers moved down one step after 1.4.0, where Standard read larger than Android's own Settings text:
 *  - [COMPACT] 0.85×: new, dense but readable (the same step as Android's own "Small" font size).
 *  - [STANDARD] 0.92× (1.4.0's Compact): the default, in proportion with the phone's own system screens.
 *  - [LARGE] 1.0× (1.4.0's Standard): moderately larger, not oversized. 1.4.0's Large (1.14×) is gone.
 */
enum class FontSizePreset(val scale: Float) {
    COMPACT(0.85f),
    STANDARD(0.92f),
    LARGE(1.0f),
    ;

    companion object {
        val DEFAULT = STANDARD
        fun fromName(name: String?): FontSizePreset = entries.firstOrNull { it.name == name } ?: DEFAULT

        /**
         * The preset to use, from what settings storage holds. [current] is a choice saved on today's tiers and always
         * wins. [legacy] is a choice saved by 1.4.0 on the old tiers, read only when there is no current one:
         *  - old Compact (0.92×) → [STANDARD], which is exactly the same size;
         *  - old Standard (the old default) → [STANDARD], the new default;
         *  - old Large (1.14×, removed) → [LARGE], the largest size left.
         * Anything else, or nothing saved, is [DEFAULT]. Never throws, so a stale or hand-edited value can't crash.
         */
        fun fromStored(current: String?, legacy: String?): FontSizePreset = when {
            current != null -> fromName(current)
            legacy == "LARGE" -> LARGE
            else -> DEFAULT
        }
    }
}

object TextScale {
    /**
     * Elder mode (1.3.0): about 30 % larger text than the chosen preset, everywhere in Callion. It was 1.2× before the
     * presets moved down a step; 1.3× keeps elder mode at the size it had (Standard + elder ≈ 1.2× the type scale), so a
     * parent's phone doesn't get smaller text with the update.
     */
    const val ELDER_BOOST = 1.3f
    const val MIN = 0.8f
    /** Every screen is checked at 2×; a phone already set larger than that keeps its own size. */
    const val MAX = 2.0f

    /** The font scale Callion's screens use: the phone's [system] scale × the preset × elder mode, clamped. */
    fun effective(system: Float, preset: FontSizePreset, elder: Boolean): Float {
        val wanted = system * preset.scale * (if (elder) ELDER_BOOST else 1f)
        return wanted.coerceIn(minOf(MIN, system), maxOf(MAX, system))
    }
}
