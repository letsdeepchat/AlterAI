package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.altercall.R
import com.altercall.domain.QuickResponses
import com.altercall.presentation.ui.model.CallSettingsUi
import com.altercall.presentation.ui.model.SettingsPage
import com.altercall.presentation.ui.model.SettingsRow
import com.altercall.presentation.ui.model.settingsRows
import com.altercall.presentation.ui.theme.AlterColors
import androidx.compose.foundation.layout.FlowRow
import com.altercall.presentation.ui.components.AppAlertDialog

/** Back arrow + title (+ optional trailing actions) used by every pushed screen. */
@Composable
fun SubScreenTopBar(title: String, onBack: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1)
        }
        actions()
    }
}

class SettingsActions(
    val onBack: () -> Unit = {},
    val onNav: (String) -> Unit = {},
    val onToggle: (String, Boolean) -> Unit = { _, _ -> },
    val onChoice: (String, Int) -> Unit = { _, _ -> },
    val onAction: (String) -> Unit = {},
    val onQuickResponses: (List<String>) -> Unit = {},
    val onFontSize: (com.altercall.domain.FontSizePreset) -> Unit = {},
)

/**
 * Phone settings hub and its sub-pages (Call Assist, General, Advanced, Management), plus
 * Messages › Settings. Each page is data from [settingsRows]; system-owned options open Android's
 * own settings screens (marked with an arrow).
 */
@Composable
fun SettingsScreen(page: SettingsPage, state: CallSettingsUi, actions: SettingsActions, contentPadding: PaddingValues = PaddingValues()) {
    var choice by remember { mutableStateOf<SettingsRow.Choice?>(null) }
    var confirm by remember { mutableStateOf<SettingsRow.Action?>(null) }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        SubScreenTopBar(if (page.titleRes != 0) stringResource(page.titleRes) else page.title, actions.onBack)
        if (page == SettingsPage.QUICK_RESPONSES) {
            QuickResponsesEditor(state.quickResponses, actions.onQuickResponses)
            return@Column
        }
        if (page == SettingsPage.FONT_SIZE) {
            FontSizePage(state.fontSize, state.elderMode, actions.onFontSize)
            return@Column
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(settingsRows(page, state)) { row ->
                SettingsRowView(row, onClick = {
                    when (row) {
                        is SettingsRow.Nav -> actions.onNav(row.id)
                        is SettingsRow.Toggle -> actions.onToggle(row.id, !row.checked)
                        is SettingsRow.Choice -> choice = row
                        is SettingsRow.Action -> if (row.destructive) confirm = row else actions.onAction(row.id)
                        is SettingsRow.FontSize -> actions.onNav(row.id)
                        else -> Unit
                    }
                }, onToggle = { v -> (row as? SettingsRow.Toggle)?.let { actions.onToggle(it.id, v) } })
            }
        }
    }
    choice?.let { c ->
        AppAlertDialog(
            onDismissRequest = { choice = null },
            title = { Text(c.title) },
            text = {
                Column {
                    c.options.forEachIndexed { i, o ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { choice = null; actions.onChoice(c.id, i) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = i == c.selected, onClick = { choice = null; actions.onChoice(c.id, i) },
                                colors = RadioButtonDefaults.colors(selectedColor = AlterColors.Emerald))
                            Text(o, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choice = null }) { Text("Cancel") } },
            containerColor = AlterColors.Card,
        )
    }
    confirm?.let { a ->
        AppAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(a.title + "?") },
            text = { Text(a.summary.orEmpty() + ". This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirm = null; actions.onAction(a.id) }) { Text("Delete", color = AlterColors.Crimson) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
            containerColor = AlterColors.Card,
        )
    }
}

@Composable
private fun SettingsRowView(row: SettingsRow, onClick: () -> Unit, onToggle: (Boolean) -> Unit) {
    when (row) {
        is SettingsRow.Header -> Text(
            row.title, style = MaterialTheme.typography.labelMedium, color = AlterColors.Emerald,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 6.dp),
        )
        is SettingsRow.Info -> Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)) {
            Icon(Icons.Filled.Info, null, tint = AlterColors.TextMuted, modifier = Modifier.size(18.dp).padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Text(row.text, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
        }
        is SettingsRow.Nav -> Line(row.title, row.summary, onClick) {
            Icon(if (row.external) Icons.AutoMirrored.Filled.OpenInNew else Icons.Filled.ChevronRight, null, tint = AlterColors.TextMuted,
                modifier = Modifier.size(if (row.external) 18.dp else 24.dp))
        }
        is SettingsRow.Toggle -> Line(row.title, row.summary, onClick) {
            Switch(checked = row.checked, onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = AlterColors.Emerald, checkedThumbColor = AlterColors.Background))
        }
        is SettingsRow.Choice -> Line(row.title, row.summary, onClick)
        is SettingsRow.Action -> Line(row.title, row.summary, onClick, titleColor = if (row.destructive) AlterColors.Crimson else AlterColors.TextPrimary)
        is SettingsRow.FontSize -> Line(stringResource(R.string.font_size_title), fontSizeLabel(row.preset), onClick) {
            Icon(Icons.Filled.ChevronRight, null, tint = AlterColors.TextMuted, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Line(
    title: String, summary: String?, onClick: () -> Unit,
    titleColor: androidx.compose.ui.graphics.Color = AlterColors.TextPrimary,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = titleColor)
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

/** Settings › Quick responses: edit, add and remove the replies offered when declining a call. */
@Composable
private fun QuickResponsesEditor(current: List<String>, onSave: (List<String>) -> Unit) {
    var items by remember(current) { mutableStateOf(current) }
    val dirty = items != current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Shown on the incoming-call screen under Message. Tap one to decline the call and text it to the caller.",
            style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(items) { i, text ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = text, onValueChange = { v -> items = items.toMutableList().also { it[i] = v.take(QuickResponses.MAX_LENGTH) } },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
                    )
                    IconButton(onClick = { items = items.toMutableList().also { it.removeAt(i) } }, enabled = items.size > 1) {
                        Icon(Icons.Filled.Delete, "Remove", tint = AlterColors.TextMuted)
                    }
                }
            }
            if (items.size < QuickResponses.MAX) item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { items = items + "" }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Add, null, tint = AlterColors.Emerald); Spacer(Modifier.width(8.dp))
                    Text("Add a response", color = AlterColors.Emerald)
                }
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = { items = QuickResponses.DEFAULTS }) { Text("Reset to defaults") }
            androidx.compose.material3.Button(onClick = { onSave(QuickResponses.sanitize(items)) }, enabled = dirty) { Text("Save") }
        }
    }
}

// ───────────────────────────── Messages › Block & filter ─────────────────────────────

data class BlockedNumberUi(val id: Long, val pattern: String, val label: String?, val series: Boolean)

class BlockFilterActions(
    val onBack: () -> Unit = {},
    val onBlock: (String) -> Unit = {},
    val onUnblock: (BlockedNumberUi) -> Unit = {},
    val onSensitivity: () -> Unit = {},
    val onDeleteSpam: () -> Unit = {},
    val onSystemBlocked: () -> Unit = {},
)

/** Blocked numbers (shared by calls and texts) and the spam filter, reached from Messages and Phone settings. */
@Composable
fun BlockFilterScreen(
    blocked: List<BlockedNumberUi>, spamCount: Int, sensitivityLabel: String, actions: BlockFilterActions,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        SubScreenTopBar("Block & filter", actions.onBack, subtitle = "For calls and texts")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    OutlinedTextField(
                        value = input, onValueChange = { input = it.take(20) }, singleLine = true, label = { Text("Block a number") },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
                    )
                    Spacer(Modifier.width(8.dp))
                    androidx.compose.material3.Button(onClick = { actions.onBlock(input); input = "" }, enabled = input.count(Char::isDigit) >= 3) { Text("Block") }
                }
            }
            item { SectionLabel("Blocked numbers · ${blocked.size}") }
            if (blocked.isEmpty()) item {
                Text("No blocked numbers. Calls and texts from numbers you block are rejected silently.",
                    style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, modifier = Modifier.padding(8.dp))
            }
            items(blocked, key = { it.id }) { b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AlterColors.Card).padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (b.series) "${b.pattern}…" else b.pattern, style = MaterialTheme.typography.bodyLarge)
                        Text((if (b.series) "Number series · " else "") + (b.label ?: "Blocked"), style = MaterialTheme.typography.bodySmall,
                            color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { actions.onUnblock(b) }) { Text("Unblock") }
                }
            }
            item { SectionLabel("Spam filter") }
            item {
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(AlterColors.Card)) {
                    Column {
                        Line("Spam sensitivity", sensitivityLabel, actions.onSensitivity)
                        Line("Delete all spam messages", when (spamCount) { 0 -> "No spam conversations"; 1 -> "1 spam conversation"; else -> "$spamCount spam conversations" },
                            actions.onDeleteSpam, titleColor = AlterColors.Crimson)
                        Line("Android's blocked numbers", "Numbers blocked in the system phone settings", actions.onSystemBlocked) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = AlterColors.TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp))
}
