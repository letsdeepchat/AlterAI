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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Elderly
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.ContactSuggestionUi
import com.altercall.presentation.ui.model.FamilyUiState
import com.altercall.presentation.ui.model.GuardianUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.alterSwitchColors

class FamilyActions(
    val onBack: () -> Unit = {},
    val onElderMode: (Boolean) -> Unit = {},
    val onGuardianAlerts: (Boolean) -> Unit = {},
    val onAdd: (name: String, number: String) -> Unit = { _, _ -> },
    val onRemove: (GuardianUi) -> Unit = {},
    val onTest: () -> Unit = {},
    val onOwnerName: (String) -> Unit = {},
    val onSearch: (String) -> Unit = {},
    val onSetSmsApp: () -> Unit = {},
)

/** Shield › Family safety: elder mode and family guardians over SMS. Everything works without an account or server. */
@Composable
fun FamilySafetyScreen(
    state: FamilyUiState,
    suggestions: List<ContactSuggestionUi>,
    actions: FamilyActions,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var adding by remember { mutableStateOf(false) }
    var confirmTest by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Family safety", actions.onBack, subtitle = "Works over SMS. No account, no server")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    Bullet("Strict screening: unknown callers talk to the AI assistant first")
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
                    state.guardians.forEach { g ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).clip(CircleShape).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                Text(g.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = AlterColors.Emerald, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(g.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(g.number, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                            }
                            IconButton(onClick = { actions.onRemove(g) }) { Icon(Icons.Filled.Close, "Remove ${g.name}", tint = AlterColors.TextMuted) }
                        }
                    }
                    if (state.guardians.size < GuardianAlerts.MAX_GUARDIANS) {
                        OutlinedButton(onClick = { adding = true }, modifier = Modifier.padding(top = 4.dp)) {
                            Icon(Icons.Filled.PersonAdd, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(if (state.guardians.isEmpty()) "Add a guardian" else "Add another")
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
    if (adding) AddGuardianDialog(suggestions, actions.onSearch, onAdd = { n, num -> adding = false; actions.onAdd(n, num) }, onDismiss = { adding = false })
    if (confirmTest) AlertDialog(
        onDismissRequest = { confirmTest = false },
        title = { Text("Send a test text?") },
        text = { Text(GuardianAlerts.invite(state.ownerName)) },
        confirmButton = { TextButton(onClick = { confirmTest = false; actions.onTest() }) { Text("Send") } },
        dismissButton = { TextButton(onClick = { confirmTest = false }) { Text("Cancel") } },
    )
}

@Composable
internal fun AddGuardianDialog(
    suggestions: List<ContactSuggestionUi>,
    onSearch: (String) -> Unit,
    onAdd: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    val valid = GuardianAlerts.validNumber(number)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a guardian") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(30); onSearch(it) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    number, { number = it.take(20) }, label = { Text("Mobile number") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
                    isError = number.isNotBlank() && !valid,
                    supportingText = { if (number.isNotBlank() && !valid) Text("Enter a 10-digit mobile number") },
                )
                if (name.isNotBlank()) suggestions.take(4).forEach { c ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { name = c.name; number = c.number }.padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.number, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                    }
                }
                Text("Pick someone who answers their phone, like a son, daughter or neighbour. Tell them first.",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim().ifEmpty { number.trim() }, number.trim()) }, enabled = valid) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
