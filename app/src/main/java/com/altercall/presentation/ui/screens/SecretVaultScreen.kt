package com.altercall.presentation.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.domain.CallDirection
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.FilterPills
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.VoiceNoteCard
import com.altercall.presentation.ui.model.ContactSuggestionUi
import com.altercall.presentation.ui.model.SecretVaultUi
import com.altercall.presentation.ui.model.VaultAppUi
import com.altercall.presentation.ui.model.VaultCallStatus
import com.altercall.presentation.ui.model.VaultCallUi
import com.altercall.presentation.ui.model.VaultContactUi
import com.altercall.presentation.ui.model.VaultConversationUi
import com.altercall.presentation.ui.model.VaultNoteUi
import com.altercall.presentation.ui.model.VaultSection
import com.altercall.presentation.ui.model.VaultThreadUi
import com.altercall.presentation.ui.model.VoicePlaybackUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

class SecretVaultActions(
    val onBack: () -> Unit = {},
    val onLock: () -> Unit = {},
    val onSection: (VaultSection) -> Unit = {},
    val onAddContact: (name: String, number: String) -> Unit = { _, _ -> },
    val onRemoveContact: (String) -> Unit = {},
    val onSearchContacts: (String) -> Unit = {},
    val onOpenThread: (String) -> Unit = {},
    val onCloseThread: () -> Unit = {},
    val onSaveNote: (id: Long, title: String, body: String) -> Unit = { _, _, _ -> },
    val onDeleteNote: (Long) -> Unit = {},
    val onLoadApps: () -> Unit = {},
    /** Play or pause a private caller's voice note, and move to a point in it (ms). */
    val onPlayVoiceNote: (callId: Long) -> Unit = {},
    val onSeekVoiceNote: (callId: Long, positionMs: Long) -> Unit = { _, _ -> },
    val onAddApp: (VaultAppUi) -> Unit = {},
    val onRemoveApp: (String) -> Unit = {},
    val onLaunchApp: (String) -> Unit = {},
)

/**
 * The secret vault (1.4.0). Reached only by dialling the code on Callion's keypad; FLAG_SECURE is set by the route,
 * and it locks when Callion leaves the screen. A status card, then the private contacts, their calls and texts,
 * notes and app shortcuts, each with its own empty state.
 */
@Composable
fun SecretVaultScreen(state: SecretVaultUi, actions: SecretVaultActions, contentPadding: PaddingValues = PaddingValues()) {
    var addingContact by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<VaultNoteUi?>(null) }
    var addingApp by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        val conv = state.conversation
        if (conv != null) {
            ConversationView(conv, actions.onCloseThread)
            return@Column
        }
        SubScreenTopBar(stringResource(R.string.vault_title), actions.onBack) {
            TextButton(onClick = actions.onLock) {
                Icon(Icons.Filled.Lock, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.vault_lock))
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "status") { VaultStatusCard(state.itemCount, state.verifiedLabel) }
            item(key = "sections") {
                val labels = VaultSection.entries.associateWith { sectionLabelText(it) }
                FilterPills(
                    VaultSection.entries, state.section, label = { labels.getValue(it) }, onSelect = actions.onSection,
                    count = { s ->
                        when (s) {
                            VaultSection.CONTACTS -> state.contacts.size
                            VaultSection.CALLS -> state.calls.size
                            VaultSection.MESSAGES -> state.threads.size
                            VaultSection.NOTES -> state.notes.size
                            VaultSection.APPS -> state.apps.size
                        }
                    },
                )
            }
            when (state.section) {
                VaultSection.CONTACTS -> {
                    item(key = "c-add") { AddRow(Icons.Filled.Add, stringResource(R.string.vault_contact_add)) { addingContact = true } }
                    if (state.contacts.isEmpty()) item(key = "c-empty") {
                        EmptyState(Icons.Filled.PersonOff, R.string.vault_empty_contacts_title, R.string.vault_empty_contacts_body)
                    } else {
                        item(key = "c-hint") { Hint(stringResource(R.string.vault_contacts_hint)) }
                        item(key = "c-list") { CardList(state.contacts, key = { it.number }) { ContactRow(it, actions.onRemoveContact) } }
                    }
                }
                VaultSection.CALLS ->
                    if (state.calls.isEmpty()) item(key = "k-empty") { EmptyState(Icons.Filled.Call, R.string.vault_empty_calls_title, R.string.vault_empty_calls_body) }
                    else item(key = "k-list") { CardList(state.calls, key = { it.id }) { CallRow(it, state.voicePlayback, actions) } }
                VaultSection.MESSAGES ->
                    if (state.threads.isEmpty()) item(key = "m-empty") {
                        EmptyState(Icons.AutoMirrored.Filled.Chat, R.string.vault_empty_messages_title, R.string.vault_empty_messages_body)
                    } else item(key = "m-list") { CardList(state.threads, key = { it.key }) { ThreadRow(it, actions.onOpenThread) } }
                VaultSection.NOTES -> {
                    item(key = "n-add") { AddRow(Icons.Filled.Add, stringResource(R.string.vault_note_new)) { editingNote = VaultNoteUi(0, "", "", "") } }
                    if (state.notes.isEmpty()) item(key = "n-empty") {
                        EmptyState(Icons.AutoMirrored.Filled.StickyNote2, R.string.vault_empty_notes_title, R.string.vault_empty_notes_body)
                    } else item(key = "n-list") { CardList(state.notes, key = { it.id }) { NoteRow(it) { editingNote = it } } }
                }
                VaultSection.APPS -> {
                    item(key = "a-add") { AddRow(Icons.Filled.Add, stringResource(R.string.vault_app_add)) { addingApp = true; actions.onLoadApps() } }
                    if (state.apps.isEmpty()) item(key = "a-empty") { EmptyState(Icons.Filled.Apps, R.string.vault_empty_apps_title, R.string.vault_empty_apps_body) }
                    else item(key = "a-list") { CardList(state.apps, key = { it.packageName }) { AppRow(it, actions.onLaunchApp, actions.onRemoveApp) } }
                    item(key = "a-limits") { Hint(stringResource(R.string.vault_apps_limits)) }
                }
            }
        }
    }
    if (addingContact) AddPrivateContactDialog(
        state.suggestions, actions.onSearchContacts,
        onAdd = { n, num -> addingContact = false; actions.onAddContact(n, num) }, onDismiss = { addingContact = false },
    )
    editingNote?.let { n ->
        NoteDialog(n, onSave = { t, b -> editingNote = null; actions.onSaveNote(n.id, t, b) },
            onDelete = if (n.id != 0L) ({ editingNote = null; actions.onDeleteNote(n.id) }) else null,
            onDismiss = { editingNote = null })
    }
    if (addingApp) AppPickerDialog(state.launchable, state.apps.map { it.packageName }.toSet(),
        onPick = { addingApp = false; actions.onAddApp(it) }, onDismiss = { addingApp = false })
}

@Composable
private fun sectionLabelText(s: VaultSection): String = stringResource(
    when (s) {
        VaultSection.CONTACTS -> R.string.vault_section_contacts
        VaultSection.CALLS -> R.string.vault_section_calls
        VaultSection.MESSAGES -> R.string.vault_section_messages
        VaultSection.NOTES -> R.string.vault_section_notes
        VaultSection.APPS -> R.string.vault_section_apps
    },
)

/** Plain-language status: encrypted, how many items, unlocked until you leave, when the code was last verified. */
@Composable
fun VaultStatusCard(itemCount: Int, verifiedLabel: String) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(AlterColors.Card).border(1.dp, AlterColors.Outline.copy(alpha = 0.6f), shape).padding(16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.VerifiedUser, null, tint = AlterColors.Emerald, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.vault_status_title), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Pill(pluralStringResource(R.plurals.vault_items, itemCount, itemCount), AlterColors.Emerald)
            }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.vault_status_unlocked), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            if (verifiedLabel.isNotBlank()) Text(verifiedLabel, style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun AddRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun Hint(text: String) {
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Filled.Info, null, tint = AlterColors.TextMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
    }
}

/** A polished empty state: an icon in a soft circle, a title and one line of help. */
@Composable
fun EmptyState(icon: ImageVector, title: Int, body: Int) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(AlterColors.CardHigh), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(body), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, textAlign = TextAlign.Center)
    }
}

/** Rows in one rounded card, separated by hairlines. */
@Composable
private fun <T> CardList(items: List<T>, key: (T) -> Any, row: @Composable (T) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(AlterColors.Card).border(1.dp, AlterColors.Outline.copy(alpha = 0.6f), shape)) {
        items.forEachIndexed { i, item ->
            androidx.compose.runtime.key(key(item)) {
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp), color = AlterColors.Outline.copy(alpha = 0.6f))
                row(item)
            }
        }
    }
}

@Composable
private fun ContactRow(c: VaultContactUi, onRemove: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ContactAvatar(c.name, null, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(c.number, pluralStringResource(R.plurals.vault_calls_count, c.calls, c.calls),
                    pluralStringResource(R.plurals.vault_threads_count, c.texts, c.texts)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = { onRemove(c.number) }) {
            Icon(Icons.Filled.Close, stringResource(R.string.vault_contact_remove, c.name), tint = AlterColors.TextMuted)
        }
    }
}

/**
 * One vaulted call: name (or number) on one line with an ellipsis, a direction icon, local time and duration
 * underneath, and a status pill. Never raw JSON, epoch times or enum names.
 */
@Composable
fun VaultCallRow(c: VaultCallUi) = CallRow(c, null, SecretVaultActions())

@Composable
private fun CallRow(c: VaultCallUi, playback: VoicePlaybackUi?, actions: SecretVaultActions) = Column {
    val (statusLabel, statusColor) = statusOf(c.status)
    val outgoing = c.direction == CallDirection.OUTGOING
    val dirLabel = stringResource(if (outgoing) R.string.vault_dir_outgoing else R.string.vault_dir_incoming)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        ContactAvatar(c.title, null, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (outgoing) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived, null,
                    tint = if (c.status == VaultCallStatus.MISSED) AlterColors.Crimson else AlterColors.TextSecondary,
                    modifier = Modifier.size(14.dp).semantics { contentDescription = dirLabel },
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    listOfNotNull(c.timeLabel, c.durationLabel).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            c.subtitle?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            c.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
        }
        Spacer(Modifier.width(8.dp))
        Pill(statusLabel, statusColor, modifier = Modifier.widthIn(max = 116.dp))
    }
    c.voiceNote?.let { v ->
        VoiceNoteCard(v, playback?.takeIf { it.callId == c.id }, locked = false, onPlayPause = { actions.onPlayVoiceNote(c.id) },
            onSeek = { actions.onSeekVoiceNote(c.id, it) }, onUnlock = {}, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
    }
}

@Composable
private fun statusOf(s: VaultCallStatus): Pair<String, Color> = when (s) {
    VaultCallStatus.ANSWERED -> stringResource(R.string.vault_status_answered) to AlterColors.Emerald
    VaultCallStatus.OUTGOING -> stringResource(R.string.vault_status_outgoing) to AlterColors.Sky
    VaultCallStatus.MISSED -> stringResource(R.string.vault_status_missed) to AlterColors.Crimson
    VaultCallStatus.DECLINED -> stringResource(R.string.vault_status_declined) to AlterColors.Crimson
    VaultCallStatus.BLOCKED -> stringResource(R.string.vault_status_blocked) to AlterColors.Crimson
    VaultCallStatus.SCREENED_OUT -> stringResource(R.string.vault_status_screened) to AlterColors.Amber
    VaultCallStatus.MESSAGE -> stringResource(R.string.vault_status_message) to AlterColors.Amber
    VaultCallStatus.AI_REPLIED -> stringResource(R.string.vault_status_ai_replied) to AlterColors.Sky
    VaultCallStatus.RANG -> stringResource(R.string.vault_status_rang) to AlterColors.Amber
}

@Composable
private fun ThreadRow(t: VaultThreadUi, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onOpen(t.key) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ContactAvatar(t.title, null, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(t.timeLabel, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted, maxLines = 1)
            }
            Text(t.snippet, style = MaterialTheme.typography.bodySmall, color = if (t.unread > 0) AlterColors.TextPrimary else AlterColors.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun NoteRow(n: VaultNoteUi, onOpen: (VaultNoteUi) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onOpen(n) }.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(AlterColors.Amber.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.StickyNote2, null, tint = AlterColors.Amber, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title.ifBlank { stringResource(R.string.vault_note_untitled) }, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.body.isNotBlank()) Text(n.body, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.vault_note_updated, n.updatedLabel), style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted)
        }
    }
}

@Composable
private fun AppRow(a: VaultAppUi, onLaunch: (String) -> Unit, onRemove: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onLaunch(a.packageName) }.heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AppIcon(a)
        Spacer(Modifier.width(12.dp))
        Text(a.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onClick = { onRemove(a.packageName) }) {
            Icon(Icons.Filled.Delete, stringResource(R.string.vault_app_remove, a.label), tint = AlterColors.TextMuted)
        }
    }
}

@Composable
private fun AppIcon(a: VaultAppUi) {
    val icon = a.icon
    if (icon != null) Image(icon, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
    else Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(AlterColors.CardHigh), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Apps, null, tint = AlterColors.TextSecondary)
    }
}

/** A private conversation, read-only, inside the vault. */
@Composable
private fun ConversationView(c: VaultConversationUi, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubScreenTopBar(c.title, onClose, subtitle = stringResource(R.string.vault_title))
        Text(stringResource(R.string.vault_messages_readonly), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), reverseLayout = true) {
            items(c.messages.asReversed(), key = { it.id }) { m ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
                    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (m.outgoing) 18.dp else 4.dp, bottomEnd = if (m.outgoing) 4.dp else 18.dp)
                    Text(m.body, style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.widthIn(max = 300.dp).clip(shape)
                            .background(if (m.outgoing) AlterColors.Emerald.copy(alpha = 0.22f) else AlterColors.CardHigh)
                            .padding(horizontal = 14.dp, vertical = 10.dp))
                    Text(m.timeLabel, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

@Composable
private fun AddPrivateContactDialog(
    suggestions: List<ContactSuggestionUi>,
    onSearch: (String) -> Unit,
    onAdd: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    val valid = number.count(Char::isDigit) >= 3
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_contact_dialog_title)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(40); onSearch(it) }, label = { Text(stringResource(R.string.guardian_manual_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(number, { number = it.take(20) }, label = { Text(stringResource(R.string.guardian_manual_number)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                if (name.isNotBlank() && suggestions.isNotEmpty()) {
                    Text(stringResource(R.string.vault_contact_suggest), style = MaterialTheme.typography.labelMedium, color = AlterColors.TextSecondary)
                    suggestions.take(4).forEach { c ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { name = c.name; number = c.number }
                                .heightIn(min = 44.dp).padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(c.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            Text(c.number, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1)
                        }
                    }
                }
                Text(stringResource(R.string.vault_contacts_hint), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim(), number.trim()) }, enabled = valid) { Text(stringResource(R.string.guardian_manual_add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}

@Composable
private fun NoteDialog(note: VaultNoteUi, onSave: (String, String) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(note.title) }
    var body by remember { mutableStateOf(note.body) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (note.id == 0L) R.string.vault_note_new else R.string.vault_note_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(80) }, label = { Text(stringResource(R.string.vault_note_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(body, { body = it.take(4_000) }, label = { Text(stringResource(R.string.vault_note_body)) },
                    minLines = 4, maxLines = 10, modifier = Modifier.fillMaxWidth())
                if (onDelete != null) TextButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, null, tint = AlterColors.Crimson, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.vault_note_delete), color = AlterColors.Crimson)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, body) }, enabled = title.isNotBlank() || body.isNotBlank()) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}

@Composable
private fun AppPickerDialog(apps: List<VaultAppUi>?, added: Set<String>, onPick: (VaultAppUi) -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_app_picker_title)) },
        text = {
            if (apps == null) Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), color = AlterColors.Emerald, strokeWidth = 3.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.vault_app_picker_loading), style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
            } else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(apps.filterNot { it.packageName in added }, key = { it.packageName }) { a ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(a) }.heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(a)
                        Spacer(Modifier.width(12.dp))
                        Text(a.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}
