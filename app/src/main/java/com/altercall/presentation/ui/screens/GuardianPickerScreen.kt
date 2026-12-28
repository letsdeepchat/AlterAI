package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.ai.guard.GuardianPicker
import com.altercall.ai.guard.PickableContact
import com.altercall.ai.guard.PickableNumber
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.model.ContactsAccess
import com.altercall.presentation.ui.model.GuardianPickerUi
import com.altercall.presentation.ui.model.PickKind
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

class GuardianPickerActions(
    val onBack: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    /** Tick or untick one number, by its key. */
    val onToggle: (key: String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onAllow: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onManual: (name: String, number: String) -> Unit = { _, _ -> },
)

/** The picker's wording for each list it can fill. */
private class PickerTexts(
    val title: Int, val add: Int, val addNone: Int, val full: Int, val notUsable: Int, val accessTitle: Int, val accessBody: Int,
    val rationaleBody: Int, val manualTitle: Int, val manualInvalid: Int, val manualHint: Int, val usable: (String) -> Boolean,
)

private fun texts(kind: PickKind) = when (kind) {
    PickKind.GUARDIAN -> PickerTexts(
        R.string.guardian_picker_title, R.plurals.guardian_picker_add, R.string.guardian_picker_add_none, R.plurals.guardian_picker_full,
        R.string.guardian_picker_not_mobile, R.string.guardian_picker_access_title, R.string.guardian_picker_access_body,
        R.string.guardian_picker_rationale_body, R.string.guardian_manual_title, R.string.guardian_manual_invalid,
        R.string.guardian_manual_hint, GuardianAlerts::validNumber,
    )
    PickKind.FAMILY -> PickerTexts(
        R.string.family_picker_title, R.plurals.family_picker_add, R.string.guardian_picker_add_none, R.plurals.family_picker_full,
        R.string.family_picker_not_number, R.string.family_picker_access_title, R.string.family_picker_access_body,
        R.string.family_picker_rationale_body, R.string.family_manual_title, R.string.family_manual_invalid,
        R.string.family_manual_hint, GuardianPicker::canCall,
    )
}

/**
 * Shield › Family safety › Choose guardians (1.4.0) or Choose family (1.5.0). Tick any number of contacts (one row per number, with its type),
 * see them as removable chips, and add them all at once from the bar at the bottom. Typing a number in stays available
 * as a small secondary option, and is the fallback when contacts access is off.
 */
@Composable
fun GuardianPickerScreen(state: GuardianPickerUi, actions: GuardianPickerActions, contentPadding: PaddingValues = PaddingValues()) {
    var manual by remember { mutableStateOf(false) }
    val texts = remember(state.kind) { texts(state.kind) }
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        val subtitle = when {
            state.selected.isNotEmpty() -> pluralStringResource(R.plurals.guardian_picker_selected, state.selected.size, state.selected.size)
            else -> pluralStringResource(R.plurals.guardian_picker_room, state.remaining, state.remaining)
        }
        SubScreenTopBar(stringResource(texts.title), actions.onBack, subtitle = subtitle)
        when (state.access) {
            ContactsAccess.UNKNOWN -> Spacer(Modifier.weight(1f))
            ContactsAccess.GRANTED -> PickerList(state, texts, actions, onManual = { manual = true }, modifier = Modifier.weight(1f))
            ContactsAccess.ASK, ContactsAccess.RATIONALE, ContactsAccess.BLOCKED ->
                AccessCard(state.access, texts, actions, onManual = { manual = true }, modifier = Modifier.weight(1f))
        }
        if (state.access == ContactsAccess.GRANTED) AddBar(state, texts, actions.onAdd)
    }
    if (manual) ManualDialog(
        texts,
        onAdd = { name, number -> manual = false; actions.onManual(name, number) },
        onDismiss = { manual = false },
    )
}

@Composable
private fun PickerList(state: GuardianPickerUi, texts: PickerTexts, actions: GuardianPickerActions, onManual: () -> Unit, modifier: Modifier) {
    Column(modifier) {
        OutlinedTextField(
            state.query, actions.onQuery,
            placeholder = { Text(stringResource(R.string.guardian_picker_search)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) IconButton(onClick = { actions.onQuery("") }) {
                    Icon(Icons.Filled.Close, stringResource(R.string.guardian_picker_clear))
                }
            },
            singleLine = true, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (state.selected.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                items(state.selected, key = { it.key }) { g ->
                    val remove = stringResource(R.string.guardian_picker_remove_chip, g.name)
                    InputChip(
                        selected = true, onClick = { actions.onToggle(g.key) },
                        label = { Text(g.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp)) },
                        avatar = { ContactAvatar(g.name, null, size = 22.dp) },
                        trailingIcon = { Icon(Icons.Filled.Close, remove, modifier = Modifier.size(16.dp)) },
                        colors = InputChipDefaults.inputChipColors(
                            selectedContainerColor = AlterColors.Emerald.copy(alpha = 0.16f), selectedLabelColor = AlterColors.TextPrimary,
                            selectedTrailingIconColor = AlterColors.TextSecondary,
                        ),
                        border = null,
                    )
                }
            }
        }
        TextButton(onClick = onManual, modifier = Modifier.padding(start = 8.dp, top = 2.dp)) {
            Icon(Icons.Filled.Dialpad, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.guardian_picker_manual))
        }
        HorizontalDivider(color = AlterColors.Outline)
        when {
            state.loading -> CenteredNote(Modifier.weight(1f)) {
                CircularProgressIndicator(Modifier.size(28.dp), color = AlterColors.Emerald, strokeWidth = 3.dp)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.guardian_picker_loading), style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
            }
            state.totalContacts == 0 -> CenteredNote(Modifier.weight(1f)) {
                Icon(Icons.Filled.Contacts, null, tint = AlterColors.TextMuted, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.guardian_picker_empty_contacts), style = MaterialTheme.typography.bodyMedium,
                    color = AlterColors.TextSecondary, textAlign = TextAlign.Center)
            }
            state.contacts.isEmpty() -> CenteredNote(Modifier.weight(1f)) {
                Icon(Icons.Filled.SearchOff, null, tint = AlterColors.TextMuted, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.guardian_picker_no_match, state.query.trim()), style = MaterialTheme.typography.bodyMedium,
                    color = AlterColors.TextSecondary, textAlign = TextAlign.Center)
            }
            else -> {
                val keys = state.selectedKeys
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(state.contacts, key = { it.contactId }) { c -> ContactRows(c, keys, state.full, texts.notUsable, actions.onToggle) }
                }
            }
        }
    }
}

/**
 * One contact. With a single number the whole row is the checkbox; with several, the name is a heading and each
 * number (with its type: Mobile, Work…) is its own checkbox row.
 */
@Composable
private fun ContactRows(c: PickableContact, selected: Set<String>, full: Boolean, notUsable: Int, onToggle: (String) -> Unit) {
    if (c.numbers.size == 1) {
        NumberRow(c, c.numbers.single(), selected, full, notUsable, onToggle, showAvatar = true)
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        ContactAvatar(c.name, c.photoUri, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    c.numbers.forEach { n -> NumberRow(c, n, selected, full, notUsable, onToggle, showAvatar = false) }
}

@Composable
private fun NumberRow(
    c: PickableContact, n: PickableNumber, selected: Set<String>, full: Boolean, notUsable: Int, onToggle: (String) -> Unit, showAvatar: Boolean,
) {
    val checked = n.key in selected
    val enabled = n.selectable && (checked || !full)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked || n.alreadyAdded, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle(n.key) })
            .padding(start = if (showAvatar) 16.dp else 68.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showAvatar) { ContactAvatar(c.name, c.photoUri, size = 40.dp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            if (showAvatar) Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (n.selectable) AlterColors.TextPrimary else AlterColors.TextSecondary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${n.number} · ${n.typeLabel}",
                    style = if (showAvatar) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
                    color = if (showAvatar) AlterColors.TextSecondary else if (n.selectable) AlterColors.TextPrimary else AlterColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
            }
            when {
                n.alreadyAdded -> Text(stringResource(R.string.guardian_picker_already), style = MaterialTheme.typography.labelMedium, color = AlterColors.Emerald)
                !n.valid -> Text(stringResource(notUsable), style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted)
            }
        }
        // Decorative: the row is the toggle, so TalkBack reads one control.
        Checkbox(
            checked = checked || n.alreadyAdded, onCheckedChange = null, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = AlterColors.Emerald, checkmarkColor = AlterColors.Background,
                disabledCheckedColor = AlterColors.Emerald.copy(alpha = 0.45f)),
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/** The sticky bar: "Add 4 guardians", or why nothing more can be ticked. */
@Composable
private fun AddBar(state: GuardianPickerUi, texts: PickerTexts, onAdd: () -> Unit) {
    Surface(color = AlterColors.Card, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (state.full && state.selected.isNotEmpty()) Text(
                pluralStringResource(texts.full, state.max, state.max), style = MaterialTheme.typography.bodySmall,
                color = AlterColors.Amber, modifier = Modifier.padding(bottom = 8.dp),
            )
            val n = state.selected.size
            Button(
                onClick = onAdd, enabled = n > 0 && !state.saving, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
            ) {
                if (state.saving) CircularProgressIndicator(Modifier.size(20.dp), color = AlterColors.Background, strokeWidth = 2.dp)
                else Text(if (n == 0) stringResource(texts.addNone) else pluralStringResource(texts.add, n, n),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** No contacts access yet, denied once, or blocked: say why, offer the next step, and keep typing a number available. */
@Composable
private fun AccessCard(access: ContactsAccess, texts: PickerTexts, actions: GuardianPickerActions, onManual: () -> Unit, modifier: Modifier) {
    val (title, body) = when (access) {
        ContactsAccess.RATIONALE -> R.string.guardian_picker_rationale_title to texts.rationaleBody
        ContactsAccess.BLOCKED -> R.string.guardian_picker_blocked_title to R.string.guardian_picker_blocked_body
        else -> texts.accessTitle to texts.accessBody
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(AlterColors.Card).border(1.dp, AlterColors.Outline, shape).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Contacts, null, tint = AlterColors.Emerald, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary, textAlign = TextAlign.Center)
            if (access == ContactsAccess.RATIONALE) {
                Spacer(Modifier.height(6.dp))
                Text(stringResource(texts.accessBody), style = MaterialTheme.typography.bodySmall,
                    color = AlterColors.TextMuted, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = if (access == ContactsAccess.BLOCKED) actions.onOpenSettings else actions.onAllow,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
            ) {
                Text(stringResource(if (access == ContactsAccess.BLOCKED) R.string.guardian_picker_open_settings else R.string.guardian_picker_access_allow))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onManual, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Filled.Dialpad, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.guardian_picker_manual))
            }
        }
    }
}

@Composable
private fun CenteredNote(modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
}

/** "Add number manually": a compact Name + Phone number form, the secondary way in. */
@Composable
fun ManualGuardianDialog(onAdd: (String, String) -> Unit, onDismiss: () -> Unit) = ManualDialog(texts(PickKind.GUARDIAN), onAdd, onDismiss)

@Composable
private fun ManualDialog(texts: PickerTexts, onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    val valid = texts.usable(number)
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(texts.manualTitle)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(30) }, label = { Text(stringResource(R.string.guardian_manual_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    number, { number = it.take(20) }, label = { Text(stringResource(R.string.guardian_manual_number)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                    isError = number.isNotBlank() && !valid,
                    supportingText = { if (number.isNotBlank() && !valid) Text(stringResource(texts.manualInvalid)) },
                )
                Text(stringResource(texts.manualHint), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(name.trim().ifEmpty { number.trim() }, number.trim()) }, enabled = valid) {
                Text(stringResource(R.string.guardian_manual_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}
