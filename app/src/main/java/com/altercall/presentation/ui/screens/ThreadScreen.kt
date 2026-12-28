package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.model.ContactGroupUi
import com.altercall.presentation.ui.model.PickerTab
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.sms.SmsLabel
import com.altercall.ai.sms.SmsSegments
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.model.ContactPickerUi
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.MessageStatusUi
import com.altercall.presentation.ui.model.MessageUi
import com.altercall.presentation.ui.model.ScheduleOption
import com.altercall.presentation.ui.model.ThreadUiState
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.largeFont
import com.altercall.presentation.ui.components.AppDropdownMenuItem
import com.altercall.presentation.ui.components.AppDropdownMenu
import com.altercall.presentation.ui.components.AppAlertDialog
import com.altercall.presentation.ui.components.AppBottomSheet

class ThreadActions(
    val onBack: () -> Unit = {},
    val onDraft: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSchedule: (ScheduleOption) -> Unit = {},
    val onRetry: (Long) -> Unit = {},
    val onSendNow: (Long) -> Unit = {},
    val onCancelScheduled: (Long) -> Unit = {},
    val onCall: () -> Unit = {},
    val onMarkSpam: () -> Unit = {},
    val onNotSpam: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onRecipient: (String) -> Unit = {},
    val onPickRecipient: (ContactUi) -> Unit = {},
    val onOpenContacts: () -> Unit = {},
    val onCloseContacts: () -> Unit = {},
    val onContactsQuery: (String) -> Unit = {},
    val onGrantContacts: () -> Unit = {},
    // 1.0.6: recipient chips, the + picker (Contacts / Groups tabs) and share-a-contact
    val onRemoveRecipient: (ContactUi) -> Unit = {},
    val onAddRecipientText: () -> Unit = {},
    val onPickerTab: (PickerTab) -> Unit = {},
    val onPickerToggle: (ContactUi) -> Unit = {},
    val onPickerToggleGroup: (ContactGroupUi) -> Unit = {},
    val onPickerDone: () -> Unit = {},
    val onCreateGroup: (String) -> Unit = {},
    val onDeleteGroup: (ContactGroupUi) -> Unit = {},
    val onShareContact: () -> Unit = {},
    // 1.0.9 Scam Guard
    val onReveal: (Long) -> Unit = {},
    val onReport: (com.altercall.ai.guard.ReportTarget) -> Unit = {},
    // 1.3.0: a suggested reply goes into the box for the user to edit or send
    val onQuickReply: (String) -> Unit = {},
)

/** One conversation. Links are never auto-linked: text is plain, so a smishing URL can't be tapped by accident. */
@Composable
fun ThreadScreen(
    state: ThreadUiState,
    actions: ThreadActions,
    contentPadding: PaddingValues = PaddingValues(),
    picker: ContactPickerUi? = null,
) {
    if (picker != null) ContactPickerSheet(picker, actions)
    var reporting by remember { mutableStateOf(false) }
    var revealId by remember { mutableStateOf<Long?>(null) }
    var riskExpanded by remember { mutableStateOf(false) }
    if (reporting) ReportSheet(state.title, state.reportsMade, onPick = { reporting = false; actions.onReport(it) }, onDismiss = { reporting = false })
    revealId?.let { id ->
        AppAlertDialog(
            onDismissRequest = { revealId = null },
            title = { Text("Show the hidden code?") },
            text = { Text("This code arrived while you were on a call with an unknown number. Show it only if you asked for it yourself. Never read it to a caller.") },
            confirmButton = { TextButton(onClick = { revealId = null; actions.onReveal(id) }) { Text("Show code") } },
            dismissButton = { TextButton(onClick = { revealId = null }) { Text("Keep hidden") } },
        )
    }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        TopBar(state, actions, onReport = { reporting = true })
        if (state.isNew) Recipient(state, actions)
        val risk = state.risk
        if (risk != null) {
            RiskCard(
                risk, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).clickable { riskExpanded = !riskExpanded },
                title = if (state.label == SmsLabel.SPAM) "Likely spam · ${risk.level.label}" else risk.level.label,
                compact = !riskExpanded,
                onReport = { reporting = true }.takeIf { risk.level >= com.altercall.ai.guard.RiskLevel.MEDIUM || state.label == SmsLabel.SPAM },
                trailing = if (state.label == SmsLabel.SPAM) ({ TextButton(onClick = actions.onNotSpam) { Text("Not spam") } }) else null,
            )
        } else if (state.label == SmsLabel.SPAM || state.label == SmsLabel.SUSPICIOUS) SpamBanner(state, actions.onNotSpam)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            reverseLayout = true,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.messages.asReversed(), key = { it.id }) { m -> Bubble(m, actions, onAskReveal = { revealId = it }) }
        }
        Composer(state, actions)
    }
}

@Composable
private fun TopBar(state: ThreadUiState, actions: ThreadActions, onReport: () -> Unit = {}) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(AlterColors.Card).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onBack) { Icon(Icons.Filled.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text(if (state.isNew) "New message" else state.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            state.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1) }
        }
        if (!state.isNew) {
            if (state.canCall) IconButton(onClick = actions.onCall) { Icon(Icons.Filled.Call, "Call", tint = AlterColors.Emerald) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (state.label == SmsLabel.SPAM) AppDropdownMenuItem(text = { Text("Not spam") }, onClick = { menu = false; actions.onNotSpam() })
                    else AppDropdownMenuItem(text = { Text("Mark as spam & block") }, onClick = { menu = false; actions.onMarkSpam() })
                    AppDropdownMenuItem(text = { Text("Report scam or spam…") }, onClick = { menu = false; onReport() })
                    AppDropdownMenuItem(text = { Text("Delete conversation", color = AlterColors.Crimson) }, onClick = { menu = false; actions.onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Recipient(state: ThreadUiState, actions: ThreadActions) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        if (state.recipients.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                state.recipients.forEach { c -> RecipientChip(c) { actions.onRemoveRecipient(c) } }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.recipient, onValueChange = actions.onRecipient, singleLine = true,
                label = { Text(if (state.recipients.isEmpty()) "To: name or number" else "Add another name or number") },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { actions.onAddRecipientText() }),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
            )
            Spacer(Modifier.width(8.dp))
            // The + action button: opens the Contacts / Groups picker (multi-select).
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(AlterColors.Emerald).clickable(onClick = actions.onOpenContacts),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, "Add recipients from contacts or groups", tint = AlterColors.Background, modifier = Modifier.size(28.dp)) }
        }
        state.suggestions.take(5).forEach { c ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { actions.onPickRecipient(c) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ContactAvatar(c.name, c.photoUri, 32.dp)
                Spacer(Modifier.width(10.dp))
                Column { Text(c.name); Text(c.number, color = AlterColors.TextSecondary, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun RecipientChip(c: ContactUi, onRemove: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(AlterColors.Emerald.copy(alpha = 0.16f))
            .border(1.dp, AlterColors.Emerald.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(start = 4.dp, end = 2.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(c.name, c.photoUri, 24.dp)
        Spacer(Modifier.width(6.dp))
        Text(c.name.takeIf { it != c.number } ?: c.number, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        Box(Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Close, "Remove ${c.name}", tint = AlterColors.TextSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun SpamBanner(state: ThreadUiState, onNotSpam: () -> Unit) {
    val spam = state.label == SmsLabel.SPAM
    val c = if (spam) AlterColors.Crimson else AlterColors.Amber
    Row(
        Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(14.dp)).background(c.copy(alpha = 0.12f))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.GppMaybe, null, tint = c)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(if (spam) "Likely spam" else "Be careful with this message", fontWeight = FontWeight.SemiBold, color = c)
            Text((state.labelReason ?: "Flagged by the on-device filter") + ". Links aren't clickable here.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            if (spam && largeFont()) TextButton(onClick = onNotSpam, contentPadding = PaddingValues(0.dp)) { Text("Not spam") }
        }
        if (spam && !largeFont()) TextButton(onClick = onNotSpam) { Text("Not spam") }
    }
}

@Composable
private fun Bubble(m: MessageUi, actions: ThreadActions, onAskReveal: (Long) -> Unit = {}) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
        m.dayLabel?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp))
        }
        val scheduled = m.status == MessageStatusUi.SCHEDULED
        val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (m.outgoing) 18.dp else 4.dp, bottomEnd = if (m.outgoing) 4.dp else 18.dp)
        val bg = when {
            scheduled -> AlterColors.Sky.copy(alpha = 0.10f)
            m.status == MessageStatusUi.FAILED -> AlterColors.Crimson.copy(alpha = 0.14f)
            m.outgoing -> AlterColors.Emerald.copy(alpha = 0.22f)
            else -> AlterColors.CardHigh
        }
        Box(
            Modifier.widthIn(max = 300.dp).clip(shape).background(bg)
                .then(if (scheduled) Modifier.border(1.dp, AlterColors.Sky.copy(alpha = 0.5f), shape) else Modifier)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (m.status == MessageStatusUi.MMS) Row {
                Icon(Icons.Filled.AttachFile, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(m.body, fontStyle = FontStyle.Italic, color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            } else Text(m.body, style = MaterialTheme.typography.bodyLarge)
        }
        if (m.guarded) Row(
            Modifier.padding(horizontal = 6.dp, vertical = 2.dp).clip(RoundedCornerShape(8.dp)).clickable { onAskReveal(m.id) }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.GppMaybe, null, tint = AlterColors.Amber, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text("Code hidden by Scam Guard (arrived during a call with an unknown number) · Show", fontSize = 12.sp, color = AlterColors.Amber)
        }
        // FlowRow so "Send now" / "Cancel" wrap to a new line at large font sizes instead of being squeezed letter by letter.
        FlowRow(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            when (m.status) {
                MessageStatusUi.SCHEDULED -> {
                    Icon(Icons.Filled.Schedule, null, tint = AlterColors.Sky, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Scheduled · ${m.timeLabel}", fontSize = 12.sp, color = AlterColors.Sky)
                    Spacer(Modifier.width(8.dp))
                    Text("Send now", fontSize = 12.sp, color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { actions.onSendNow(m.id) })
                    Spacer(Modifier.width(10.dp))
                    Text("Cancel", fontSize = 12.sp, color = AlterColors.TextSecondary, modifier = Modifier.clickable { actions.onCancelScheduled(m.id) })
                }
                MessageStatusUi.FAILED -> {
                    Icon(Icons.Filled.ErrorOutline, null, tint = AlterColors.Crimson, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Not sent · Tap to retry", fontSize = 12.sp, color = AlterColors.Crimson, modifier = Modifier.clickable { actions.onRetry(m.id) })
                }
                MessageStatusUi.DELIVERED -> {
                    Text(m.timeLabel, fontSize = 12.sp, color = AlterColors.TextMuted)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.DoneAll, "Delivered", tint = AlterColors.Emerald, modifier = Modifier.size(13.dp))
                }
                MessageStatusUi.SENDING -> Text("Sending…", fontSize = 12.sp, color = AlterColors.TextMuted)
                else -> Text(m.timeLabel, fontSize = 12.sp, color = AlterColors.TextMuted)
            }
        }
    }
}

@Composable
private fun Composer(state: ThreadUiState, actions: ThreadActions) {
    var scheduleMenu by remember { mutableStateOf(false) }
    var plusMenu by remember { mutableStateOf(false) }
    val hasRecipient = !state.isNew || state.recipients.isNotEmpty() || state.recipient.isNotBlank()
    val canSend = state.roleHeld && state.draft.isNotBlank() && hasRecipient
    Column(Modifier.fillMaxWidth().background(AlterColors.Card).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (!state.roleHeld) {
            Text("Set Callion as the default SMS app to send messages.", style = MaterialTheme.typography.bodySmall,
                color = AlterColors.Amber, modifier = Modifier.padding(bottom = 6.dp, start = 4.dp))
        }
        if (state.quickReplies.isNotEmpty()) QuickReplies(state.quickReplies, actions.onQuickReply)
        if (state.isNew && state.recipients.size > 1) {
            Text("Sends a separate text to each of the ${state.recipients.size} people", style = MaterialTheme.typography.bodySmall,
                color = AlterColors.TextSecondary, modifier = Modifier.padding(bottom = 6.dp, start = 4.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            // + : attachment / action button (recipients, share a contact, schedule)
            Box {
                Box(
                    Modifier.padding(bottom = 4.dp, end = 6.dp).size(44.dp).clip(CircleShape)
                        .background(if (state.roleHeld) AlterColors.Emerald.copy(alpha = 0.18f) else AlterColors.Outline)
                        .clickable(enabled = state.roleHeld) { plusMenu = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Add, "Attach or more actions", tint = if (state.roleHeld) AlterColors.Emerald else AlterColors.TextMuted) }
                AppDropdownMenu(expanded = plusMenu, onDismissRequest = { plusMenu = false }) {
                    if (state.isNew) AppDropdownMenuItem(
                        text = { Text("Add recipients") }, leadingIcon = { Icon(Icons.Filled.GroupAdd, null) },
                        onClick = { plusMenu = false; actions.onOpenContacts() },
                    )
                    AppDropdownMenuItem(
                        text = { Text("Share a contact") }, leadingIcon = { Icon(Icons.Filled.Contacts, null) },
                        onClick = { plusMenu = false; actions.onShareContact() },
                    )
                    AppDropdownMenuItem(
                        text = { Text("Schedule send") }, leadingIcon = { Icon(Icons.Filled.Schedule, null) }, enabled = canSend,
                        onClick = { plusMenu = false; scheduleMenu = true },
                    )
                }
                AppDropdownMenu(expanded = scheduleMenu, onDismissRequest = { scheduleMenu = false }) {
                    Text("Schedule send", style = MaterialTheme.typography.labelLarge, color = AlterColors.TextSecondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    ScheduleOption.entries.forEach { o ->
                        AppDropdownMenuItem(text = { Text(o.label) }, onClick = { scheduleMenu = false; actions.onSchedule(o) })
                    }
                }
            }
            OutlinedTextField(
                value = state.draft, onValueChange = actions.onDraft, maxLines = 5,
                placeholder = { Text("Text message") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(22.dp),
                enabled = state.roleHeld,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Background, focusedContainerColor = AlterColors.Background),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                Modifier.padding(bottom = 4.dp).size(48.dp).clip(CircleShape)
                    .background(if (canSend) AlterColors.Emerald else AlterColors.Outline)
                    .clickable(enabled = canSend, onClick = actions.onSend),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Send, "Send", tint = AlterColors.Background) }
        }
        if (state.draft.isNotEmpty()) {
            val seg = SmsSegments.of(state.draft)
            Text(
                "${seg.remaining} left · ${seg.parts} SMS" + if (seg.unicode) " · Unicode" else "",
                fontSize = 12.sp, color = AlterColors.TextMuted, modifier = Modifier.padding(start = 56.dp, top = 2.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        if (state.label == SmsLabel.TRANSACTIONAL) Pill("Bank / OTP sender · kept on this phone only", AlterColors.Sky)
    }
}

/** Suggested replies, worked out on the phone. A tap fills the box; nothing is sent until the user taps Send. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickReplies(replies: List<String>, onPick: (String) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(start = 2.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        replies.forEach { r ->
            Box(
                Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, AlterColors.Emerald.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                    .clickable(onClickLabel = "Use this reply") { onPick(r) }.padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Text(r, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextPrimary) }
        }
    }
}

/**
 * The + sheet: Contacts (every number in the phone's contacts, with photos, multi-select) and Groups
 * (groups created in Callion plus the phone's own contact labels). Contacts are read on demand and
 * held only in memory (see ContactsDirectory); Callion groups live in the encrypted messages store.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ContactPickerSheet(p: ContactPickerUi, actions: ThreadActions) {
    var newGroup by remember { mutableStateOf<String?>(null) }
    AppBottomSheet(
        onDismissRequest = actions.onCloseContacts,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AlterColors.Card,
        contentColor = AlterColors.TextPrimary, // AlterColors.Card isn't a theme colour, so set the text colour too
    ) {
        ContactPickerContent(p, actions, newGroup) { newGroup = it }
    }
}

/** Body of the picker sheet; separate so the screenshot renderer can draw it without a window. */
@Composable
fun ContactPickerContent(p: ContactPickerUi, actions: ThreadActions, newGroup: String? = null, onNewGroup: (String?) -> Unit = {}) {
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (p.total > 0 && !p.loading && p.tab == PickerTab.CONTACTS) Text(
                if (p.query.isBlank()) "${p.total} contacts" else "${p.contacts.size} of ${p.total}",
                style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
            )
            IconButton(onClick = actions.onCloseContacts) { Icon(Icons.Filled.Close, "Close") }
        }
        if (p.needsPermission) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Allow Callion to read your contacts to pick recipients. They stay on this phone and are never stored by Callion.",
                style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = actions.onGrantContacts) { Text("Allow contacts") }
            return@Column
        }
        if (p.multi) {
            TabRow(selectedTabIndex = p.tab.ordinal, containerColor = AlterColors.Card, contentColor = AlterColors.Emerald) {
                PickerTab.entries.forEach { t ->
                    Tab(selected = p.tab == t, onClick = { actions.onPickerTab(t) },
                        text = { Text(if (t == PickerTab.GROUPS && p.groups.isNotEmpty()) "${t.label} · ${p.groups.size}" else t.label) },
                        selectedContentColor = AlterColors.Emerald, unselectedContentColor = AlterColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        when (p.tab) {
            PickerTab.CONTACTS -> PickerContacts(p, actions, Modifier.weight(1f))
            PickerTab.GROUPS -> PickerGroups(p, actions, newGroup, onNewGroup, Modifier.weight(1f))
        }
        if (p.multi) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (p.selected.isEmpty()) "Tick people or a group" else "${p.selected.size} selected",
                    color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                )
                Button(onClick = actions.onPickerDone, enabled = p.selected.isNotEmpty()) {
                    Text(if (p.selected.isEmpty()) "Add" else "Add ${p.selected.size}")
                }
            }
        }
    }
}

@Composable
private fun PickerContacts(p: ContactPickerUi, actions: ThreadActions, modifier: Modifier) {
    Column(modifier) {
        OutlinedTextField(
            value = p.query, onValueChange = actions.onContactsQuery, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (p.query.isNotEmpty()) IconButton(onClick = { actions.onContactsQuery("") }) { Icon(Icons.Filled.Close, "Clear") } },
            placeholder = { Text("Search name or number") },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.CardHigh, focusedContainerColor = AlterColors.CardHigh),
        )
        Spacer(Modifier.height(8.dp))
        when {
            p.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            p.contacts.isEmpty() -> Text(
                if (p.query.isBlank()) "No contacts with a phone number" else "No contact matches \"${p.query}\"",
                style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, modifier = Modifier.padding(vertical = 16.dp),
            )
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                items(p.contacts, key = { "${it.id}:${it.number}" }) { c ->
                    val ticked = c.number in p.selected
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (ticked) AlterColors.Emerald.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { actions.onPickerToggle(c) }.padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ContactAvatar(c.name, c.photoUri, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            Text(c.number, color = AlterColors.TextSecondary, fontSize = 13.sp)
                        }
                        if (p.multi) Checkbox(checked = ticked, onCheckedChange = { actions.onPickerToggle(c) },
                            colors = CheckboxDefaults.colors(checkedColor = AlterColors.Emerald, checkmarkColor = AlterColors.Background))
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerGroups(p: ContactPickerUi, actions: ThreadActions, newGroup: String?, onNewGroup: (String?) -> Unit, modifier: Modifier) {
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            if (newGroup == null) {
                OutlinedButton(onClick = { onNewGroup("") }, enabled = p.selected.size >= 2, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.GroupAdd, null); Spacer(Modifier.width(8.dp))
                    Text(if (p.selected.size >= 2) "Create group from ${p.selected.size} selected" else "Create group (tick 2 or more contacts first)")
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newGroup, onValueChange = { onNewGroup(it.take(60)) }, singleLine = true, label = { Text("Group name") },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.CardHigh, focusedContainerColor = AlterColors.CardHigh),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { actions.onCreateGroup(newGroup); onNewGroup(null) }, enabled = newGroup.isNotBlank()) { Text("Save") }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (p.groups.isEmpty()) item {
            Text("No groups yet. Tick people on the Contacts tab, then create a group to text them together next time.",
                style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, modifier = Modifier.padding(vertical = 12.dp))
        }
        items(p.groups, key = { it.id }) { g ->
            val all = g.members.isNotEmpty() && g.members.all { it.number in p.selected }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (all) AlterColors.Emerald.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { actions.onPickerToggleGroup(g) }.padding(vertical = 8.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(AlterColors.Sky.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Groups, null, tint = AlterColors.Sky)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(
                        (if (g.deviceLabel) "Phone label · " else "") + "${g.members.size} " + (if (g.members.size == 1) "person" else "people") +
                            " · " + g.members.take(3).joinToString(", ") { it.name },
                        color = AlterColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!g.deviceLabel) IconButton(onClick = { actions.onDeleteGroup(g) }) { Icon(Icons.Filled.Delete, "Delete group", tint = AlterColors.TextMuted) }
                Checkbox(checked = all, onCheckedChange = { actions.onPickerToggleGroup(g) },
                    colors = CheckboxDefaults.colors(checkedColor = AlterColors.Emerald, checkmarkColor = AlterColors.Background))
            }
        }
    }
}
