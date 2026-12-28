package com.altercall.presentation.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.altercall.domain.FontSizePreset
import com.altercall.presentation.ui.components.AppTextScale
import com.altercall.presentation.ui.model.ConferenceMemberUi
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.model.InCallUiState
import com.altercall.presentation.ui.model.NoteSaveUi
import com.altercall.presentation.ui.model.RecentNoteUi
import com.altercall.presentation.ui.model.RecentNotesUi
import com.altercall.presentation.ui.theme.AlterTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Call screen › More › Take a note, on a small phone (360 × 640 dp). Until 1.4.3 the field got only the height the call
 * controls left over, never took the cursor, and during a conference call wasn't drawn at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h640dp-xhdpi")
class CallNoteTest {

    @get:Rule val compose = createComposeRule()

    private var state by mutableStateOf(InCallUiState(label = "Priya", number = "+91 98111 00002", phase = InCallPhase.ACTIVE, elapsedLabel = "2:14", known = true, noteKey = 1))
    private var recent by mutableStateOf(RecentNotesUi(listOf(
        RecentNoteUi(11, "Priya", "Yesterday", "Sent the invoice, she pays on Monday", thisCaller = true),
        RecentNoteUi(12, "Plumber", "20 Dec", "Comes at 5, bring 500 rupees"),
    )))
    private var preset by mutableStateOf(FontSizePreset.DEFAULT)
    private val typed = mutableListOf<String>()
    private var hungUp = 0
    private var unlocks = 0
    private val opened = mutableListOf<Long>()
    private var keyboardShown = 0
    private val keyboard = object : SoftwareKeyboardController { override fun show() { keyboardShown++ }; override fun hide() = Unit }

    private fun callScreen() = compose.setContent {
        CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
            AlterTheme {
                AppTextScale(preset) {
                    InCallScreen(state, {}, {}, { hungUp++ }, {}, {}, {}, {}, {},
                        onNote = { typed += it; state = state.copy(note = it.ifBlank { null }, noteSave = NoteSaveUi.SAVING) },
                        recentNotes = recent, onUnlockNotes = { unlocks++ }, onOpenCall = { opened += it })
                }
            }
        }
    }

    private fun openNote(item: String = "Take a note") {
        compose.onNodeWithContentDescription("More").assertIsDisplayed().performClick()
        compose.onNodeWithText(item).performClick()
    }

    private val field get() = compose.onNode(hasSetTextAction())

    @Test fun moreTakeANoteIsReadyToTypeInAtOnce() {
        callScreen()
        openNote()
        field.assertIsDisplayed().assertIsFocused().assertHeightIsAtLeast(100.dp)
        assertThat(keyboardShown).isAtLeast(1)
        field.performTextInput("Send the rent receipt")
        field.assertTextContains("Send the rent receipt")
        assertThat(typed).containsExactly("Send the rent receipt")
        compose.onNodeWithText("Saving…").assertIsDisplayed()
        state = state.copy(noteSave = NoteSaveUi.SAVED)
        compose.onNodeWithText("Saved with this call").assertIsDisplayed()
        state = state.copy(noteSave = NoteSaveUi.FAILED)
        compose.onNodeWithText("Not saved yet. Callion tries again as you type and when the call ends.").assertIsDisplayed()
    }

    @Test fun itWorksInAConferenceCallOnHoldAndWithLargeText() {
        preset = FontSizePreset.LARGE
        state = state.copy(phase = InCallPhase.HOLDING, participants = (1L..5L).map { ConferenceMemberUi(it, "Person $it", canSeparate = true, canEnd = true) })
        callScreen()
        openNote()
        field.assertIsDisplayed().assertIsFocused().assertHeightIsAtLeast(100.dp)
        field.performTextInput("Budget is approved")
        assertThat(typed.last()).isEqualTo("Budget is approved")
    }

    @Test fun recentNotesAreListedThisCallerFirstAndOpenTheirCall() {
        callScreen()
        openNote()
        compose.onNodeWithText("With this caller").assertIsDisplayed()
        compose.onNodeWithText("Other calls").assertExists()
        compose.onNodeWithText("Sent the invoice, she pays on Monday").assertIsDisplayed().performClick()
        compose.onNodeWithText("Open call").performClick()
        assertThat(opened).containsExactly(11L)
    }

    @Test fun onALockedPhoneTheOldNotesStayHiddenButTypingWorks() {
        recent = RecentNotesUi(locked = true)
        callScreen()
        openNote()
        compose.onAllNodesWithText("Sent the invoice, she pays on Monday").fetchSemanticsNodes().let { assertThat(it).isEmpty() }
        compose.onNodeWithText("Unlock to see recent notes").performClick()
        assertThat(unlocks).isEqualTo(1)
        field.performTextInput("ok")
        assertThat(typed).containsExactly("ok")
    }

    @Test fun doneKeepsTheTextAndTheCallCanBeEndedFromTheNote() {
        callScreen()
        openNote()
        field.performTextInput("Ask about the deposit")
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Note for this call").assertDoesNotExist()
        openNote("Edit note")
        field.assertTextContains("Ask about the deposit")
        compose.onNodeWithContentDescription("End call").performClick()
        assertThat(hungUp).isEqualTo(1)
    }

    @Test fun theNextCallStartsWithItsOwnNote() {
        callScreen()
        openNote()
        field.performTextInput("For Priya")
        state = state.copy(label = "Rahul", note = null, noteKey = 2, noteSave = NoteSaveUi.IDLE)
        compose.waitForIdle()
        compose.onAllNodesWithText("For Priya").fetchSemanticsNodes().let { assertThat(it).isEmpty() }
        assertThat(typed).containsExactly("For Priya")
    }
}
