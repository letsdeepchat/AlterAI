package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.DropdownMenuItem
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
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        TopBar(state, actions)
        if (state.isNew) Recipient(state, actions)
        if (state.label == SmsLabel.SPAM || state.label == SmsLabel.SUSPICIOUS) SpamBanner(state, actions.onNotSpam)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            reverseLayout = true,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.messages.asReversed(), key = { it.id }) { m -> Bubble(m, actions) }
        }
        Composer(state, actions)
    }
}

@Composable
private fun TopBar(state: ThreadUiState, actions: ThreadActions) {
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
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (state.label == SmsLabel.SPAM) DropdownMenuItem(text = { Text("Not spam") }, onClick = { menu = false; actions.onNotSpam() })
                    else DropdownMenuItem(text = { Text("Mark as spam & block") }, onClick = { menu = false; actions.onMarkSpam() })
                    DropdownMenuItem(text = { Text("Delete conversation", color = AlterColors.Crimson) }, onClick = { menu = false; actions.onDelete() })
                }
            }
        }
    }
}

@Composable
private fun Recipient(state: ThreadUiState, actions: ThreadActions) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        OutlinedTextField(
            value = state.recipient, onValueChange = actions.onRecipient, singleLine = true,
            label = { Text("To: name or number") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            trailingIcon = {
                IconButton(onClick = actions.onOpenContacts) {
                    Icon(Icons.Filled.Contacts, "Choose from contacts", tint = AlterColors.Emerald)
                }
            },
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
        )
        state.suggestions.take(5).forEach { c ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { actions.onPickRecipient(c) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(AlterColors.Emerald.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text(c.name.take(1).uppercase(), color = AlterColors.Emerald, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Column { Text(c.name); Text(c.number, color = AlterColors.TextSecondary, fontSize = 12.sp) }
            }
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
        }
        if (spam) TextButton(onClick = onNotSpam) { Text("Not spam") }
    }
}

@Composable
private fun Bubble(m: MessageUi, actions: ThreadActions) {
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
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            when (m.status) {
                MessageStatusUi.SCHEDULED -> {
                    Icon(Icons.Filled.Schedule, null, tint = AlterColors.Sky, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Scheduled · ${m.timeLabel}", fontSize = 11.sp, color = AlterColors.Sky)
                    Spacer(Modifier.width(8.dp))
                    Text("Send now", fontSize = 11.sp, color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { actions.onSendNow(m.id) })
                    Spacer(Modifier.width(10.dp))
                    Text("Cancel", fontSize = 11.sp, color = AlterColors.TextSecondary, modifier = Modifier.clickable { actions.onCancelScheduled(m.id) })
                }
                MessageStatusUi.FAILED -> {
                    Icon(Icons.Filled.ErrorOutline, null, tint = AlterColors.Crimson, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Not sent · Tap to retry", fontSize = 11.sp, color = AlterColors.Crimson, modifier = Modifier.clickable { actions.onRetry(m.id) })
                }
                MessageStatusUi.DELIVERED -> {
                    Text(m.timeLabel, fontSize = 11.sp, color = AlterColors.TextMuted)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Filled.DoneAll, "Delivered", tint = AlterColors.Emerald, modifier = Modifier.size(13.dp))
                }
                MessageStatusUi.SENDING -> Text("Sending…", fontSize = 11.sp, color = AlterColors.TextMuted)
                else -> Text(m.timeLabel, fontSize = 11.sp, color = AlterColors.TextMuted)
            }
        }
    }
}

@Composable
private fun Composer(state: ThreadUiState, actions: ThreadActions) {
    var scheduleMenu by remember { mutableStateOf(false) }
    val canSend = state.roleHeld && state.draft.isNotBlank() && (!state.isNew || state.recipient.isNotBlank())
    Column(Modifier.fillMaxWidth().background(AlterColors.Card).padding(horizontal = 10.dp, vertical = 8.dp)) {
        if (!state.roleHeld) {
            Text("Set Callion as the default SMS app to send messages.", style = MaterialTheme.typography.bodySmall,
                color = AlterColors.Amber, modifier = Modifier.padding(bottom = 6.dp, start = 4.dp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = state.draft, onValueChange = actions.onDraft, maxLines = 5,
                placeholder = { Text("Text message") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(22.dp),
                enabled = state.roleHeld,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Background, focusedContainerColor = AlterColors.Background),
            )
            Box {
                IconButton(onClick = { scheduleMenu = true }, enabled = canSend) {
                    Icon(Icons.Filled.Schedule, "Schedule send", tint = if (canSend) AlterColors.Sky else AlterColors.TextMuted)
                }
                DropdownMenu(expanded = scheduleMenu, onDismissRequest = { scheduleMenu = false }) {
                    Text("Schedule send", style = MaterialTheme.typography.labelLarge, color = AlterColors.TextSecondary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    ScheduleOption.entries.forEach { o ->
                        DropdownMenuItem(text = { Text(o.label) }, onClick = { scheduleMenu = false; actions.onSchedule(o) })
                    }
                }
            }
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
                fontSize = 11.sp, color = AlterColors.TextMuted, modifier = Modifier.padding(start = 12.dp, top = 2.dp),
            )
        }
        Spacer(Modifier.height(2.dp))
        if (state.label == SmsLabel.TRANSACTIONAL) Pill("Bank / OTP sender · kept on this phone only", AlterColors.Sky)
    }
}

/**
 * Searchable list of every phone number in the device's contacts. Tapping one fills the To: field.
 * Contacts are read on demand and held only in memory (see ContactsLookup).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ContactPickerSheet(p: ContactPickerUi, actions: ThreadActions) {
    ModalBottomSheet(
        onDismissRequest = actions.onCloseContacts,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AlterColors.Card,
        contentColor = AlterColors.TextPrimary, // AlterColors.Card isn't a theme colour, so set the text colour too
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Choose a contact", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (p.total > 0 && !p.loading) Text(
                    if (p.query.isBlank()) "${p.total} contacts" else "${p.contacts.size} of ${p.total}",
                    style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
                )
                IconButton(onClick = actions.onCloseContacts) { Icon(Icons.Filled.Close, "Close") }
            }
            if (p.needsPermission) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Allow Callion to read your contacts to pick a recipient. They stay on this phone and are never stored by Callion.",
                    style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary,
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = actions.onGrantContacts) { Text("Allow contacts") }
                return@Column
            }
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
                else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(p.contacts, key = { "${it.id}:${it.number}" }) { c ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { actions.onPickRecipient(c) }.padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(AlterColors.Emerald.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                                Text(c.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = AlterColors.Emerald, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                Text(c.number, color = AlterColors.TextSecondary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
