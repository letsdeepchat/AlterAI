package com.altercall.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.domain.FontSizePreset
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Font size storage: a fresh install is Compact, a choice survives a restart, and upgrading from 1.4.0 keeps the
 * size picked there (on the old tiers) without ever showing an invalid choice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class FontSizeMigrationTest {

    @get:Rule val tmp = TemporaryFolder()

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = ioScope) { File(tmp.root, "settings.preferences_pb") }
    }
    private val repo by lazy { SettingsRepository(store) }
    /** The key 1.4.0 wrote. */
    private val legacy = stringPreferencesKey("font_size")

    @After fun tearDown() = ioScope.cancel()

    private suspend fun savedBy140(name: String) = store.edit { it[legacy] = name }

    @Test fun freshInstallIsCompact() = runBlocking {
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun aChosenSizeIsKeptAcrossARestart() = runBlocking {
        repo.setFontSize(FontSizePreset.STANDARD)
        // A new repository on the same store, as after the app restarts.
        assertThat(SettingsRepository(store).current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun aCorruptValueFallsBackToCompact() = runBlocking {
        store.edit { it[stringPreferencesKey("font_size_v2")] = "\u0000garbage" }
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun anUnreadableSettingsFileGivesTheDefaultsInsteadOfCrashing() = runBlocking {
        File(tmp.root, "settings.preferences_pb").writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun theAppsStoreReplacesACorruptFileAndKeepsWorking() = runBlocking {
        // Built like AppModule's settings store.
        val f = File(tmp.root, "app.preferences_pb").apply { writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03)) }
        val appStore = PreferenceDataStoreFactory.create(
            corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
            scope = ioScope,
        ) { f }
        val r = SettingsRepository(appStore)
        assertThat(r.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
        r.setFontSize(FontSizePreset.LARGE)
        assertThat(r.current().fontSize).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun oldCompactKeepsItsExactSizeAsTheNewStandard() = runBlocking {
        savedBy140("COMPACT")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun oldStandardStaysStandard() = runBlocking {
        savedBy140("STANDARD")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun oldLargeBecomesTheNewLarge() = runBlocking {
        savedBy140("LARGE")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun anUnknownOldValueFallsBackToCompact() = runBlocking {
        savedBy140("EXTRA_LARGE")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun aNewChoiceIsSavedOnTheNewTiersAndTheOldValueIsDropped() = runBlocking {
        savedBy140("LARGE")
        repo.setFontSize(FontSizePreset.COMPACT)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
        assertThat(store.data.first()[legacy]).isNull()
        // Choosing again doesn't re-run the mapping (new Compact must not turn into Standard).
        repo.setFontSize(FontSizePreset.LARGE)
        repo.setFontSize(FontSizePreset.COMPACT)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }
}
