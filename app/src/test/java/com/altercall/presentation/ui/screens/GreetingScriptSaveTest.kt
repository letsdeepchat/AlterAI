package com.altercall.presentation.ui.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.altercall.data.prefs.AppSettings
import com.altercall.data.prefs.SettingsRepository
import com.altercall.presentation.ui.model.RulesUiState
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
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

/** Rules › AI greeting script: type a name, tap "Save script", and the name must be persisted. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class) // plain app: no Hilt graph, no AndroidKeyStore on the JVM
class GreetingScriptSaveTest {

    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val repo by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = ioScope) { File(tmp.root, "settings.preferences_pb") })
    }

    @After fun tearDown() = ioScope.cancel()

    private fun show() = compose.setContent {
            // Same mapping as RulesViewModel.state, including its empty initial value.
            val state by repo.settings.map { RulesUiState(userName = it.userName, greeting = it.greeting) }
                .collectAsState(initial = RulesUiState())
            val scope = rememberCoroutineScope()
            RulesScreen(
                state = state, onAddRule = { _, _, _ -> }, onDeleteRule = {},
                onSaveScript = { n, g -> scope.launch { repo.saveScript(n, g) } },
                onRetention = {}, onBiometric = {},
            )
        }

    @Test fun saveScript_afterEnteringName_persistsNameAndGreeting() {
        show()
        compose.waitForIdle()

        compose.onNodeWithText("Your name (spoken by the AI)").performScrollTo().performTextReplacement("Deepak")
        compose.onNodeWithText("Save script").performScrollTo().performClick()

        compose.waitUntil(5_000) { runBlocking { repo.current().userName } == "Deepak" }
        val saved: AppSettings = runBlocking { repo.current() }
        assertThat(saved.userName).isEqualTo("Deepak")
        assertThat(saved.greeting).isNotEmpty()
        compose.waitForIdle()
        compose.onNodeWithText("Save script").assertIsNotEnabled() // nothing left to save
    }

    /** Like a real tap: focus the field, type with the IME, tap Save while the field is still focused. Twice. */
    @Test fun saveScript_whileNameFieldFocused_twice() {
        show()
        compose.waitUntil(5_000) { runBlocking { repo.current() }.userName.isNotEmpty() }
        val field = compose.onNodeWithText("Your name (spoken by the AI)")
        field.performScrollTo().performClick().performTextClearance()
        field.performTextInput("Deepak")
        compose.onNodeWithText("Save script").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { repo.current().userName } == "Deepak" }
        field.performClick().performTextInput(" Chaudhari")
        compose.onNodeWithText("Save script").performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { repo.current().userName } == "Deepak Chaudhari" }
    }

    /** take(40) on a name ending in an emoji used to cut it in half, leaving invalid UTF-16 in the store. */
    @Test fun longNameEndingInEmoji_isSavedWithoutALoneSurrogate() {
        runBlocking { repo.saveScript("A".repeat(39) + "\uD83D\uDE00", "Hi, this is [User Name]'s assistant.") }
        val s = runBlocking { repo.current() }
        assertThat(s.userName).isEqualTo("A".repeat(39))
        assertThat(s.greeting).isEqualTo("Hi, this is [User Name]'s assistant.")
    }

    @Test fun blankNameIsSavedAsTheDefault() {
        runBlocking { repo.saveScript("   ", "") }
        val s = runBlocking { repo.current() }
        assertThat(s.userName).isEqualTo("the owner")
        assertThat(s.greeting).isNotEmpty()
    }
}
