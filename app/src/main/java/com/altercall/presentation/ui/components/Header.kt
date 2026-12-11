package com.altercall.presentation.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.theme.AlterColors

/**
 * Top header shared by Dialer and Messages: title (or an inline search field), a right-side
 * search icon, and a three-dot menu for bulk actions (Manage rules, Privacy audit, …).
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
) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    subtitle, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onSearchToggle) { Icon(Icons.Filled.Search, "Search", tint = AlterColors.TextPrimary) }
            extra?.invoke()
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = AlterColors.TextPrimary) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                actions.forEach { a ->
                    DropdownMenuItem(
                        text = { Text(a.label, color = if (a.destructive) AlterColors.Crimson else AlterColors.TextPrimary) },
                        onClick = { menu = false; a.onClick() },
                    )
                }
            }
        }
    }
}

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
