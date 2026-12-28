package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.ContactDetailUi
import com.altercall.presentation.ui.model.ContactKindFilter
import com.altercall.presentation.ui.model.ContactRowUi
import com.altercall.presentation.ui.model.ContactsUiState
import com.altercall.presentation.ui.model.NewContactUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.cappedSp
import com.altercall.presentation.ui.components.AppDropdownMenuItem
import com.altercall.presentation.ui.components.AppDropdownMenu

class ContactsActions(
    val onBack: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onToggleFilter: (ContactKindFilter) -> Unit = {},
    val onOpen: (ContactRowUi) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onCall: (String) -> Unit = {},
    val onGrant: () -> Unit = {},
)

/**
 * Dialer › Contacts: Create contact at the top, Phone / Email / Company toggles, favourites first.
 * With [addingNumber] it is the keypad's "Add to a contact" picker: tapping a contact adds that number to it.
 */
@Composable
fun ContactsScreen(state: ContactsUiState, actions: ContactsActions, contentPadding: PaddingValues = PaddingValues(), addingNumber: String? = null) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar(
            if (addingNumber != null) "Add to a contact" else "Contacts", actions.onBack,
            subtitle = when {
                addingNumber != null -> "Choose who $addingNumber belongs to"
                state.loading || state.needsPermission -> null
                else -> "${state.total} contacts on this phone"
            },
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            // Create contact: a visible button at the very top.
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AlterColors.Emerald.copy(alpha = 0.14f))
                    .clickable(onClick = actions.onCreate).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(AlterColors.Emerald), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PersonAdd, null, tint = AlterColors.Background)
                }
                Spacer(Modifier.width(12.dp))
                Text(if (addingNumber != null) "Create new contact" else "Create contact", style = MaterialTheme.typography.titleMedium,
                    color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = state.query, onValueChange = actions.onQuery, singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (state.query.isNotEmpty()) IconButton(onClick = { actions.onQuery("") }) { Icon(Icons.Filled.Close, "Clear") } },
                placeholder = { Text("Search contacts") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
            )
            // Wraps rather than scrolls, so all three toggles are always visible.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                ContactKindFilter.entries.forEach { f ->
                    val on = f in state.filters
                    FilterChip(
                        selected = on, onClick = { actions.onToggleFilter(f) }, label = { Text(f.label) },
                        leadingIcon = {
                            Icon(if (on) Icons.Filled.Check else when (f) {
                                ContactKindFilter.PHONE -> Icons.Filled.Phone
                                ContactKindFilter.EMAIL -> Icons.Filled.Email
                                ContactKindFilter.COMPANY -> Icons.Filled.Business
                            }, null, modifier = Modifier.size(18.dp))
                        },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = AlterColors.Card, labelColor = AlterColors.TextSecondary, iconColor = AlterColors.TextSecondary,
                            selectedContainerColor = AlterColors.Emerald.copy(alpha = 0.2f), selectedLabelColor = AlterColors.Emerald,
                            selectedLeadingIconColor = AlterColors.Emerald,
                        ),
                    )
                }
            }
        }
        when {
            state.needsPermission -> SectionCard(Modifier.padding(16.dp)) {
                Text("Allow Callion to read your contacts", style = MaterialTheme.typography.titleMedium)
                Text("They're read on demand and never copied into Callion's storage.", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                Button(onClick = actions.onGrant) { Text("Allow contacts") }
            }
            state.loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                if (state.contacts.isEmpty()) item {
                    Text(
                        if (state.query.isBlank() && state.filters.isEmpty()) "No contacts yet" else "No contacts match",
                        style = MaterialTheme.typography.bodyLarge, color = AlterColors.TextSecondary, modifier = Modifier.padding(16.dp),
                    )
                }
                val favourites = state.contacts.filter { it.starred }
                if (favourites.isNotEmpty() && state.query.isBlank()) {
                    item { ListLabel("Favourites") }
                    items(favourites, key = { "fav-${it.id}" }) { ContactRow(it, actions, picking = addingNumber != null) }
                    item { ListLabel("All contacts") }
                }
                items(state.contacts, key = { it.id }) { ContactRow(it, actions, picking = addingNumber != null) }
            }
        }
    }
}

@Composable
private fun ListLabel(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 4.dp),
)

@Composable
private fun ContactRow(c: ContactRowUi, actions: ContactsActions, picking: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { actions.onOpen(c) }.padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(c.name, c.photoUri, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (c.starred) { Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Star, "Favourite", tint = AlterColors.Amber, modifier = Modifier.size(15.dp)) }
            }
            val sub = listOfNotNull(c.number, c.company ?: c.email.takeIf { c.number == null }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (picking) Icon(Icons.Filled.PersonAdd, null, tint = AlterColors.Emerald, modifier = Modifier.padding(end = 8.dp))
        else c.number?.let { n -> IconButton(onClick = { actions.onCall(n) }) { Icon(Icons.Filled.Call, "Call ${c.name}", tint = AlterColors.Emerald) } }
    }
}

class ContactDetailActions(
    val onBack: () -> Unit = {},
    val onCall: (String) -> Unit = {},
    val onMessage: (String) -> Unit = {},
    val onShare: () -> Unit = {},
    val onToggleFavourite: () -> Unit = {},
    val onViewContact: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onBlock: (String) -> Unit = {},
    val onEmail: (String) -> Unit = {},
)

/** One contact: call / message, every number and e-mail, and Share info · Add to favorites · View contact. */
@Composable
fun ContactDetailScreen(c: ContactDetailUi, actions: ContactDetailActions, contentPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("", actions.onBack) {
            IconButton(onClick = actions.onToggleFavourite, enabled = !c.missing) {
                Icon(if (c.starred) Icons.Filled.Star else Icons.Filled.StarBorder, if (c.starred) "Remove from favorites" else "Add to favorites",
                    tint = if (c.starred) AlterColors.Amber else AlterColors.TextPrimary)
            }
            IconButton(onClick = actions.onEdit, enabled = !c.missing) { Icon(Icons.Filled.Edit, "Edit contact") }
        }
        if (c.loading) { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Column }
        if (c.missing) { Text("This contact is no longer on the phone.", modifier = Modifier.padding(24.dp), color = AlterColors.TextSecondary); return@Column }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ContactAvatar(c.name, c.photoUri, 96.dp)
                Spacer(Modifier.height(12.dp))
                Text(c.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                listOfNotNull(c.jobTitle, c.company).joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(18.dp))
            val primary = c.phones.firstOrNull()?.value
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                QuickAction(Icons.Filled.Call, "Call", primary != null) { primary?.let(actions.onCall) }
                QuickAction(Icons.Filled.Message, "Message", primary != null) { primary?.let(actions.onMessage) }
                QuickAction(Icons.Filled.Share, "Share info", true, actions.onShare)
                QuickAction(if (c.starred) Icons.Filled.Star else Icons.Filled.StarBorder, if (c.starred) "Favorite" else "Add to favorites", true, actions.onToggleFavourite)
            }
            Spacer(Modifier.height(18.dp))
            SectionCard(title = "Contact info") {
                if (c.phones.isEmpty() && c.emails.isEmpty()) Text("No numbers or e-mail addresses", color = AlterColors.TextSecondary)
                c.phones.forEach { p ->
                    InfoLine(Icons.Filled.Phone, p.value, p.label, onClick = { actions.onCall(p.value) }) {
                        IconButton(onClick = { actions.onMessage(p.value) }) { Icon(Icons.Filled.Message, "Message ${p.value}", tint = AlterColors.Emerald) }
                    }
                }
                c.emails.forEach { e -> InfoLine(Icons.Filled.Email, e.value, e.label, onClick = { actions.onEmail(e.value) }) }
            }
            Spacer(Modifier.height(12.dp))
            SectionCard {
                InfoLine(Icons.AutoMirrored.Filled.OpenInNew, "View contact", "Open in your phone's Contacts app", onClick = actions.onViewContact)
                InfoLine(Icons.Filled.Share, "Share info", "Send name, numbers and e-mail as text", onClick = actions.onShare)
                InfoLine(if (c.starred) Icons.Filled.Star else Icons.Filled.StarBorder, if (c.starred) "Remove from favorites" else "Add to favorites", null,
                    onClick = actions.onToggleFavourite)
                primary?.let { n -> InfoLine(Icons.Filled.Block, "Block number", "Reject calls and texts from $n", onClick = { actions.onBlock(n) }) }
            }
            if (c.savedIn.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CloudUpload, null, tint = AlterColors.TextMuted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Saved in " + c.savedIn.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(AlterColors.Emerald.copy(alpha = if (enabled) 0.18f else 0.06f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (enabled) AlterColors.Emerald else AlterColors.TextMuted)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, fontSize = cappedSp(12.sp), textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = if (enabled) AlterColors.TextPrimary else AlterColors.TextMuted)
    }
}

@Composable
private fun InfoLine(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        trailing?.invoke()
    }
}

class NewContactActions(
    val onBack: () -> Unit = {},
    val onChange: (NewContactUi) -> Unit = {},
    val onAccount: (String) -> Unit = {},
    val onSave: () -> Unit = {},
)

/** Create contact, with the account (Google, this phone, …) it is saved to. */
@Composable
fun NewContactScreen(state: NewContactUi, actions: NewContactActions, contentPadding: PaddingValues = PaddingValues()) {
    var accountMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        SubScreenTopBar("Create contact", actions.onBack) {
            Button(onClick = actions.onSave, enabled = state.canSave, modifier = Modifier.padding(end = 8.dp)) { Text(if (state.saving) "Saving…" else "Save") }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Box {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AlterColors.Card).clickable { accountMenu = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CloudUpload, null, tint = AlterColors.Emerald)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Save to", style = MaterialTheme.typography.labelMedium, color = AlterColors.TextSecondary)
                        Text(state.accounts.firstOrNull { it.key == state.accountKey }?.label ?: "Choose an account", style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("Change", color = AlterColors.Emerald, style = MaterialTheme.typography.labelLarge)
                }
                AppDropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                    state.accounts.forEach { a ->
                        AppDropdownMenuItem(
                            text = { Text(a.label) },
                            leadingIcon = { if (a.key == state.accountKey) Icon(Icons.Filled.Check, null, tint = AlterColors.Emerald) },
                            onClick = { accountMenu = false; actions.onAccount(a.key) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Field(Icons.Filled.Person, "First name", state.first) { actions.onChange(state.copy(first = it)) }
            Field(null, "Last name", state.last) { actions.onChange(state.copy(last = it)) }
            Field(Icons.Filled.Business, "Company", state.company) { actions.onChange(state.copy(company = it)) }
            Field(Icons.Filled.Phone, "Phone", state.phone, KeyboardType.Phone) { actions.onChange(state.copy(phone = it)) }
            Field(Icons.Filled.Email, "Email", state.email, KeyboardType.Email) { actions.onChange(state.copy(email = it)) }
            Text("The contact is written to your phone's address book (and synced by the account you chose). Callion itself doesn't keep a copy.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted, modifier = Modifier.padding(top = 8.dp, start = 40.dp))
        }
    }
}

@Composable
private fun Field(icon: ImageVector?, label: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Box(Modifier.width(40.dp)) { if (icon != null) Icon(icon, null, tint = AlterColors.TextSecondary) }
        OutlinedTextField(
            value = value, onValueChange = { onChange(it.take(120)) }, singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
        )
    }
}
