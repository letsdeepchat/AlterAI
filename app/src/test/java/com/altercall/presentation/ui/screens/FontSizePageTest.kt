package com.altercall.presentation.ui.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.altercall.data.prefs.AppSettings
import com.altercall.data.prefs.SettingsRepository
import com.altercall.domain.FontSizePreset
import com.altercall.presentation.ui.theme.AlterTheme
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Settings › Font size on a fresh install: Compact is the selected option before anything is saved. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class FontSizePageTest {

    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val repo by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = ioScope) { File(tmp.root, "settings.preferences_pb") })
    }

    @After fun tearDown() = ioScope.cancel()

    /** The page fed from settings storage the way SettingsViewModel does, starting from the same default. */
    private fun show() = compose.setContent {
        val s by repo.settings.collectAsState(initial = AppSettings())
        val scope = rememberCoroutineScope()
        AlterTheme { FontSizePage(s.fontSize, s.elderMode, onSelect = { p -> scope.launch { repo.setFontSize(p) } }) }
    }

    @Test fun freshInstallShowsCompactSelected() {
        show()
        compose.waitForIdle()
        compose.onNodeWithText("Compact").assertIsSelected()
        compose.onNodeWithText("Standard").assertIsNotSelected()
        compose.onNodeWithText("Large").assertIsNotSelected()
    }

    @Test fun choosingStandardIsSavedAndShownAtOnce() {
        show()
        compose.onNodeWithText("Standard").performClick()
        compose.waitUntil(5_000) { runBlocking { repo.current().fontSize } == FontSizePreset.STANDARD }
        compose.waitForIdle()
        compose.onNodeWithText("Standard").assertIsSelected()
        compose.onNodeWithText("Compact").assertIsNotSelected()
        assertThat(runBlocking { repo.current().fontSize }).isEqualTo(FontSizePreset.STANDARD)
    }
}
