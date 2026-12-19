package com.altercall.domain

/**
 * Settings › Font size: Callion's own text size, on top of the phone's font size. Each preset multiplies the type
 * scale in Theme.kt, which is written at the Standard size: body 15 sp, list titles 15 sp, screen titles 20 sp,
 * sub-screen titles 18 sp, captions 12–12.5 sp (Material 3 mobile proportions, in sp so the phone's font size and
 * screen density still apply).
 *
 *  - [COMPACT] 0.9×: noticeably tighter, still comfortable to read (body 13.5 sp).
 *  - [STANDARD] 1.0×: the default.
 *  - [LARGE] 1.2×: clearly larger (body 18 sp, screen titles 24 sp).
 *
 * 1.4.3 replaced the 1.4.1/1.4.2 tiers (Compact 0.85×, Standard 0.92×, Large 1.0×), which had shrunk every size twice.
 */
enum class FontSizePreset(val scale: Float) {
    COMPACT(0.9f),
    STANDARD(1.0f),
    LARGE(1.2f),
    ;

    companion object {
        /** Used when nothing is saved yet (a fresh install or the 1.4.3 reset), and for any value that can't be read. */
        val DEFAULT = STANDARD
        /** Never throws, so a stale or hand-edited value can't crash: anything unknown is [DEFAULT]. */
        fun fromName(name: String?): FontSizePreset = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

object TextScale {
    /** Elder mode (1.3.0): about 20 % larger text everywhere in Callion, starting from at least [ELDER_FLOOR]. */
    const val ELDER_BOOST = 1.2f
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
