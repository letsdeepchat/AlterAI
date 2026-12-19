package com.altercall.presentation.ui.screens

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.altercall.domain.CallOutcome
import com.altercall.domain.FontSizePreset
import com.altercall.domain.ScreeningDecision
import com.altercall.presentation.ui.components.AppTextScale
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.model.MessagesUiState
import com.altercall.presentation.ui.theme.AlterTheme
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Dialer: the keypad folds away when the call history is scrolled, and search is a full-width, one-line field.
 * A 360 dp wide phone at xhdpi (2 px per dp); tall, so the call history shows well above the open keypad.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w360dp-h1000dp-xhdpi")
class DialerHomeScreenTest {

    @get:Rule val compose = createComposeRule()

    private val calls = (1L..40L).map { i ->
        CallItemUi(i, "Caller $i", "+91 98765 4${i.toString().padStart(4, '0')}", "Today 9:${(i % 60).toString().padStart(2, '0')} AM",
            ScreeningDecision.ALLOW, CallOutcome.ALLOWED, 0.0, null, "Saved contact", null, "1m 0${i % 10}s")
    }
    private val menu = listOf(HeaderAction("Settings") {}, HeaderAction("Blocked numbers") {})

    private var preset by mutableStateOf(FontSizePreset.DEFAULT)
    private var systemScale by mutableStateOf(1f)

    /** Counts what the screen asks of the soft keyboard (Robolectric has no real one). */
    private class FakeKeyboard : SoftwareKeyboardController {
        var shows = 0
        var hides = 0
        override fun show() { shows++ }
        override fun hide() { hides++ }
    }
    private val keyboard = FakeKeyboard()

    /** The Dialer as AppNavHost wires it: keypad and search state hoisted, keypad open by default. */
    private fun dialer(startSearching: Boolean = false) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, systemScale), LocalSoftwareKeyboardController provides keyboard) {
                AlterTheme {
                    AppTextScale(preset, elder = false) {
                        var keypadOpen by remember { mutableStateOf(true) }
                        var searching by remember { mutableStateOf(startSearching) }
                        var query by remember { mutableStateOf("") }
                        DialerHomeScreen(
                            keypadOpen = keypadOpen, onKeypadOpen = { keypadOpen = it },
                            searching = searching, onSearchToggle = { searching = !searching; if (!searching) query = "" },
                            keypad = DialerUiState(), keypadActions = KeypadActions(),
                            recents = ActivityUiState(ActivityFilterUi.ALL, calls, query = query), recentsActions = RecentsActions(onQuery = { query = it }),
                            menu = menu,
                        )
                    }
                }
            }
        }
    }

    private fun keypadShown() {
        compose.onNodeWithContentDescription("Hide keypad").assertExists()
        compose.onNodeWithContentDescription("Open keypad").assertDoesNotExist()
    }

    private fun keypadHidden() {
        compose.onNodeWithContentDescription("Hide keypad").assertDoesNotExist()
        compose.onNodeWithContentDescription("Open keypad").assertIsDisplayed()
    }

    /** The call history (the only vertical list; the filter pills scroll sideways). */
    private fun list() = compose.onNode(hasScrollAction() and SemanticsMatcher("scrolls vertically") {
        SemanticsProperties.VerticalScrollAxisRange in it.config
    })

    // Drags stay in the top 250 dp of the list, which the open keypad (about 380 dp, at the bottom) never covers.
    private fun dragListUp(durationMillis: Long = 300) = list().performTouchInput {
        swipe(Offset(centerX, top + 480f), Offset(centerX, top + 40f), durationMillis)
    }

    private fun dragListDown() = list().performTouchInput { swipe(Offset(centerX, top + 40f), Offset(centerX, top + 480f), 300) }

    @Test fun keypadIsOpenByDefault() {
        dialer()
        keypadShown()
    }

    @Test fun scrollingTheCallHistoryFoldsTheKeypadAway() {
        dialer()
        dragListUp()
        compose.waitForIdle()
        keypadHidden()
    }

    @Test fun draggingTheCallHistoryTheOtherWayAlsoFoldsIt() {
        dialer()
        dragListDown()
        compose.waitForIdle()
        keypadHidden()
    }

    @Test fun theDialPadButtonBringsTheKeypadBackAndScrollingFoldsItAgain() {
        dialer()
        dragListUp(durationMillis = 80) // a quick flick, so the list flings on
        compose.waitForIdle()
        keypadHidden()
        compose.onNodeWithContentDescription("Open keypad").performClick()
        compose.waitForIdle()
        keypadShown()
        // Nothing is left stuck after the first time.
        dragListUp()
        compose.waitForIdle()
        keypadHidden()
    }

    @Test fun tappingARowOrASidewaysSwipeLeavesTheKeypadOpen() {
        dialer()
        compose.onNodeWithText("Caller 1").performClick()
        list().performTouchInput { swipe(Offset(right - 40f, top + 300f), Offset(left + 40f, top + 300f), 300) }
        compose.waitForIdle()
        keypadShown()
    }

    @Test fun keypadKeysStillDial() {
        var typed = ""
        compose.setContent {
            AlterTheme {
                DialerHomeScreen(
                    keypadOpen = true, onKeypadOpen = {}, searching = false, onSearchToggle = {},
                    keypad = DialerUiState(), keypadActions = KeypadActions(onDigit = { typed += it }),
                    recents = ActivityUiState(ActivityFilterUi.ALL, calls), recentsActions = RecentsActions(), menu = menu,
                )
            }
        }
        compose.onNodeWithText("5").performClick()
        compose.onNodeWithText("0").performClick()
        assertThat(typed).isEqualTo("50")
    }

    @Test fun onlyTheUsersOwnVerticalDragFoldsIt() {
        var open by mutableStateOf(true)
        var hides = 0
        lateinit var hook: NestedScrollConnection
        compose.setContent { hook = rememberHideOnScroll(open) { hides++ } }
        compose.waitForIdle()
        // A fling still running after the finger lifted, a sideways drag, no movement: ignored.
        assertThat(hook.onPreScroll(Offset(0f, -12f), NestedScrollSource.SideEffect)).isEqualTo(Offset.Zero)
        hook.onPreScroll(Offset(-30f, 2f), NestedScrollSource.UserInput)
        hook.onPreScroll(Offset.Zero, NestedScrollSource.UserInput)
        assertThat(hides).isEqualTo(0)
        // The finger moving the list: folds it, and never takes any of the scroll from the list.
        assertThat(hook.onPreScroll(Offset(0f, -12f), NestedScrollSource.UserInput)).isEqualTo(Offset.Zero)
        assertThat(hides).isEqualTo(1)
        // Once the keypad is folded, scrolling does nothing more.
        open = false
        compose.waitForIdle()
        hook.onPreScroll(Offset(0f, 20f), NestedScrollSource.UserInput)
        assertThat(hides).isEqualTo(1)
    }

    @Test fun searchFieldTakesTheWholeRowWithNoThreeDotMenu() {
        dialer(startSearching = true)
        compose.onNodeWithContentDescription("More").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close search").assertIsDisplayed()
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        // The screen's 16 dp padding on each side (32 px), give or take a pixel.
        assertThat(field.left - root.left).isWithin(2f).of(32f)
        assertThat(root.right - field.right).isWithin(2f).of(32f)
        // Closing search brings back the title, the search and contacts buttons and the menu.
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.onNodeWithText("Dialer").assertIsDisplayed()
        compose.onNodeWithContentDescription("More").assertIsDisplayed()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
    }

    @Test fun oneTapOnSearchFocusesTheFieldAndOpensTheKeyboard() {
        dialer()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
        assertThat(keyboard.shows).isAtLeast(1)
        // Typing goes straight into the field, no second tap.
        compose.onNode(hasSetTextAction()).performTextInput("Ravi")
        compose.onNode(hasSetTextAction()).assert(hasText("Ravi"))
    }

    @Test fun closingSearchClearsFocusAndHidesTheKeyboard() {
        dialer()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        val hidesBefore = keyboard.hides
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        // No text field keeps focus. (Robolectric's window isn't in touch mode, so Android may hand focus to the first
        // chip, as it would with a D-pad; on a touch screen nothing is focused.)
        compose.onNode(isFocused() and hasSetTextAction()).assertDoesNotExist()
        assertThat(keyboard.hides).isGreaterThan(hidesBefore)
        // And it opens focused again the next time.
        compose.onNodeWithContentDescription("Search").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test fun searchHintFitsOnOneLineAtTheDefaultSize() {
        dialer(startSearching = true)
        val layout = hintLayout()
        assertThat(layout.lineCount).isEqualTo(1)
        assertThat(layout.isLineEllipsized(0)).isFalse()
    }

    @Test fun searchHintNeverWrapsAtAnyFontSize() {
        dialer(startSearching = true)
        // Phone font 100 %, 130 % and 200 %, with each Callion preset.
        for (system in listOf(1f, 1.3f, 2f)) for (p in FontSizePreset.entries) {
            systemScale = system
            preset = p
            compose.waitForIdle()
            assertThat(hintLayout().lineCount).isEqualTo(1)
        }
    }

    @Test fun messagesSearchStillHasItsMenu() {
        compose.setContent { AlterTheme { MessagesScreen(MessagesUiState(searching = true), MessagesActions(), menu) } }
        compose.onNodeWithContentDescription("Close search").assertIsDisplayed()
        compose.onNodeWithContentDescription("More").assertIsDisplayed()
    }

    /** The hint's own text layout (unmerged: the field's merged node would report the empty input's layout). */
    private fun hintLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Search calls & contacts", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }
}
