package com.altercall.presentation.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.VoiceNoteUi
import com.altercall.presentation.ui.model.VoicePlaybackUi
import com.altercall.presentation.ui.model.matchesCallFilter
import com.altercall.presentation.ui.theme.AlterTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A caller's voice note in the call history: found, played and judged without opening anything else. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h1000dp-xhdpi")
class VoiceNoteUiTest {

    @get:Rule val compose = createComposeRule()

    private val left = CallItemUi(1, "+91 98111 00004", "+91 98111 00004", "Today 2:41 PM", ScreeningDecision.SCREEN_WITH_AI, CallOutcome.MESSAGE_TAKEN,
        0.2, null, "Unknown number", null, "48s", voiceNote = VoiceNoteUi(18_200, isNew = true))
    private val plain = left.copy(id = 2, title = "Priya", outcome = CallOutcome.ALLOWED, decision = ScreeningDecision.ALLOW, voiceNote = null)
    private var state by mutableStateOf(ActivityUiState(items = listOf(left, plain)))
    private val played = mutableListOf<Long>()
    private val seeks = mutableListOf<Pair<Long, Long>>()
    private var unlocks = 0

    private fun history() = compose.setContent {
        AlterTheme { RecentsList(state, RecentsActions(onPlayVoiceNote = { played += it.id }, onSeekVoiceNote = { i, ms -> seeks += i.id to ms }, onUnlock = { unlocks++ })) }
    }

    @Test fun `the row says there is a voice note and how long, and plays it`() {
        history()
        compose.onNodeWithText("Voice note 0:18 · Today 2:41 PM").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play voice note").performClick()
        assertThat(played).containsExactly(1L)
    }

    @Test fun `the opened call has the player next to the caller's details`() {
        state = state.copy(expandedId = 1)
        history()
        compose.onNodeWithText("New").assertIsDisplayed()
        compose.onNodeWithText("0:00 / 0:18").assertIsDisplayed()
        compose.onNodeWithContentDescription("Position in the voice note").assertIsNotEnabled() // nothing to move through until it plays
        state = state.copy(voicePlayback = VoicePlaybackUi(1, playing = true, positionMs = 6_000, durationMs = 18_200))
        compose.onNodeWithText("0:06 / 0:18").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Pause voice note").onFirst().assertIsDisplayed()
        compose.onNodeWithContentDescription("Position in the voice note").assertIsEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(9_000f) }
        compose.waitForIdle()
        assertThat(seeks.single().first).isEqualTo(1L)
        assertThat(seeks.single().second.toDouble()).isWithin(200.0).of(9_000.0)
    }

    @Test fun `with the lock on it asks to unlock first`() {
        state = state.copy(expandedId = 1, vaultLocked = true)
        history()
        compose.onNodeWithText("Unlock to listen · 0:18").performClick()
        assertThat(unlocks).isEqualTo(1)
        compose.onNodeWithContentDescription("Position in the voice note").assertDoesNotExist()
    }

    @Test fun `the Voice notes filter keeps only calls with a recording`() {
        assertThat(listOf(left, plain).filter { matchesCallFilter(it, ActivityFilterUi.VOICE_NOTES) }).containsExactly(left)
        state = ActivityUiState(filter = ActivityFilterUi.VOICE_NOTES)
        history()
        compose.onNodeWithText("No voice notes yet").assertIsDisplayed()
    }
}
