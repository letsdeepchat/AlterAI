package com.altercall.data.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * One-time settings migration for 1.4.3: every font size saved before it goes, so the phone starts again at Standard.
 *
 * 1.4.1 and 1.4.2 each shrank the font size tiers, and choices saved on those tiers ("font_size" from 1.4.0,
 * "font_size_v2" from 1.4.1/1.4.2) could keep an install on a size that is now far too small. Today's choice lives
 * under [CURRENT_KEY], which nothing older ever wrote, so even without this migration an old value is never read;
 * the migration only deletes the stale keys. It runs before the first read of the settings store (DataStore runs
 * migrations first), touches nothing else, and does nothing on a fresh install or once the old keys are gone.
 */
object FontSizeReset : DataMigration<Preferences> {
    const val CURRENT_KEY = "font_size_v3"
    /** Every key an older version saved a font size under. */
    val STALE_KEYS = listOf("font_size", "font_size_v2").map { stringPreferencesKey(it) }

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = STALE_KEYS.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply { STALE_KEYS.forEach { remove(it) } }.toPreferences()

    override suspend fun cleanUp() = Unit
}
