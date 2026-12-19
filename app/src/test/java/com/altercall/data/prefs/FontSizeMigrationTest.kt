package com.altercall.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.domain.FontSizePreset
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
 * Font size storage (1.4.3): a fresh install is Standard, a choice survives a restart, sizes saved on the older,
 * shrunken tiers are reset to Standard once, and unreadable data falls back to Standard instead of crashing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class FontSizeMigrationTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()
    private val file by lazy { File(tmp.root, "settings.preferences_pb") }

    @After fun tearDown() = scopes.forEach { it.cancel() }

    /** Built like AppModule's settings store: the corruption handler and the 1.4.3 reset. */
    private fun appStore(): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        migrations = listOf(FontSizeReset),
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it },
    ) { file }

    /** What an older version left in the file, written by a store that is then shut down (only one may be open). */
    private fun olderVersionSaved(vararg values: Pair<String, String>, elder: Boolean = false) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val old = PreferenceDataStoreFactory.create(scope = scope) { file }
        old.edit { p ->
            values.forEach { (k, v) -> p[stringPreferencesKey(k)] = v }
            if (elder) p[booleanPreferencesKey("elder_mode")] = true
        }
        scope.coroutineContext[Job]!!.let { it.cancel(); it.join() }
    }

    @Test fun freshInstallIsStandard() = runBlocking {
        assertThat(SettingsRepository(appStore()).current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun sizesSavedByOlderVersionsAreResetToStandardOnce() = runBlocking {
        olderVersionSaved("font_size_v2" to "COMPACT", "font_size" to "LARGE", elder = true)
        val store = appStore()
        val repo = SettingsRepository(store)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
        val p = store.data.first()
        assertThat(p[stringPreferencesKey("font_size_v2")]).isNull()
        assertThat(p[stringPreferencesKey("font_size")]).isNull()
        // Nothing else is touched.
        assertThat(repo.current().elderMode).isTrue()
    }

    @Test fun eachOldTierIsReset() {
        for (key in listOf("font_size", "font_size_v2")) for (v in FontSizePreset.entries) {
            tmp.root.listFiles()?.forEach { it.deleteRecursively() }
            olderVersionSaved(key to v.name)
            runBlocking { assertThat(SettingsRepository(appStore()).current().fontSize).isEqualTo(FontSizePreset.STANDARD) }
            scopes.forEach { it.cancel() }
            runBlocking { scopes.forEach { it.coroutineContext[Job]!!.join() } }
            scopes.clear()
        }
    }

    @Test fun aChoiceMadeAfterTheResetIsKeptAcrossRestarts() = runBlocking {
        olderVersionSaved("font_size_v2" to "COMPACT")
        val store = appStore()
        SettingsRepository(store).setFontSize(FontSizePreset.LARGE)
        // A new repository on the same store, as after the app restarts: the reset doesn't run again.
        assertThat(SettingsRepository(store).current().fontSize).isEqualTo(FontSizePreset.LARGE)
        assertThat(FontSizeReset.shouldMigrate(store.data.first())).isFalse()
    }

    @Test fun aChoiceSurvivesTheStoreBeingReopened() {
        runBlocking { SettingsRepository(appStore()).setFontSize(FontSizePreset.COMPACT) }
        scopes.forEach { it.cancel() }
        runBlocking { scopes.forEach { it.coroutineContext[Job]!!.join() } }
        scopes.clear()
        runBlocking { assertThat(SettingsRepository(appStore()).current().fontSize).isEqualTo(FontSizePreset.COMPACT) }
    }

    @Test fun aCorruptValueFallsBackToStandard() = runBlocking {
        val store = appStore()
        store.edit { it[stringPreferencesKey(FontSizeReset.CURRENT_KEY)] = "\u0000garbage" }
        assertThat(SettingsRepository(store).current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }

    @Test fun anUnreadableFileGivesStandardAndTheStoreKeepsWorking() = runBlocking {
        file.writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        val repo = SettingsRepository(appStore())
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
        repo.setFontSize(FontSizePreset.LARGE)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun aReadErrorWithoutTheHandlerStillGivesTheDefaults() = runBlocking {
        file.writeBytes(byteArrayOf(0x7f, 0x01, 0x02, 0x03))
        val bare = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes += it }) { file }
        assertThat(SettingsRepository(bare).current().fontSize).isEqualTo(FontSizePreset.STANDARD)
    }
}
