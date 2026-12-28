package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.TrashItemUi
import com.altercall.presentation.ui.theme.AlterColors
import androidx.compose.foundation.layout.FlowRow
import com.altercall.presentation.ui.components.AppAlertDialog

class TrashActions(
    val onBack: () -> Unit = {},
    val onRestore: (TrashItemUi) -> Unit = {},
    val onDeleteForever: (TrashItemUi) -> Unit = {},
    val onEmpty: () -> Unit = {},
)

/** Messages › Recently deleted: conversations stay here 30 days, still encrypted, then go for good. */
@Composable
fun RecentlyDeletedScreen(items: List<TrashItemUi>, actions: TrashActions, contentPadding: PaddingValues = PaddingValues()) {
    var confirmEmpty by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Recently deleted", actions.onBack, subtitle = "Kept for 30 days, then deleted for good") {
            if (items.isNotEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Empty", color = AlterColors.Crimson) }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isEmpty()) item {
                SectionCard {
                    Text("Nothing here", style = MaterialTheme.typography.titleMedium)
                    Text("Conversations you delete appear here for 30 days so you can restore them.",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                }
            }
            items(items, key = { it.key }) { t ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(AlterColors.Card).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ContactAvatar(t.title, null, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.snippet, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${t.count} message" + (if (t.count == 1) "" else "s") + " · deleted ${t.deletedLabel} · " +
                            if (t.daysLeft <= 1) "goes today" else "${t.daysLeft} days left",
                        style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
                    )
                    // FlowRow: at large font sizes Restore drops under Delete forever instead of being squeezed.
                    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                        TextButton(onClick = { actions.onDeleteForever(t) }) {
                            Icon(Icons.Filled.DeleteForever, null, tint = AlterColors.Crimson); Spacer(Modifier.width(6.dp))
                            Text("Delete forever", color = AlterColors.Crimson)
                        }
                        OutlinedButton(onClick = { actions.onRestore(t) }) {
                            Icon(Icons.Filled.RestoreFromTrash, null); Spacer(Modifier.width(6.dp)); Text("Restore")
                        }
                    }
                }
            }
        }
    }
    if (confirmEmpty) AppAlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("Empty Recently deleted?") },
        text = { Text("All ${items.size} conversations here are deleted for good. This can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmEmpty = false; actions.onEmpty() }) { Text("Delete all", color = AlterColors.Crimson) } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } },
        containerColor = AlterColors.Card,
    )
}
