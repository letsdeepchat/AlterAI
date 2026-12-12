package com.altercall.presentation.ui.screens

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.altercall.presentation.ui.model.BackupUiState
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class BackupScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test fun backupNeedsAMatchingPasswordOfEightOrMore() {
        var chosen: String? = null
        compose.setContent { BackupScreen(BackupUiState(onPhone = "12 texts in 3 conversations"), BackupActions(onCreate = { chosen = String(it) })) }
        compose.onNodeWithText("Create backup file").performClick()
        compose.onNodeWithText("Password").performTextInput("short")
        compose.onNodeWithText("Choose where to save").assertIsNotEnabled()
        compose.onNodeWithText("Password").performTextInput("-but-long")
        compose.onNodeWithText("Type it again").performTextInput("short-but-lon")
        compose.onNodeWithText("Doesn't match").assertExists()
        compose.onNodeWithText("Choose where to save").assertIsNotEnabled()
        compose.onNodeWithText("Type it again").performTextInput("g")
        compose.onNodeWithText("Choose where to save").assertIsEnabled().performClick()
        assertThat(chosen).isEqualTo("short-but-long")
    }

    @Test fun aWrongPasswordIsShownOnTheRestoreDialog() {
        compose.setContent { BackupScreen(BackupUiState(), BackupActions(), askRestorePassword = true, restoreError = "Wrong password, or the file was changed") }
        compose.onNodeWithText("Enter the backup password").assertExists()
        compose.onNodeWithText("Wrong password, or the file was changed").assertExists()
    }
}
