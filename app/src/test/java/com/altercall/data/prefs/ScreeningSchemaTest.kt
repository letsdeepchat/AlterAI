package com.altercall.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 1.5.0 changed what Strict means, so the saved mode is moved only where elder mode, not the user, had picked it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ScreeningSchemaTest {

    @get:Rule val tmp = TemporaryFolder()
    private val scopes = mutableListOf<CoroutineScope>()

    @After fun tearDown() = scopes.forEach { it.cancel() }

    private fun open(migrate: Boolean): Pair<DataStore<Preferences>, CoroutineScope> {
        val scope = CoroutineScope(Dispatchers.IO + Job()).also { scopes += it }
        return PreferenceDataStoreFactory.create(migrations = if (migrate) listOf(ScreeningSchema) else emptyList(), scope = scope) {
            File(tmp.root, "settings.preferences_pb")
        } to scope
    }

    private suspend fun close(scope: CoroutineScope) = scope.coroutineContext[Job]!!.let { it.cancel(); it.join() }

    /** What 1.4.3 left on the phone, then read by this version. */
    private fun upgradedFrom(sensitivity: String?, elder: Boolean = false, before: String? = null): Sensitivity = runBlocking {
        tmp.root.listFiles()?.forEach { it.delete() }
        val (old, scope) = open(migrate = false)
        old.edit { p ->
            sensitivity?.let { p[stringPreferencesKey("sensitivity")] = it }
            if (elder) p[booleanPreferencesKey("elder_mode")] = true
            before?.let { p[stringPreferencesKey("elder_prev_sensitivity")] = it }
        }
        close(scope)
        val (now, s) = open(migrate = true)
        SettingsRepository(now).current().sensitivity.also { close(s) }
    }

    @Test fun `a mode the user picked is kept`() {
        for (s in Sensitivity.entries) assertThat(upgradedFrom(s.name)).isEqualTo(s)
        assertThat(upgradedFrom(null)).isEqualTo(Sensitivity.BALANCED)
        // Strict was already on before elder mode, so it is the user's.
        assertThat(upgradedFrom("STRICT", elder = true, before = "STRICT")).isEqualTo(Sensitivity.STRICT)
    }

    @Test fun `a phone elder mode had put on Strict keeps ringing for contacts`() {
        assertThat(upgradedFrom("STRICT", elder = true, before = "BALANCED")).isEqualTo(Sensitivity.CONTACTS_ONLY)
    }

    @Test fun `it runs once, so Strict picked afterwards stays`() = runBlocking<Unit> {
        val (first, s1) = open(migrate = true)
        SettingsRepository(first).run { setElderMode(true); setSensitivity(Sensitivity.STRICT) }
        first.edit { it[stringPreferencesKey("elder_prev_sensitivity")] = "BALANCED" }
        close(s1)
        val (second, _) = open(migrate = true)
        assertThat(SettingsRepository(second).current().sensitivity).isEqualTo(Sensitivity.STRICT)
    }
}
