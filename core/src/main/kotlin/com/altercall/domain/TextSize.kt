package com.altercall.domain

/**
 * Settings › Font size: Callion's own text size, on top of the phone's font size. Each preset multiplies the type
 * scale in Theme.kt, which is drawn at 1.0× by [LARGE].
 *
 * The tiers moved down one step after 1.4.0, where Standard read larger than Android's own Settings text:
 *  - [COMPACT] 0.85×: dense but readable (the same step as Android's own "Small" font size). The default since
 *    1.4.2, so lists sit in proportion with menus and the phone's own screens on a fresh install.
 *  - [STANDARD] 0.92× (1.4.0's Compact).
 *  - [LARGE] 1.0× (1.4.0's Standard): moderately larger, not oversized. 1.4.0's Large (1.14×) is gone.
 */
enum class FontSizePreset(val scale: Float) {
    COMPACT(0.85f),
    STANDARD(0.92f),
    LARGE(1.0f),
    ;

    companion object {
        /** Used when nothing is saved yet (a fresh install), and for any value that can't be read. */
        val DEFAULT = COMPACT
        fun fromName(name: String?): FontSizePreset = entries.firstOrNull { it.name == name } ?: DEFAULT

        /**
         * The preset to use, from what settings storage holds. [current] is a choice saved on today's tiers and always
         * wins. [legacy] is a choice the user made in 1.4.0, on the old tiers, read only when there is no current one:
         *  - old Compact (0.92×) → [STANDARD], which is exactly the same size;
         *  - old Standard → [STANDARD], the same name;
         *  - old Large (1.14×, removed) → [LARGE], the largest size left.
         * Nothing saved (a fresh install, or 1.4.0 never set), or anything unreadable, is [DEFAULT]. Never throws,
         * so a stale or hand-edited value can't crash.
         */
        fun fromStored(current: String?, legacy: String?): FontSizePreset = when {
            current != null -> fromName(current)
            legacy == "COMPACT" || legacy == "STANDARD" -> STANDARD
            legacy == "LARGE" -> LARGE
            else -> DEFAULT
        }
    }
}

object TextScale {
    /**
     * Elder mode (1.3.0): about 30 % larger text than the chosen preset, everywhere in Callion, starting from at least
     * [ELDER_FLOOR]. It was 1.2× before the presets moved down a step; 1.3× on at least Standard keeps elder mode at the
     * size it had (≈1.2× the type scale), so a parent's phone doesn't get smaller text when Compact is the default.
     */
    const val ELDER_BOOST = 1.3f
    /** Elder mode never starts below Standard: Compact's density is the opposite of what elder mode is for. */
    val ELDER_FLOOR = FontSizePreset.STANDARD
    const val MIN = 0.8f
    /** Every screen is checked at 2×; a phone already set larger than that keeps its own size. */
    const val MAX = 2.0f

    /** The font scale Callion's screens use: the phone's [system] scale × the preset × elder mode, clamped. */
    fun effective(system: Float, preset: FontSizePreset, elder: Boolean): Float {
        val base = if (elder) maxOf(preset.scale, ELDER_FLOOR.scale) else preset.scale
        val wanted = system * base * (if (elder) ELDER_BOOST else 1f)
        return wanted.coerceIn(minOf(MIN, system), maxOf(MAX, system))
    }
}
