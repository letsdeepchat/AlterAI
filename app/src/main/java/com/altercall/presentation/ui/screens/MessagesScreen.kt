package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.sms.SmsLabel
import com.altercall.presentation.ui.components.AppHeader
import com.altercall.presentation.ui.components.FilterPills
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.model.MessagesFilterUi
import com.altercall.presentation.ui.model.MessagesUiState
import com.altercall.presentation.ui.model.ThreadItemUi
import com.altercall.presentation.ui.theme.AlterColors

class MessagesActions(
    val onFilter: (MessagesFilterUi) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onSearchToggle: () -> Unit = {},
    val onOpen: (ThreadItemUi) -> Unit = {},
    val onCompose: () -> Unit = {},
    val onSetDefault: () -> Unit = {},
    val onImport: () -> Unit = {},
)

/** Messages tab: encrypted SMS inbox with spam filtering, unread counts and scheduled sends. */
@Composable
fun MessagesScreen(
    state: MessagesUiState,
    actions: MessagesActions,
    menu: List<HeaderAction>,
    contentPadding: PaddingValues = PaddingValues(),
) {
    Box(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            AppHeader(
                title = "Messages",
                subtitle = when {
                    state.busy != null -> state.busy
                    state.totalUnread > 0 -> "${state.totalUnread} unread · encrypted on this phone"
                    else -> "Encrypted on this phone · offline spam filter"
                },
                searching = state.searching, query = state.query, onQuery = actions.onQuery,
                onSearchToggle = actions.onSearchToggle, actions = menu, searchHint = "Search messages",
            )
            FilterPills(
                MessagesFilterUi.entries, state.filter, { it.label }, actions.onFilter,
                count = { f ->
                    when (f) {
                        MessagesFilterUi.ALL -> state.totalUnread.takeIf { it > 0 }
                        MessagesFilterUi.SPAM -> state.spamCount.takeIf { it > 0 }
                        MessagesFilterUi.SCHEDULED -> state.scheduledCount.takeIf { it > 0 }
                        MessagesFilterUi.NON_SPAM -> null
                    }
                },
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!state.roleHeld) item { SetupCard(state.roleAvailable, actions.onSetDefault) }
                if (state.threads.isEmpty()) item { EmptyCard(state, actions.onImport) }
                items(state.threads, key = { it.key }) { ThreadRow(it) { actions.onOpen(it) } }
            }
        }
        if (state.roleHeld) {
            ExtendedFloatingActionButton(
                onClick = actions.onCompose,
                icon = { Icon(Icons.Filled.Edit, null) }, text = { Text("New message") },
                containerColor = AlterColors.Emerald, contentColor = AlterColors.Background,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
}

@Composable
private fun SetupCard(available: Boolean, onSetDefault: () -> Unit) {
    SectionCard(Modifier.padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(AlterColors.Amber.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Sms, null, tint = AlterColors.Amber)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Make CallionAI your SMS app", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (available) "Texts are filtered for spam on-device and stored encrypted. Android grants SMS access through this role only."
                    else "This device doesn't offer the SMS role (no telephony).",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                )
            }
        }
        if (available) {
            Spacer(Modifier.height(10.dp))
            Button(onClick = onSetDefault, modifier = Modifier.fillMaxWidth()) { Text("Set as default SMS app") }
        }
    }
}

@Composable
private fun EmptyCard(state: MessagesUiState, onImport: () -> Unit) {
    SectionCard {
        Text(
            when {
                state.query.isNotBlank() -> "No messages match \"${state.query}\""
                state.filter == MessagesFilterUi.SPAM -> "No spam — nice and quiet"
                state.filter == MessagesFilterUi.SCHEDULED -> "Nothing scheduled"
                else -> "No conversations yet"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (state.roleHeld && state.filter == MessagesFilterUi.ALL && state.query.isBlank()) {
            Text("Bring in your existing texts from Android's SMS store. They're copied into the encrypted database.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onImport) { Text("Import existing messages") }
        }
    }
}

@Composable
private fun ThreadRow(t: ThreadItemUi, onClick: () -> Unit) {
    val spam = t.label == SmsLabel.SPAM
    val unread = if (spam) 0 else t.unread // spam never shouts for attention
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(t)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Medium,
                    color = if (spam) AlterColors.TextSecondary else AlterColors.TextPrimary, modifier = Modifier.weight(1f, fill = false),
                )
                labelPill(t.label)?.let { (txt, c) -> Spacer(Modifier.width(6.dp)); Pill(txt, c) }
            }
            Text(
                (if (t.outgoingLast) "You: " else "") + t.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = if (unread > 0) AlterColors.TextPrimary else AlterColors.TextSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(t.timeLabel, style = MaterialTheme.typography.labelSmall, color = if (unread > 0) AlterColors.Emerald else AlterColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.scheduled > 0) Icon(Icons.Filled.Schedule, "Scheduled", tint = AlterColors.Sky, modifier = Modifier.size(16.dp))
                if (unread > 0) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier.widthIn(min = 20.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(AlterColors.Emerald).padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$unread", color = AlterColors.Background, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 12.sp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Avatar(t: ThreadItemUi) {
    val (bg, fg) = when {
        t.label == SmsLabel.SPAM -> AlterColors.Crimson.copy(alpha = 0.16f) to AlterColors.Crimson
        t.isBusiness -> AlterColors.Sky.copy(alpha = 0.16f) to AlterColors.Sky
        else -> AlterColors.Emerald.copy(alpha = 0.16f) to AlterColors.Emerald
    }
    Box(Modifier.size(46.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        when {
            t.label == SmsLabel.SPAM -> Icon(Icons.Filled.GppBad, null, tint = fg)
            t.isBusiness -> Icon(Icons.Filled.AccountBalance, null, tint = fg, modifier = Modifier.size(22.dp))
            else -> Text(t.title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = fg, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

internal fun labelPill(label: SmsLabel?): Pair<String, Color>? = when (label) {
    SmsLabel.SPAM -> "Spam" to AlterColors.Crimson
    SmsLabel.SUSPICIOUS -> "Suspicious" to AlterColors.Amber
    SmsLabel.TRANSACTIONAL -> "Bank · OTP" to AlterColors.Sky
    SmsLabel.CLEAN, null -> null
}
