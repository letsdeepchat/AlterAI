package com.altercall.data.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.domain.Sensitivity

/**
 * Version of what the saved screening mode means. In version 2 (1.5.0) Strict stopped letting saved contacts ring: only
 * verified family does. Whoever picked Strict themselves keeps it, because that is what they asked for. Elder mode
 * picked it on its own, for a parent whose contacts must keep ringing, so those phones move to Contacts only, which is
 * what elder mode has always done.
 */
object ScreeningSchema : DataMigration<Preferences> {
    const val VERSION = 2
    val VERSION_KEY = intPreferencesKey("screening_schema_version")
    val SENSITIVITY = stringPreferencesKey("sensitivity")
    val ELDER = booleanPreferencesKey("elder_mode")
    val ELDER_PREV_SENSITIVITY = stringPreferencesKey("elder_prev_sensitivity")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = (currentData[VERSION_KEY] ?: 1) < VERSION

    override suspend fun migrate(currentData: Preferences): Preferences {
        val p = currentData.toMutablePreferences()
        val chosenByElderMode = p[ELDER] == true && p[SENSITIVITY] == Sensitivity.STRICT.name && p[ELDER_PREV_SENSITIVITY] == Sensitivity.BALANCED.name
        if (chosenByElderMode) p[SENSITIVITY] = Sensitivity.CONTACTS_ONLY.name
        p[VERSION_KEY] = VERSION
        return p.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}
