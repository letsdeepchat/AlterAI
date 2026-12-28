package com.altercall.presentation.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.altercall.domain.FontSizePreset
import com.altercall.presentation.ui.theme.AlterTheme
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Menus, dialogs and sheets are drawn in windows of their own. Their text must follow Settings › Font size exactly like
 * the screen behind them, and change with it while they are open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class TextScalingTest {

    @get:Rule val compose = createComposeRule()

    private var preset by mutableStateOf(FontSizePreset.STANDARD)
    private var dialogOpen by mutableStateOf(true)
    /** 100 sp in pixels, as drawn in each place. */
    private val drawn = mutableMapOf<String, Float>()

    @Composable private fun Probe(where: String) {
        val px = with(LocalDensity.current) { 100.sp.toPx() }
        drawn[where] = px
        Text(where)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun show(where: String) = compose.setContent {
        AlterTheme {
            AppTextScale(preset) {
                Probe("screen")
                when (where) {
                    "menu" -> AppDropdownMenu(expanded = true, onDismissRequest = {}) { AppDropdownMenuItem(text = { Probe("menu") }, onClick = {}) }
                    "dialog" -> if (dialogOpen) AppAlertDialog(onDismissRequest = {}, confirmButton = { Probe("button") }, title = { Probe("title") }, text = { Probe("dialog") })
                    "sheet" -> AppBottomSheet(onDismissRequest = {}, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { Probe("sheet") }
                }
            }
        }
    }

    private fun followsEveryPreset(where: String, vararg places: String) {
        show(where)
        compose.waitForIdle()
        val standard = drawn.getValue("screen")
        for (p in FontSizePreset.entries) {
            preset = p
            compose.waitForIdle()
            for (place in listOf("screen") + places) assertWithMessage("$place at $p").that(drawn.getValue(place) / standard).isWithin(1e-3f).of(p.scale)
        }
    }

    @Test fun aMenuFollowsTheFontSizeWhileOpen() = followsEveryPreset("menu", "menu")

    /** Nothing changes the font size while a dialog is open, so each one is opened after the change. */
    @Test fun aDialogOpensAtTheFontSizeInUse() {
        show("dialog")
        compose.waitForIdle()
        val standard = drawn.getValue("screen")
        for (p in FontSizePreset.entries) {
            dialogOpen = false
            preset = p
            compose.waitForIdle()
            drawn.clear()
            dialogOpen = true
            compose.waitForIdle()
            for (place in listOf("title", "dialog", "button")) assertWithMessage("$place at $p").that(drawn.getValue(place) / standard).isWithin(1e-3f).of(p.scale)
        }
    }

    @Test fun aSheetFollowsTheFontSizeWhileOpen() = followsEveryPreset("sheet", "sheet")

    @Test fun menuEntriesAreTheSameSizeAsTheListsBehindThem() {
        var entry: TextUnit? = null
        var body: TextUnit? = null
        compose.setContent {
            AlterTheme {
                body = MaterialTheme.typography.bodyLarge.fontSize
                AppDropdownMenu(expanded = true, onDismissRequest = {}) { AppDropdownMenuItem(text = { entry = LocalTextStyle.current.fontSize; Text("Settings") }, onClick = {}) }
            }
        }
        compose.waitForIdle()
        assertThat(entry).isEqualTo(body)
        assertThat(body).isEqualTo(15.sp)
    }

    @Test fun standardIsExactlyThePhonesOwnTextAndAPresetIsTheSameStepAtEverySize() {
        for (phoneScale in listOf(1f, 1.15f, 1.3f)) {
            val phone = Density(2f, phoneScale)
            for (size in listOf(12.sp, 15.sp, 18.sp, 28.sp)) {
                val own = with(phone) { size.toPx() }
                assertThat(with(PresetDensity(phone, 1f)) { size.toPx() }).isEqualTo(own)
                assertThat(with(PresetDensity(phone, 1.2f)) { size.toPx() } / own).isWithin(1e-3f).of(1.2f)
                // And back: a height in dp turned into sp draws at that height again.
                with(PresetDensity(phone, 1.2f)) { assertThat(size.toDp().toSp().value).isWithin(0.02f).of(size.value) }
            }
        }
    }

    @Test fun nestedScalingIsAppliedOnce() {
        var px = 0f
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) {
                AppTextScale(FontSizePreset.LARGE) { AppTextScale(FontSizePreset.LARGE) { px = with(LocalDensity.current) { 10.sp.toPx() } } }
            }
        }
        compose.waitForIdle()
        assertThat(px).isWithin(1e-3f).of(24f)
    }

    /** Material's own menu, dialog and sheet lose the font size, so no screen may use them directly. */
    @Test fun everyMenuDialogAndSheetUsesTheScaledOnes() {
        val sources = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        val direct = Regex("""(?<![\w])(AlertDialog|BasicAlertDialog|Dialog|DropdownMenu|DropdownMenuItem|ModalBottomSheet|Popup)\(""")
        val found = sources.walk().filter { it.extension == "kt" && it.name != "TextScaling.kt" && "androidx.compose" in it.readText() }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (direct.containsMatchIn(l) && !l.trimStart().startsWith("*")) "${f.name}:${i + 1} ${l.trim()}" else null }
        }.toList()
        assertThat(found).isEmpty()
    }
}
