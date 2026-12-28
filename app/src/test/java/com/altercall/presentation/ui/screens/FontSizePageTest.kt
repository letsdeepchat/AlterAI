package com.altercall.presentation.ui.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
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

/** Settings › Font size: Standard is selected on a fresh install, and a new choice rescales text at once. */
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

    @Test fun freshInstallShowsStandardSelected() {
        show()
        compose.waitForIdle()
        compose.onNodeWithText("Standard").assertIsSelected()
        compose.onNodeWithText("Compact").assertIsNotSelected()
        compose.onNodeWithText("Large").assertIsNotSelected()
    }

    @Test fun choosingLargeIsSavedAndShownAtOnce() {
        show()
        compose.onNodeWithText("Large").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Large").and(isSelected())).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Standard").assertIsNotSelected()
        assertThat(runBlocking { repo.current().fontSize }).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun aNewChoiceRescalesTextWithoutARestart() {
        var fontScale = 0f
        compose.setContent {
            val s by repo.settings.collectAsState(initial = AppSettings())
            AlterTheme {
                com.altercall.presentation.ui.components.AppTextScale(s.fontSize) {
                    fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                }
            }
        }
        compose.waitForIdle()
        val standard = fontScale
        runBlocking { repo.setFontSize(FontSizePreset.LARGE) }
        compose.waitUntil(5_000) { fontScale != standard }
        assertThat(fontScale / standard).isWithin(1e-3f).of(1.2f)
        runBlocking { repo.setFontSize(FontSizePreset.COMPACT) }
        compose.waitUntil(5_000) { fontScale / standard < 1f }
        assertThat(fontScale / standard).isWithin(1e-3f).of(0.9f)
    }
}
