package com.altercall.presentation.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Quickreply
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Drafts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.altercall.presentation.ui.model.NudgeUi
import com.altercall.presentation.ui.model.ThreadItemUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.largeFont
import com.altercall.presentation.ui.components.cappedSp

class MessagesActions(
    val onFilter: (MessagesFilterUi) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onSearchToggle: () -> Unit = {},
    val onOpen: (ThreadItemUi) -> Unit = {},
    val onCompose: () -> Unit = {},
    val onSetDefault: () -> Unit = {},
    val onImport: () -> Unit = {},
    // Edit / Manage (long-press a conversation, or ⋮ › Edit / Manage)
    val onLongPress: (ThreadItemUi) -> Unit = {},
    val onToggleSelect: (String) -> Unit = {},
    val onSelectAll: () -> Unit = {},
    val onExitSelection: () -> Unit = {},
    val onDeleteSelected: () -> Unit = {},
    val onMarkReadSelected: () -> Unit = {},
    val onMarkUnreadSelected: () -> Unit = {},
    val onFavouriteSelected: () -> Unit = {},
    // Smart inbox (1.1.0)
    val onOpenKey: (String) -> Unit = {},
    val onDismissNudge: (String) -> Unit = {},
    val onAutoReplies: () -> Unit = {},
    val onMoney: () -> Unit = {},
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
            if (state.selecting) SelectionBar(state, actions)
            else AppHeader(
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
                MessagesFilterUi.entries.filter { f -> f == state.filter || visibleFilter(f, state) },
                state.filter, { it.label }, actions.onFilter,
                count = { f ->
                    when (f) {
                        MessagesFilterUi.ALL -> state.totalUnread.takeIf { it > 0 }
                        MessagesFilterUi.SPAM -> state.spamCount.takeIf { it > 0 }
                        MessagesFilterUi.SCHEDULED -> state.scheduledCount.takeIf { it > 0 }
                        MessagesFilterUi.FAVOURITES -> state.favouriteCount.takeIf { it > 0 }
                        else -> state.folderUnread[f]?.takeIf { it > 0 }
                    }
                },
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 6.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!state.roleHeld) item { SetupCard(state.roleAvailable, actions.onSetDefault) }
                val home = state.filter == MessagesFilterUi.ALL && state.query.isBlank() && !state.selecting
                if (home && state.autoReplyNow != null) item(key = "auto-reply") { AutoReplyBanner(state.autoReplyNow, actions.onAutoReplies) }
                if (home && state.nudges.isNotEmpty()) item(key = "nudges") { NudgesCard(state.nudges, actions.onOpenKey, actions.onDismissNudge) }
                if (state.filter == MessagesFilterUi.TRANSACTIONS && state.query.isBlank() && !state.selecting) item(key = "money") { MoneyLink(actions.onMoney) }
                if (state.threads.isEmpty()) item { EmptyCard(state, actions.onImport) }
                items(state.threads, key = { it.key }) { t ->
                    ThreadRow(
                        t, selecting = state.selecting, selected = t.key in state.selected,
                        onClick = { if (state.selecting) actions.onToggleSelect(t.key) else actions.onOpen(t) },
                        onLongClick = { if (state.selecting) actions.onToggleSelect(t.key) else actions.onLongPress(t) },
                    )
                }
            }
        }
        if (state.roleHeld && !state.selecting) {
            ExtendedFloatingActionButton(
                onClick = actions.onCompose,
                icon = { Icon(Icons.Filled.Edit, null) }, text = { Text("New message") },
                containerColor = AlterColors.Emerald, contentColor = AlterColors.Background,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }
}

/** Edit / Manage: replaces the header while conversations are ticked. */
@Composable
private fun SelectionBar(state: MessagesUiState, actions: MessagesActions) {
    val n = state.selected.size
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.onExitSelection) { Icon(Icons.Filled.Close, "Done") }
            Text(if (n == 0) "Select conversations" else "$n selected", style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = actions.onSelectAll) { Icon(Icons.Filled.SelectAll, "Select all") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SelectionAction(Icons.Filled.StarBorder, "Favourite", n > 0, AlterColors.Amber, actions.onFavouriteSelected, Modifier.weight(1f))
            SelectionAction(Icons.Filled.Drafts, "Read", n > 0, AlterColors.TextPrimary, actions.onMarkReadSelected, Modifier.weight(1f))
            SelectionAction(Icons.Filled.MarkEmailUnread, "Unread", n > 0, AlterColors.TextPrimary, actions.onMarkUnreadSelected, Modifier.weight(1f))
            SelectionAction(Icons.Filled.Delete, "Delete", n > 0, AlterColors.Crimson, actions.onDeleteSelected, Modifier.weight(1f))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectionAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, tint: Color, onClick: () -> Unit, modifier: Modifier) {
    val c = if (enabled) tint else AlterColors.TextMuted
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(AlterColors.Card).combinedClickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(20.dp))
        Text(label, color = c, style = MaterialTheme.typography.labelMedium, fontSize = cappedSp(12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                Text("Make Callion your SMS app", style = MaterialTheme.typography.titleMedium)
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
                state.filter == MessagesFilterUi.FAVOURITES -> "No favourites yet. Long-press a conversation and tap the star."
                state.filter.category != null -> "Nothing in ${state.filter.label}"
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(t: ThreadItemUi, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    // Marketing the filter caught sits in Offers: quiet like spam, but not painted as dangerous.
    val spam = t.label == SmsLabel.SPAM && t.category != com.altercall.ai.inbox.InboxCategory.PROMOTIONS
    val unread = if (t.label == SmsLabel.SPAM) 0 else t.unread // spam never shouts for attention
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) AlterColors.Emerald.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            Box(
                Modifier.size(46.dp).clip(CircleShape)
                    .background(if (selected) AlterColors.Emerald else Color.Transparent)
                    .border(2.dp, if (selected) AlterColors.Emerald else AlterColors.Outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Icons.Filled.Check, "Selected", tint = AlterColors.Background) }
        } else Avatar(t)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Medium,
                    color = if (spam) AlterColors.TextSecondary else AlterColors.TextPrimary, modifier = Modifier.weight(1f, fill = false),
                )
                if (t.favourite) { Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Star, "Favourite", tint = AlterColors.Amber, modifier = Modifier.size(16.dp)) }
                // The avatar already shows the category; at the largest font sizes the tag gives its space to the name.
                if (!largeFont()) threadPill(t)?.let { (txt, c) -> Spacer(Modifier.width(6.dp)); Pill(txt, c, Modifier.widthIn(max = 120.dp)) }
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
    val alarming = t.label == SmsLabel.SPAM && t.category != com.altercall.ai.inbox.InboxCategory.PROMOTIONS
    val (bg, fg) = when {
        alarming -> AlterColors.Crimson.copy(alpha = 0.16f) to AlterColors.Crimson
        t.isBusiness || t.category == com.altercall.ai.inbox.InboxCategory.PROMOTIONS -> AlterColors.Sky.copy(alpha = 0.16f) to AlterColors.Sky
        else -> AlterColors.Emerald.copy(alpha = 0.16f) to AlterColors.Emerald
    }
    Box(Modifier.size(46.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        when {
            alarming -> Icon(Icons.Filled.GppBad, null, tint = fg)
            t.isBusiness || t.category == com.altercall.ai.inbox.InboxCategory.PROMOTIONS -> Icon(Icons.Filled.AccountBalance, null, tint = fg, modifier = Modifier.size(22.dp))
            else -> Text(t.title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = fg, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

/** Smart folders, Scheduled and Favourites appear only when they hold something; All and Spam are always there. */
private fun visibleFilter(f: MessagesFilterUi, state: MessagesUiState): Boolean = when (f) {
    MessagesFilterUi.ALL, MessagesFilterUi.SPAM -> true
    MessagesFilterUi.SCHEDULED -> state.scheduledCount > 0
    MessagesFilterUi.FAVOURITES -> state.favouriteCount > 0
    else -> (state.folderCounts[f] ?: 0) > 0
}

/** "Needs you": up to three bills due soon or texts waiting for a reply, worked out on this phone. */
@Composable
private fun NudgesCard(nudges: List<NudgeUi>, onOpen: (String) -> Unit, onDismiss: (String) -> Unit) {
    SectionCard(Modifier.padding(bottom = 8.dp)) {
        Text("Needs you", style = MaterialTheme.typography.titleSmall, color = AlterColors.TextSecondary)
        nudges.forEach { n ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickableCompat { onOpen(n.threadKey) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (n.bill) AlterColors.Amber else AlterColors.Emerald
                Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(if (n.bill) Icons.AutoMirrored.Filled.ReceiptLong else Icons.AutoMirrored.Filled.Reply, null, tint = tint, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(n.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(n.detail, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onDismiss(n.key) }) { Icon(Icons.Filled.Close, "Dismiss", tint = AlterColors.TextMuted, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun AutoReplyBanner(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(AlterColors.Sky.copy(alpha = 0.12f))
            .combinedClickableCompat(onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Quickreply, null, tint = AlterColors.Sky, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextPrimary, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("Edit", style = MaterialTheme.typography.labelLarge, color = AlterColors.Sky)
    }
}

@Composable
private fun MoneyLink(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(AlterColors.Card)
            .combinedClickableCompat(onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.AccountBalanceWallet, null, tint = AlterColors.Emerald, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Money", style = MaterialTheme.typography.titleMedium)
            Text("Spent and received this month, read from your bank and UPI texts", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        Text("Open", style = MaterialTheme.typography.labelLarge, color = AlterColors.Emerald)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = this.combinedClickable(onClick = onClick)

/** Bank and OTP texts are tagged by smart folder ("OTP", "Bank", "Update"); other labels keep their usual tag. */
private fun threadPill(t: ThreadItemUi): Pair<String, Color>? =
    if (t.category == com.altercall.ai.inbox.InboxCategory.PROMOTIONS) "Offer" to AlterColors.TextSecondary
    else if (t.label != SmsLabel.TRANSACTIONAL) labelPill(t.label) else when (t.category) {
        com.altercall.ai.inbox.InboxCategory.OTP -> "OTP" to AlterColors.Sky
        com.altercall.ai.inbox.InboxCategory.TRANSACTIONS -> "Bank" to AlterColors.Sky
        com.altercall.ai.inbox.InboxCategory.UPDATES -> "Update" to AlterColors.Sky
        com.altercall.ai.inbox.InboxCategory.PROMOTIONS -> "Offer" to AlterColors.TextSecondary
        else -> labelPill(t.label)
    }

internal fun labelPill(label: SmsLabel?): Pair<String, Color>? = when (label) {
    SmsLabel.SPAM -> "Spam" to AlterColors.Crimson
    SmsLabel.SUSPICIOUS -> "Suspicious" to AlterColors.Amber
    SmsLabel.TRANSACTIONAL -> "Bank · OTP" to AlterColors.Sky
    SmsLabel.CLEAN, null -> null
}
