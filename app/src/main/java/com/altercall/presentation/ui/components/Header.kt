package com.altercall.presentation.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.theme.AlterColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Top header shared by Dialer and Messages: title (or an inline search field), a right-side
 * search icon, and a three-dot menu for bulk actions (Manage rules, Privacy audit, …).
 *
 * With [fullWidthSearch] (Dialer), the open search field takes the whole row, with no three-dot menu beside it, and
 * its hint stays on one line. Without it (Messages), the field and the menu share the row as before.
 */
@Composable
fun AppHeader(
    title: String,
    subtitle: String?,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onSearchToggle: () -> Unit,
    actions: List<HeaderAction>,
    searchHint: String = "Search",
    /** Extra icon buttons between search and the three-dot menu (e.g. Dialer › Contacts). */
    extra: (@Composable () -> Unit)? = null,
    fullWidthSearch: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (searching && fullWidthSearch) {
            PillSearchField(query, onQuery, onClose = onSearchToggle, hint = searchHint, modifier = Modifier.fillMaxWidth())
        } else {
            if (searching) {
                OutlinedTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    leadingIcon = { IconButton(onClick = onSearchToggle) { Icon(Icons.Filled.ArrowBack, "Close search") } },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear") } },
                    placeholder = { Text(searchHint) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
                )
            } else {
                // Start inset + one line: OEM system fonts (e.g. ColorOS) can draw a bold capital slightly
                // left of its box, and a large font size used to wrap/clip the title at the screen edge.
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(
                        title, style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) Text(
                        subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onSearchToggle) { Icon(Icons.Filled.Search, "Search", tint = AlterColors.TextPrimary) }
                extra?.invoke()
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = AlterColors.TextPrimary) }
                AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    actions.forEach { a ->
                        AppDropdownMenuItem(
                            text = { Text(a.label, color = if (a.destructive) AlterColors.Crimson else AlterColors.TextPrimary) },
                            onClick = { menu = false; a.onClick() },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialer's search field: a full-width pill with a back arrow, the query and a clear button. Hint and input are one
 * line at any width; the hint ends in "…" instead of wrapping when a large font or a narrow phone can't fit it, and
 * the input scrolls sideways like any single-line field. Text uses bodyLarge, so it follows Settings › Font size.
 *
 * One tap on Search is enough: the field takes focus and the keyboard opens as soon as it is on screen (see
 * [OpenKeyboardOn]). Leaving search in any way (the arrow, Back, picking a contact, another tab) disposes the field,
 * which clears focus and hides the keyboard.
 */
@Composable
private fun PillSearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit, hint: String, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    OpenKeyboardOn(focus)
    DisposableEffect(Unit) { onDispose { focusManager.clearFocus(force = true); keyboard?.hide() } }
    val shape = RoundedCornerShape(50)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = AlterColors.Card, unfocusedContainerColor = AlterColors.Card,
        focusedBorderColor = AlterColors.Emerald, unfocusedBorderColor = AlterColors.Outline,
        cursorColor = AlterColors.Emerald,
        focusedLeadingIconColor = AlterColors.TextPrimary, unfocusedLeadingIconColor = AlterColors.TextPrimary,
        focusedTrailingIconColor = AlterColors.TextSecondary, unfocusedTrailingIconColor = AlterColors.TextSecondary,
        focusedPlaceholderColor = AlterColors.TextMuted, unfocusedPlaceholderColor = AlterColors.TextMuted,
    )
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = AlterColors.TextPrimary)
    BasicTextField(
        value = query, onValueChange = onQuery,
        singleLine = true, maxLines = 1,
        textStyle = textStyle,
        cursorBrush = SolidColor(AlterColors.Emerald),
        interactionSource = interaction,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = modifier.heightIn(min = 48.dp).focusRequester(focus),
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = query, innerTextField = inner, enabled = true, singleLine = true,
                visualTransformation = VisualTransformation.None, interactionSource = interaction,
                placeholder = { Text(hint, style = textStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Close search") } },
                trailingIcon = if (query.isEmpty()) null else {
                    { IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, "Clear") } }
                },
                colors = colors,
                // 48 dp tall instead of the default 56 dp, so the pill sits neatly above the filter pills.
                contentPadding = OutlinedTextFieldDefaults.contentPadding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(enabled = true, isError = false, interactionSource = interaction, colors = colors, shape = shape)
                },
            )
        },
    )
}

/**
 * Focuses the field that [focus] is attached to and brings up the keyboard, once, when this enters the screen.
 *
 * Android drops a keyboard request made too early: before the field is laid out and attached, or while the window
 * itself has no focus yet (another window, such as a menu, is still closing). So this waits for both, and asks again
 * if the keyboard still isn't up a moment later.
 */
@Composable
fun OpenKeyboardOn(focus: FocusRequester) {
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    val window = LocalWindowInfo.current
    val ime = WindowInsets.ime
    val density by rememberUpdatedState(LocalDensity.current)
    LaunchedEffect(focus) {
        withFrameNanos { } // after the first frame: laid out and attached
        withTimeoutOrNull(WINDOW_FOCUS_MS) { snapshotFlow { window.isWindowFocused }.first { it } }
        repeat(KEYBOARD_TRIES) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
            delay(KEYBOARD_WAIT_MS)
            if (ime.getBottom(density) > 0) return@LaunchedEffect
        }
    }
}

private const val WINDOW_FOCUS_MS = 1_000L
private const val KEYBOARD_TRIES = 3
private const val KEYBOARD_WAIT_MS = 150L

/** Horizontal filter pills (All · Non-spam · Spam · …) with optional counts. */
@Composable
fun <T> FilterPills(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    count: (T) -> Int? = { null },
) {
    // Keep the selected pill in view (e.g. Recordings, chosen from the end of a long row).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val index = options.indexOf(selected)
    androidx.compose.runtime.LaunchedEffect(index) { if (index > 0) listState.animateScrollToItem((index - 1).coerceAtLeast(0)) }
    LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(options) { o ->
            val n = count(o)
            val isSpam = label(o) == "Spam"
            val accent = if (isSpam) AlterColors.Crimson else AlterColors.Emerald
            FilterChip(
                selected = selected == o, onClick = { onSelect(o) },
                label = { Text(if (n != null && n > 0) "${label(o)} · $n" else label(o)) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = AlterColors.Card, labelColor = AlterColors.TextSecondary,
                    selectedContainerColor = accent.copy(alpha = 0.2f), selectedLabelColor = accent,
                ),
            )
        }
    }
}
