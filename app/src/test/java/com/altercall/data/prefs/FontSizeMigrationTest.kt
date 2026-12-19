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

/** Upgrading from 1.4.0: its saved font size, on the old tiers, keeps working and never shows an invalid choice. */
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

    @Test fun freshInstallIsStandard() = runBlocking {
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun oldCompactKeepsItsExactSizeAsTheNewStandard() = runBlocking {
        savedBy140("COMPACT")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun oldStandardBecomesTheNewDefault() = runBlocking {
        savedBy140("STANDARD")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun oldLargeBecomesTheNewLarge() = runBlocking {
        savedBy140("LARGE")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun anUnknownOldValueFallsBackToStandard() = runBlocking {
        savedBy140("EXTRA_LARGE")
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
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
