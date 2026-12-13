package com.altercall.presentation.ui.screens

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.altercall.ai.LiveScreeningState
import com.altercall.ai.ScreeningStateMachine
import com.altercall.domain.CallerIntent
import com.altercall.domain.IntentResult
import com.altercall.domain.Speaker
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.model.InCallUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 1.3.0: while the assistant screens a call, the user can tap a line for it to say. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SayForMeTest {
    @get:Rule val compose = createComposeRule()

    private val live = LiveScreeningState(
        phase = LiveScreeningState.Phase.LISTENING,
        turns = listOf(
            LiveScreeningState.Turn(Speaker.AI, "Hi, this is Asha's assistant. Who's calling?", 0),
            LiveScreeningState.Turn(Speaker.CALLER, "Amazon delivery, parcel hai, gate pe hoon", 1, CallerIntent.DELIVERY),
        ),
        intent = IntentResult(CallerIntent.DELIVERY, 0.9),
    )

    private fun show(state: InCallUiState, onSay: (String, Boolean) -> Unit) = compose.setContent {
        InCallScreen(state, {}, {}, {}, {}, {}, {}, {}, {}, onSayForMe = onSay)
    }

    @Test fun tappingALineSaysItAndHidesTheLinesWhenItEndsTheCall() {
        var said: Pair<String, Boolean>? = null
        show(InCallUiState(label = "+91 98201 44120", number = "+91 98201 44120", phase = InCallPhase.AI_SCREENING, live = live)) { t, e -> said = t to e }

        compose.onNodeWithText("Please leave it at the door. Thank you!").performClick()
        assertThat(said).isEqualTo("Please leave it at the door. Thank you!" to true)
        compose.onAllNodesWithText("Say for me").assertCountEquals(0)
        compose.onNodeWithText("Take Over Call").assertExists()
    }

    @Test fun noLinesOnceTheAssistantHasRungTheUser() {
        show(InCallUiState(label = "Ravi", number = "+91 98201 44120", phase = InCallPhase.AI_ESCALATED,
            live = live.copy(resolution = ScreeningStateMachine.Resolution.ESCALATED))) { _, _ -> }
        compose.onAllNodesWithText("Say for me").assertCountEquals(0)
    }
}
