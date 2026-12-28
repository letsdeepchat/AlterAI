package com.altercall.data.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.domain.FontSizePreset

/**
 * The versioned storage of Settings › Font size. The saved size only counts together with [VERSION]: a store written
 * by any other version of the scale is reset to Standard once, before the settings are first read (DataStore runs
 * migrations first), so a size cached on older, shrunken tiers can never come back after an update.
 *
 * Raise [VERSION] whenever the type scale or a preset's multiplier changes meaning, and add the old value key to
 * [STALE_KEYS] if the key changes too.
 *
 *  - 1 `font_size` (1.4.0), 2 `font_size_v2` (1.4.1, 1.4.2), 3 `font_size_v3` (1.4.3): no version was stored.
 *  - 4 (1.5.0): menus and dialogs follow the preset, and elder mode is a preset choice instead of an extra 1.2×.
 */
object FontSizeSchema : DataMigration<Preferences> {
    const val VERSION = 4
    val VERSION_KEY = intPreferencesKey("font_schema_version")
    val SIZE_KEY = stringPreferencesKey("font_size_v4")
    /** Every key an older version saved a font size under. */
    val STALE_KEYS = listOf("font_size", "font_size_v2", "font_size_v3").map { stringPreferencesKey(it) }

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[VERSION_KEY] != VERSION

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        STALE_KEYS.forEach { remove(it) }
        remove(SIZE_KEY)
        // Elder mode used to enlarge text by itself. A parent's phone keeps its larger text, now as the Large preset.
        if (this[booleanPreferencesKey("elder_mode")] == true) {
            this[SIZE_KEY] = FontSizePreset.LARGE.name
            this[ELDER_PREV_SIZE] = FontSizePreset.DEFAULT.name
        }
        this[VERSION_KEY] = VERSION
    }.toPreferences()

    override suspend fun cleanUp() = Unit

    /** The size to go back to when elder mode is switched off. */
    internal val ELDER_PREV_SIZE = stringPreferencesKey("elder_prev_font_size")
}
