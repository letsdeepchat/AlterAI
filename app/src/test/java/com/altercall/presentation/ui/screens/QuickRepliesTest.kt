package com.altercall.presentation.ui.screens

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.altercall.presentation.ui.model.MessageStatusUi
import com.altercall.presentation.ui.model.MessageUi
import com.altercall.presentation.ui.model.ThreadUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class QuickRepliesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingASuggestionFillsTheBoxWithoutSending() {
        var picked: String? = null
        var sent = false
        val state = ThreadUiState(
            key = "9876543210", title = "Mom",
            messages = listOf(MessageUi(1, "Kahan ho? Khana ready hai", "6:10 PM", outgoing = false, status = MessageStatusUi.RECEIVED)),
            quickReplies = listOf("Raste mein hoon", "10 min aur lagenge", "Bas paas mein hoon"),
        )
        compose.setContent { ThreadScreen(state, ThreadActions(onQuickReply = { picked = it }, onSend = { sent = true })) }
        compose.onNodeWithText("10 min aur lagenge").performClick()
        assertThat(picked).isEqualTo("10 min aur lagenge")
        assertThat(sent).isFalse()
    }
}
