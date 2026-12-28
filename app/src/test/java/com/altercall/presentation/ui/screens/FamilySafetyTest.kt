package com.altercall.presentation.ui.screens

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.altercall.data.prefs.SettingsRepository
import com.altercall.domain.FontSizePreset
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.altercall.presentation.ui.model.ContactsAccess
import com.altercall.presentation.ui.model.GuardianPickerUi
import com.altercall.presentation.ui.model.PickedGuardianUi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
            assertThat(it.sensitivity).isEqualTo(Sensitivity.CONTACTS_ONLY) // contacts keep ringing; Strict would let only family through
            assertThat(it.guardianAlerts).isTrue()
        }
        repo.setElderMode(true) // a second "on" must not overwrite the saved level
        repo.setElderMode(false)
        repo.current().let {
            assertThat(it.elderMode).isFalse()
            assertThat(it.sensitivity).isEqualTo(Sensitivity.BALANCED)
        }
    }

    @Test fun elderModeKeepsContactsOnlyAndAChoiceMadeWhileOn() = runBlocking {
        repo.setSensitivity(Sensitivity.CONTACTS_ONLY)
        repo.setElderMode(true)
        assertThat(repo.current().sensitivity).isEqualTo(Sensitivity.CONTACTS_ONLY) // already what elder mode wants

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

    @Test fun elderModeSwitchesToLargeTextAndBack() = runBlocking {
        repo.setFontSize(FontSizePreset.COMPACT)
        repo.setElderMode(true)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.LARGE)
        repo.setElderMode(false)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.COMPACT)
    }

    @Test fun aSizePickedInElderModeIsTheOneUsedAndKept() = runBlocking {
        repo.setElderMode(true)
        repo.setFontSize(FontSizePreset.STANDARD)
        assertThat(repo.current().elderMode).isTrue()
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.STANDARD)
        repo.setFontSize(FontSizePreset.LARGE)
        repo.setElderMode(false)
        assertThat(repo.current().fontSize).isEqualTo(FontSizePreset.LARGE)
    }

    @Test fun addGuardiansOpensThePicker() {
        var picked = 0
        compose.setContent { FamilySafetyScreen(FamilyUiState(), FamilyActions(onPick = { picked++ })) }
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("guardians")
        compose.onNodeWithText("Add guardians").performClick()
        assertThat(picked).isEqualTo(1)
    }

    @Test fun manualEntryNeedsAValidNumber() {
        var added: Pair<String, String>? = null
        compose.setContent {
            GuardianPickerScreen(GuardianPickerUi(access = ContactsAccess.BLOCKED), GuardianPickerActions(onManual = { n, num -> added = n to num }))
        }
        compose.onNodeWithText("Open app settings").assertExists() // permanently denied: settings, plus typing a number
        compose.onNodeWithText("Add number manually").performClick()
        compose.onNodeWithText("Name").performTextInput("Rahul")
        compose.onNodeWithText("Phone number").performTextInput("98765")
        compose.onNodeWithText("Add").assertIsNotEnabled()
        compose.onNodeWithText("Phone number").performTextInput("43210")
        compose.onNodeWithText("Add").assertIsEnabled().performClick()
        assertThat(added).isEqualTo("Rahul" to "9876543210")
    }

    @Test fun pickerTicksSeveralNumbersAndSkipsOnesAlreadyAdded() {
        val contacts = com.altercall.ai.guard.GuardianPicker.build(
            listOf(
                com.altercall.ai.guard.PhoneRow(1, "Meera", "+91 99876 54321", "Mobile"),
                com.altercall.ai.guard.PhoneRow(1, "Meera", "+91 99876 00000", "Work"),
                com.altercall.ai.guard.PhoneRow(2, "Rahul", "+91 98123 45678", "Mobile"),
            ),
            listOf("+919812345678"), "91",
        )
        val toggled = mutableListOf<String>()
        val meera = contacts.first { it.name == "Meera" }
        compose.setContent {
            GuardianPickerScreen(
                GuardianPickerUi(
                    access = ContactsAccess.GRANTED, contacts = contacts, totalContacts = contacts.size, remaining = 29,
                    selected = meera.numbers.map { PickedGuardianUi(it.key, "Meera", it.number) },
                ),
                GuardianPickerActions(onToggle = { toggled += it }),
            )
        }
        compose.onNodeWithText("Add 2 guardians").assertIsEnabled()
        compose.onNodeWithText("2 selected").assertExists()
        compose.onNodeWithText("+91 99876 00000 · Work").assertExists() // each number with its type
        // The contact list (not the chip row) scrolled to Rahul, whose only number is already a guardian.
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction())
            .filterToOne(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("+91 99876 00000 · Work")))
            .performScrollToKey(contacts.first { it.name == "Rahul" }.contactId)
        compose.onNodeWithText("Already added").assertExists()
        compose.onNodeWithText("+91 98123 45678 · Mobile").performClick() // already a guardian: not selectable
        assertThat(toggled).isEmpty()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToKeyAction())
            .filterToOne(androidx.compose.ui.test.hasAnyDescendant(androidx.compose.ui.test.hasText("+91 98123 45678 · Mobile")))
            .performScrollToKey(meera.contactId)
        compose.onNodeWithText("+91 99876 54321 · Mobile").performClick()
        assertThat(toggled).containsExactly(meera.numbers.first().key)
    }

    @Test fun moreGuardiansCanBeAddedUntilTheLimitAndThePreviewShows() {
        val two = FamilyUiState(
            guardians = listOf(GuardianUi("9876543210", "Rahul"), GuardianUi("9876500000", "Priya")),
            ownerName = "Asha", preview = "Callion: Asha got a one-time code during a call",
        )
        var state by androidx.compose.runtime.mutableStateOf(two)
        compose.setContent { FamilySafetyScreen(state, FamilyActions()) }
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("guardians")
        compose.onNodeWithText("Add more").assertExists()
        compose.onNodeWithText("Send them a test text").assertExists()
        compose.onNode(androidx.compose.ui.test.hasScrollToKeyAction()).performScrollToKey("preview")
        compose.onNodeWithText("\u201CCallion: Asha got a one-time code during a call\u201D").assertExists()

        state = two.copy(guardians = (0 until com.altercall.ai.guard.GuardianAlerts.MAX_GUARDIANS).map { GuardianUi("98765%05d".format(it), "G$it") })
        compose.waitForIdle()
        assertThat(compose.onAllNodesWithTextCount("Add more")).isEqualTo(0)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(t: String) =
        onAllNodes(androidx.compose.ui.test.hasText(t)).fetchSemanticsNodes().size

    @Test fun familyIsAddedAndRemovedOnTheSamePage() {
        var picked = 0
        val removed = mutableListOf<String>()
        var state by androidx.compose.runtime.mutableStateOf(FamilyUiState(sensitivity = Sensitivity.STRICT))
        compose.setContent { FamilySafetyScreen(state, FamilyActions(onPickFamily = { picked++ }, onRemoveFamily = { removed += it.number })) }
        compose.onNodeWithText("Strict is on and nobody is on this list, so the AI answers every call.").assertExists()
        compose.onNodeWithText("Add family").performClick()
        assertThat(picked).isEqualTo(1)

        state = state.copy(family = listOf(GuardianUi("+919811100001", "Mom")))
        compose.waitForIdle()
        assertThat(compose.onAllNodesWithTextCount("Strict is on and nobody is on this list, so the AI answers every call.")).isEqualTo(0)
        compose.onNodeWithText("Mom").assertExists()
        compose.onNodeWithText("Add more family").performClick()
        assertThat(picked).isEqualTo(2)
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Remove Mom")).performClick()
        assertThat(removed).containsExactly("+919811100001")
    }

    @Test fun theFamilyPickerTakesLandlinesAndSaysWhatItIsFor() {
        val contacts = com.altercall.ai.guard.GuardianPicker.build(
            listOf(com.altercall.ai.guard.PhoneRow(1, "Home", "080 4123 4567", "Home"), com.altercall.ai.guard.PhoneRow(2, "Tax helpline", "1961", "Work")),
            emptyList(), "91", com.altercall.ai.guard.GuardianPicker::canCall,
        )
        val toggled = mutableListOf<String>()
        compose.setContent {
            GuardianPickerScreen(
                GuardianPickerUi(kind = com.altercall.presentation.ui.model.PickKind.FAMILY, access = ContactsAccess.GRANTED, contacts = contacts,
                    totalContacts = 2, max = 20, selected = listOf(PickedGuardianUi(contacts.first().numbers.single().key, "Home", "080 4123 4567"))),
                GuardianPickerActions(onToggle = { toggled += it }),
            )
        }
        compose.onNodeWithText("Choose family").assertExists()
        compose.onNodeWithText("Add 1 person").assertIsEnabled()
        compose.onNodeWithText("Not a full phone number").assertExists()
        compose.onNodeWithText("1961 · Work").performClick() // a helpline's short code is nobody's family
        assertThat(toggled).isEmpty()
        compose.onNodeWithText("080 4123 4567 · Home").performClick()
        assertThat(toggled).hasSize(1)
    }

    @Test fun strictOnShieldSaysWhoRingsAndLeadsToTheList() {
        var opened = 0
        var state by androidx.compose.runtime.mutableStateOf(com.altercall.presentation.ui.model.ShieldUiState(sensitivity = Sensitivity.STRICT, familyCount = 0))
        compose.setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.requiredHeight(3_000.dp)) {
                ShieldScreen(state, {}, {}, {}, {}, onFamily = { opened++ })
            }
        }
        val list = compose.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
        list.performScrollToNode(androidx.compose.ui.test.hasText("Nobody is on your family list yet, so the AI answers every call."))
        compose.onNodeWithText("Choose family").performClick()
        assertThat(opened).isEqualTo(1)
        state = state.copy(familyCount = 3)
        list.performScrollToNode(androidx.compose.ui.test.hasText("3 people ring directly"))
        state = state.copy(sensitivity = Sensitivity.BALANCED)
        compose.waitForIdle()
        assertThat(compose.onAllNodesWithTextCount("3 people ring directly")).isEqualTo(0)
    }
}
