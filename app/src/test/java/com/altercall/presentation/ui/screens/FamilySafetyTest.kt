package com.altercall.presentation.ui.screens

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.altercall.data.prefs.SettingsRepository
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class FamilySafetyTest {

    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val repo by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = ioScope) { File(tmp.root, "settings.preferences_pb") })
    }

    @After fun tearDown() = ioScope.cancel()

    @Test fun elderModeTightensScreeningAndRestoresItWhenTurnedOff() = runBlocking {
        repo.setGuardianAlerts(false)

        repo.setElderMode(true)
        repo.current().let {
            assertThat(it.elderMode).isTrue()
            assertThat(it.sensitivity).isEqualTo(Sensitivity.STRICT)
            assertThat(it.guardianAlerts).isTrue()
        }
        repo.setElderMode(true) // a second "on" must not overwrite the saved level with STRICT
        repo.setElderMode(false)
        repo.current().let {
            assertThat(it.elderMode).isFalse()
            assertThat(it.sensitivity).isEqualTo(Sensitivity.BALANCED)
        }
    }

    @Test fun elderModeKeepsContactsOnlyAndAChoiceMadeWhileOn() = runBlocking {
        repo.setSensitivity(Sensitivity.CONTACTS_ONLY)
        repo.setElderMode(true)
        assertThat(repo.current().sensitivity).isEqualTo(Sensitivity.CONTACTS_ONLY) // already tighter than Strict

        repo.setElderMode(false)
        repo.setElderMode(true)
        repo.setSensitivity(Sensitivity.BALANCED) // user changes it while elder mode is on
        repo.setElderMode(false)
        assertThat(repo.current().sensitivity).isEqualTo(Sensitivity.BALANCED)
    }

    @Test fun elderModeTurnsScreeningOnAndBackOff() = runBlocking {
        repo.setScreeningOn(false)
        repo.setElderMode(true)
        assertThat(repo.current().screeningOn).isTrue()
        repo.setElderMode(false)
        assertThat(repo.current().callScreening).isFalse()
        assertThat(repo.current().aiEnabled).isTrue() // the shield itself was on before

        repo.setAiEnabled(false)
        repo.setElderMode(true)
        assertThat(repo.current().screeningOn).isTrue()
        repo.setElderMode(false)
        assertThat(repo.current().aiEnabled).isFalse()

        repo.setScreeningOn(false)
        repo.setElderMode(true)
        repo.setElderMode(false)
        repo.setScreeningOn(true) // user turns it on afterwards; a later round trip keeps it on
        repo.setElderMode(true)
        repo.setElderMode(false)
        assertThat(repo.current().screeningOn).isTrue()
    }

    @Test fun addGuardianNeedsAValidNumber() {
        var added: Pair<String, String>? = null
        compose.setContent {
            FamilySafetyScreen(FamilyUiState(), emptyList(), FamilyActions(onAdd = { n, num -> added = n to num }))
        }
        compose.onNodeWithText("Add a guardian").performClick()
        compose.onNodeWithText("Name").performTextInput("Rahul")
        compose.onNodeWithText("Mobile number").performTextInput("98765")
        compose.onNodeWithText("Add").assertIsNotEnabled()
        compose.onNodeWithText("Mobile number").performTextInput("43210")
        compose.onNodeWithText("Add").assertIsEnabled().performClick()
        assertThat(added).isEqualTo("Rahul" to "9876543210")
    }

    @Test fun twoGuardiansIsTheLimitAndThePreviewShows() {
        val state = FamilyUiState(
            guardians = listOf(GuardianUi("9876543210", "Rahul"), GuardianUi("9876500000", "Priya")),
            ownerName = "Asha", preview = "Callion: Asha got a one-time code during a call",
        )
        compose.setContent { FamilySafetyScreen(state, emptyList(), FamilyActions()) }
        assertThat(compose.onAllNodesWithTextCount("Add another")).isEqualTo(0)
        compose.onNodeWithText("Send them a test text").assertExists()
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("preview")
        compose.onNodeWithText("\u201CCallion: Asha got a one-time code during a call\u201D").assertExists()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(t: String) =
        onAllNodes(androidx.compose.ui.test.hasText(t)).fetchSemanticsNodes().size
}
