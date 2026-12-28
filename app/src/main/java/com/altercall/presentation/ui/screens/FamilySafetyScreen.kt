package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Elderly
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.altercall.R
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.alterSwitchColors
import com.altercall.presentation.ui.components.AppAlertDialog

class FamilyActions(
    val onBack: () -> Unit = {},
    val onElderMode: (Boolean) -> Unit = {},
    val onGuardianAlerts: (Boolean) -> Unit = {},
    /** Opens the multi-select contact picker (Choose guardians). */
    val onPick: () -> Unit = {},
    val onRemove: (GuardianUi) -> Unit = {},
    val onTest: () -> Unit = {},
    val onOwnerName: (String) -> Unit = {},
    val onSetSmsApp: () -> Unit = {},
    /** Who rings straight through in Strict: opens the same picker, or removes one person. */
    val onPickFamily: () -> Unit = {},
    val onRemoveFamily: (GuardianUi) -> Unit = {},
)

/** Shield › Family safety: who rings through in Strict, elder mode and family guardians over SMS. Everything works without an account or server. */
@Composable
fun FamilySafetyScreen(
    state: FamilyUiState,
    actions: FamilyActions,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var confirmTest by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Family safety", actions.onBack, subtitle = "Works over SMS. No account, no server")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "family") { FamilyCard(state, actions) }
            item(key = "elder") {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Filled.Elderly, AlterColors.Amber)
                        Spacer(Modifier.width(12.dp))
                        Text("Elder mode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Switch(checked = state.elderMode, onCheckedChange = actions.onElderMode, colors = alterSwitchColors())
                    }
                    Spacer(Modifier.height(8.dp))
                    Bullet("Bigger text all through Callion")
                    Bullet("Saved contacts ring. Everyone else talks to the AI assistant first")
                    Bullet("Scam Guard texts the family guardians below")
                    Text("For a parent's phone. Turning it off puts screening back the way it was.",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item(key = "guardians") {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Filled.FamilyRestroom, AlterColors.Emerald)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Family guardians", style = MaterialTheme.typography.titleMedium)
                            Text("If a code or payment request arrives during a call with an unknown number, Callion texts them to call you.",
                                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    state.guardians.forEach { g -> PersonRow(g, AlterColors.Emerald) { actions.onRemove(g) } }
                    if (state.guardians.size < GuardianAlerts.MAX_GUARDIANS) {
                        OutlinedButton(onClick = actions.onPick, modifier = Modifier.padding(top = 4.dp)) {
                            Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (state.guardians.isEmpty()) R.string.family_add_guardians else R.string.family_add_more))
                        }
                    }
                    if (state.guardians.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Text them when Scam Guard warns me", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Switch(checked = state.guardianAlerts, onCheckedChange = actions.onGuardianAlerts, colors = alterSwitchColors())
                        }
                        if (!state.canSend) {
                            Text("Make Callion your SMS app so it can send these texts.", style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
                            TextButton(onClick = actions.onSetSmsApp) { Text("Set as SMS app") }
                        } else TextButton(onClick = { confirmTest = true }) { Text("Send them a test text") }
                    }
                }
            }
            if (state.guardians.isNotEmpty()) item(key = "preview") {
                SectionCard(title = "What they'll get") {
                    Text("“${state.preview}”", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    var name by remember(state.ownerName) { mutableStateOf(state.ownerName) }
                    OutlinedTextField(
                        name, { name = it.take(24) }, label = { Text("Your name in the text") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { actions.onOwnerName(name) }),
                        trailingIcon = { if (name != state.ownerName) TextButton(onClick = { actions.onOwnerName(name) }) { Text("Save") } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Sent from your number by your SIM. At most one text every 10 minutes and 5 a day. The code, the message and the caller's full number are never included.",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted, modifier = Modifier.padding(top = 8.dp))
                    state.lastAlert?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
        }
    }
    if (confirmTest) AppAlertDialog(
        onDismissRequest = { confirmTest = false },
        title = { Text("Send a test text?") },
        text = { Text(GuardianAlerts.invite(state.ownerName)) },
        confirmButton = { TextButton(onClick = { confirmTest = false; actions.onTest() }) { Text("Send") } },
        dismissButton = { TextButton(onClick = { confirmTest = false }) { Text("Cancel") } },
    )
}

/** The people whose calls ring straight through in Strict (1.5.0). Everyone else, saved contacts too, talks to the AI there. */
@Composable
private fun FamilyCard(state: FamilyUiState, actions: FamilyActions) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Filled.Favorite, AlterColors.Crimson)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.family_card_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.family_card_body), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        state.family.forEach { g -> PersonRow(g, AlterColors.Crimson) { actions.onRemoveFamily(g) } }
        if (state.guardians.isNotEmpty()) Text(stringResource(R.string.family_card_guardians), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
        if (state.sensitivity == Sensitivity.STRICT && state.family.isEmpty() && state.guardians.isEmpty())
            Text(stringResource(R.string.family_card_empty_strict), style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
        OutlinedButton(onClick = actions.onPickFamily, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(if (state.family.isEmpty()) R.string.family_add_family else R.string.family_add_more_family))
        }
    }
}

@Composable
private fun PersonRow(g: GuardianUi, tint: androidx.compose.ui.graphics.Color, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(g.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = tint, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(g.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(g.number, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, stringResource(R.string.family_remove_guardian, g.name), tint = AlterColors.TextMuted)
        }
    }
}

@Composable
private fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint)
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("•", color = AlterColors.Emerald, modifier = Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
