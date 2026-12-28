package com.altercall.presentation.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.altercall.domain.RuleType
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.ScreenHeader
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.components.SegmentedControl
import com.altercall.presentation.ui.theme.alterSwitchColors
import com.altercall.presentation.ui.model.RuleUi
import com.altercall.presentation.ui.model.RulesUiState
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.MonoStyle

@Composable
fun RulesScreen(
    state: RulesUiState,
    onAddRule: (RuleType, String, String?) -> Unit,
    onDeleteRule: (RuleUi) -> Unit,
    /** Saves name + greeting together (see SettingsRepository.saveScript). */
    onSaveScript: (name: String, greeting: String) -> Unit,
    onRetention: (Int) -> Unit,
    onBiometric: (Boolean) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    voiceActions: VoiceActions = VoiceActions(),
    onReceptionist: (com.altercall.ai.receptionist.ReceptionistRules) -> Unit = {},
) {
    var newType by remember { mutableStateOf(RuleType.BLOCK) }
    var newPattern by remember { mutableStateOf("") }
    var name by remember(state.userName) { mutableStateOf(state.userName) }
    var greeting by remember(state.greeting) { mutableStateOf(state.greeting) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenHeader("Rules", "Custom filtering · stored encrypted") }
        item {
            SectionCard(title = "Add rule") {
                val types = listOf(RuleType.ALLOW to "Allow", RuleType.BLOCK to "Block", RuleType.PREFIX_BLOCK to "Series ✕", RuleType.PREFIX_ALLOW to "Series ✓")
                SegmentedControl(types, newType, { newType = it })
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newPattern, onValueChange = { newPattern = it }, singleLine = true,
                        placeholder = { Text(if (newType.name.startsWith("PREFIX")) "e.g. +91140" else "e.g. +14155550132") },
                        modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onAddRule(newType, newPattern, null); newPattern = "" }, enabled = newPattern.isNotBlank()) {
                        Icon(Icons.Filled.Add, null)
                    }
                }
            }
        }
        item {
            SectionCard(title = "Your rules (${state.rules.size})") {
                if (state.rules.isEmpty()) Text("No rules yet.", color = AlterColors.TextMuted)
                state.rules.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val (label, color) = when (r.type) {
                            RuleType.ALLOW -> "ALLOW" to AlterColors.Emerald
                            RuleType.BLOCK -> "BLOCK" to AlterColors.Crimson
                            RuleType.PREFIX_BLOCK -> "SERIES ✕" to AlterColors.Crimson
                            RuleType.PREFIX_ALLOW -> "SERIES ✓" to AlterColors.Emerald
                        }
                        Pill(label, color)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.pattern + if (r.type.name.startsWith("PREFIX")) "…" else "", style = MonoStyle)
                            r.label?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted) }
                        }
                        IconButton(onClick = { onDeleteRule(r) }) { Icon(Icons.Filled.Delete, "Delete", tint = AlterColors.TextMuted) }
                    }
                }
            }
        }
        item {
            SectionCard(title = "AI greeting script") {
                val focus = LocalFocusManager.current
                val keyboard = LocalSoftwareKeyboardController.current
                val changed = name != state.userName || greeting != state.greeting
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your name (spoken by the AI)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = greeting, onValueChange = { greeting = it }, label = { Text("Greeting · [User Name] is replaced") },
                    minLines = 3, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        // Close the keyboard and release focus first, so the fields aren't mid-edit when the saved values come back.
                        focus.clearFocus(); keyboard?.hide()
                        onSaveScript(name, greeting)
                    },
                    enabled = changed, modifier = Modifier.align(Alignment.End),
                ) { Text("Save script") }
            }
        }
        item { ReceptionistCard(state.receptionist, onReceptionist) }
        item { VoiceStyleSection(state.voice, voiceActions) }
        item {
            SectionCard(title = "Privacy") {
                Text("Auto-delete transcripts and voice notes after", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                val ret = listOf(7, 30, 90)
                SegmentedControl(ret.map { it to "$it days" }, state.retentionDays, onRetention)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Biometric lock for transcripts and voice notes", style = MaterialTheme.typography.bodyMedium)
                        Text("Fingerprint, face or PIN before opening a conversation", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
                    }
                    Switch(checked = state.biometricLock, onCheckedChange = onBiometric, colors = alterSwitchColors())
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
