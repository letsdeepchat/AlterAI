package com.altercall.presentation.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.altercall.presentation.ui.model.Tab
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class BottomBarOrderTest {

    @get:Rule val compose = createComposeRule()

    @Test fun dialerIsTheCentreTab() {
        assertThat(Tab.entries).hasSize(5)
        assertThat(Tab.entries[2]).isEqualTo(Tab.DIALER)
    }

    @Test fun bottomBarShowsTabsLeftToRightWithDialerInTheMiddleAndSelected() {
        compose.setContent { MainScaffold(selected = Tab.DIALER, onSelect = {}) { Box {} } }
        val lefts = listOf("Messages", "Shield", "Dialer", "Rules", "Vault").map {
            compose.onNodeWithText(it, useUnmergedTree = true).getBoundsInRoot().left
        }
        assertThat(lefts).isInStrictOrder()
        compose.onNodeWithText("Dialer").assertIsSelected()
    }
}
