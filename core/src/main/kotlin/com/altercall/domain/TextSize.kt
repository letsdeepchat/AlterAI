package com.altercall.domain

/**
 * Settings › Font size: Callion's own text size, on top of the phone's font size. Each preset multiplies the type
 * scale in Theme.kt, which is written at the Standard size: body and list titles 15 sp, screen titles 18 sp, captions
 * 12 sp (in sp, so the phone's font size and screen density still apply).
 *
 *  - [COMPACT] 0.9×: noticeably tighter, still comfortable to read (body 13.5 sp).
 *  - [STANDARD] 1.0×: the default.
 *  - [LARGE] 1.2×: clearly larger (body 18 sp, screen titles 21.6 sp). Elder mode picks this one.
 */
enum class FontSizePreset(val scale: Float) {
    COMPACT(0.9f),
    STANDARD(1.0f),
    LARGE(1.2f),
    ;

    companion object {
        /** Used when nothing is saved yet (a fresh install or a reset), and for any value that can't be read. */
        val DEFAULT = STANDARD
        /** Never throws, so a stale or hand-edited value can't crash: anything unknown is [DEFAULT]. */
        fun fromName(name: String?): FontSizePreset = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * The one place Callion's text is scaled: phone font size × preset. Until 1.4.3 elder mode multiplied the result by
 * another 1.2 on top of the preset (up to 1.44×); since 1.5.0 it only chooses the preset, so nothing can stack.
 */
object TextScale {
    const val MIN = 0.8f
    /** Every screen is checked at 2×; a phone already set larger than that keeps its own size. */
    const val MAX = 2.0f

    /** The font scale Callion's screens use: the phone's [system] scale × the preset, clamped. */
    fun effective(system: Float, preset: FontSizePreset): Float =
        (system * preset.scale).coerceIn(minOf(MIN, system), maxOf(MAX, system))

    /** What the phone's own text sizes are multiplied by: the preset, less at the far ends where [effective] clamps. */
    fun factor(system: Float, preset: FontSizePreset): Float =
        if (system <= 0f) preset.scale else effective(system, preset) / system
}
