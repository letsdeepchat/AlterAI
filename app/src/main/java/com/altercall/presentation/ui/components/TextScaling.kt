package com.altercall.presentation.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.altercall.domain.FontSizePreset
import com.altercall.domain.TextScale
import com.altercall.presentation.ui.theme.AlterColors

/**
 * The font size preset in use. Unlike LocalDensity, it is still there inside a menu's, dialog's or sheet's window. Not
 * a static local: a window is a composition of its own, and an open one only notices a change to a value it observes.
 */
private val LocalFontSizePreset = compositionLocalOf { FontSizePreset.DEFAULT }

/**
 * The phone's own text scaling ([phone]) with every size multiplied by [factor] afterwards. Android enlarges small text
 * more than large text from about 1.03× up, so putting the preset into the font scale itself would make Large 1.19× for
 * body text but only 1.12× for titles. Multiplying the result keeps a preset the same step at every text size.
 */
@Immutable
internal data class PresetDensity(val phone: Density, val factor: Float) : Density {
    override val density: Float get() = phone.density
    override val fontScale: Float get() = phone.fontScale * factor
    override fun TextUnit.toDp(): Dp = with(phone) { this@toDp.toDp() } * factor
    override fun Dp.toSp(): TextUnit = with(phone) { (this@toSp / factor).toSp() }
}

/**
 * Settings › Font size, for everything inside [content]: the phone's font size × the preset (see [TextScale]). Changing
 * the preset rescales text at once, with no restart, because only LocalDensity changes.
 *
 * A menu, dialog or bottom sheet opens in a window of its own, where Compose starts again from the phone's font size.
 * [AppDropdownMenu], [AppAlertDialog] and [AppBottomSheet] put the preset back, so always use those: with Material's own,
 * the text stays at the phone's size while the screen behind it follows the preset.
 */
@Composable
fun AppTextScale(preset: FontSizePreset, content: @Composable () -> Unit) {
    // Always the same providers, so switching the size only rescales text. Branching here would make Compose rebuild
    // everything inside, which resets navigation back to the start screen.
    CompositionLocalProvider(LocalFontSizePreset provides preset, LocalDensity provides scaled(preset), content = content)
}

/** Applied again if this window has lost it, and never twice. */
@Composable
private fun scaled(preset: FontSizePreset): Density {
    val current = LocalDensity.current
    val phone = (current as? PresetDensity)?.phone ?: current
    return PresetDensity(phone, TextScale.factor(phone.fontScale, preset))
}

@Composable
private fun WindowTextScale(content: @Composable () -> Unit) = AppTextScale(LocalFontSizePreset.current, content)

/** Material's DropdownMenu at the app's font size. */
@Composable
fun AppDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    DropdownMenu(expanded, onDismissRequest, modifier) { val column = this; WindowTextScale { column.content() } }

/** A menu entry in the same size as the lists on the main screens (Material's default is one step smaller). */
@Composable
fun AppDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) = DropdownMenuItem(
    text = { ProvideTextStyle(MaterialTheme.typography.bodyLarge, text) },
    onClick = onClick, modifier = modifier, leadingIcon = leadingIcon, trailingIcon = trailingIcon, enabled = enabled,
)

/** Material's AlertDialog at the app's font size. */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
) = AlertDialog(
    onDismissRequest = onDismissRequest,
    confirmButton = { WindowTextScale(confirmButton) },
    modifier = modifier,
    dismissButton = dismissButton?.let { { WindowTextScale(it) } },
    icon = icon,
    // Material's dialog title is 24 sp; ours is the sub-screen title.
    title = title?.let { { WindowTextScale { ProvideTextStyle(MaterialTheme.typography.titleLarge, it) } } },
    text = text?.let { { WindowTextScale(it) } },
    containerColor = containerColor,
)

/** Material's ModalBottomSheet at the app's font size. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = AlterColors.Card,
    contentColor: Color = AlterColors.TextPrimary, // AlterColors.Card isn't a theme colour, so set the text colour too
    content: @Composable ColumnScope.() -> Unit,
) = ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState, containerColor = containerColor, contentColor = contentColor) {
    val column = this
    WindowTextScale { column.content() }
}
