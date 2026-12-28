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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.R
import com.altercall.presentation.ui.components.CheckRow
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.PulsingDot
import com.altercall.presentation.ui.components.ScreenHeader
import com.altercall.presentation.ui.components.SegmentedControl
import com.altercall.domain.Sensitivity
import androidx.compose.material.icons.filled.Sms
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.ShieldUiState
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.alterSwitchColors

enum class RoleKind { CALL_SCREENING, DIALER, SMS }

/** Who rings and who talks to the AI in each mode, with the effect on texts. [com.altercall.ai.CallPipeline] holds the rules. */
fun sensitivityHelp(s: Sensitivity): String = when (s) {
    Sensitivity.STRICT -> "Only family rings directly. The AI answers everyone else, saved contacts included. Texts are filtered harder."
    Sensitivity.BALANCED -> "Contacts and family ring directly. The AI answers everyone else, then connects them or takes a voice note depending on why they're calling and how risky the call looks. Recommended."
    Sensitivity.CONTACTS_ONLY -> "Only saved contacts ring directly. The AI answers everyone else, even family you haven't saved. Texts from numbers you haven't saved are filtered harder."
}

@Composable
fun ShieldScreen(
    state: ShieldUiState,
    onToggleAi: (Boolean) -> Unit,
    onSetupRole: (RoleKind) -> Unit,
    onGrantMic: () -> Unit,
    onOpenSimulator: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    onSensitivity: (Sensitivity) -> Unit = {},
    onToggleOtpGuard: (Boolean) -> Unit = {},
    onCheck: () -> Unit = {},
    onHelplines: () -> Unit = {},
    onFamily: () -> Unit = {},
    onToggleScreening: (Boolean) -> Unit = {},
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ScreenHeader("Callion", "On-device call & SMS shield") {
                Pill("Offline", AlterColors.Emerald, icon = Icons.Filled.WifiOff)
            }
        }
        item { MasterToggle(state, onToggleAi) }
        item { ScreeningCard(state, onToggleScreening) }
        item { ScamGuardCard(state.otpGuard, state.reportsMade, onToggleOtpGuard, onCheck, onHelplines, onFamily) }
        item {
            SectionCard(title = "Sensitivity") {
                SegmentedControl(
                    listOf(Sensitivity.STRICT to "Strict", Sensitivity.BALANCED to "Balanced", Sensitivity.CONTACTS_ONLY to "Contacts only"),
                    state.sensitivity, onSensitivity,
                )
                Spacer(Modifier.height(6.dp))
                Text(sensitivityHelp(state.sensitivity), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                // Strict with nobody on the list would send every caller to the AI, so say so right where it's chosen.
                if (state.sensitivity == Sensitivity.STRICT && state.familyCount != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.familyCount == 0) stringResource(R.string.shield_family_none)
                            else pluralStringResource(R.plurals.shield_family_count, state.familyCount, state.familyCount),
                            style = MaterialTheme.typography.bodyMedium, color = if (state.familyCount == 0) AlterColors.Amber else AlterColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = onFamily) { Text(stringResource(if (state.familyCount == 0) R.string.shield_family_choose else R.string.shield_family_edit)) }
                    }
                }
            }
        }
        item {
            SectionCard(title = "Android roles") {
                RoleRow("Call Screening Role", "Mode A · block & silence spam before it rings",
                    state.screeningRoleHeld, state.screeningRoleAvailable) { onSetupRole(RoleKind.CALL_SCREENING) }
                Spacer(Modifier.height(10.dp))
                RoleRow("Default Phone app", "Mode B · AI answers & screens unknown callers",
                    state.dialerRoleHeld, state.dialerRoleAvailable) { onSetupRole(RoleKind.DIALER) }
                Spacer(Modifier.height(10.dp))
                RoleRow("Default SMS app", "Messages · spam texts filtered on-device",
                    state.smsRoleHeld, state.smsRoleAvailable) { onSetupRole(RoleKind.SMS) }
                if (!state.micGranted) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onGrantMic, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Mic, null); Spacer(Modifier.width(8.dp)); Text("Allow microphone for AI screening")
                    }
                }
            }
        }
        item {
            SectionCard(title = "Today") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Calls blocked", state.blockedToday, AlterColors.Crimson, Icons.Filled.CallEnd, Modifier.weight(1f))
                    Stat("AI screened", state.screenedToday, AlterColors.Amber, Icons.Filled.GppMaybe, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Total calls", state.totalToday, AlterColors.Sky, Icons.Filled.Dialpad, Modifier.weight(1f))
                    Stat("Spam texts filtered", state.spamTextsToday, AlterColors.Crimson, Icons.Filled.Sms, Modifier.weight(1f))
                }
            }
        }
        item {
            val r = state.readiness
            SectionCard(title = "Offline readiness") {
                CheckRow("Neural voice engine (Kokoro/Piper)", r.neuralDetail, r.neural)
                CheckRow("System voice fallback", r.ttsDetail, r.tts)
                CheckRow("On-device speech recognition", r.sttDetail, r.stt)
                CheckRow("Spam model (LiteRT)", r.modelDetail, r.model)
                CheckRow("Encrypted database", r.databaseDetail, r.database)
            }
        }
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(AlterColors.Sky.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Science, null, tint = AlterColors.Sky)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Try the AI screener", style = MaterialTheme.typography.titleMedium)
                        Text("Play the caller yourself — fully offline", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                    }
                    Button(onClick = onOpenSimulator, colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Sky)) { Text("Open") }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun MasterToggle(state: ShieldUiState, onToggle: (Boolean) -> Unit) {
    val active = state.aiEnabled && (state.screeningRoleHeld || state.dialerRoleHeld || state.smsRoleHeld)
    val color = when {
        !state.aiEnabled -> AlterColors.TextMuted
        active -> AlterColors.Emerald
        else -> AlterColors.Amber
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.verticalGradient(listOf(color.copy(alpha = 0.18f), AlterColors.Card)))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
            .clickable { onToggle(!state.aiEnabled) }
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.size(132.dp).clip(CircleShape).background(color.copy(alpha = 0.08f)).border(2.dp, color.copy(alpha = 0.5f), CircleShape))
            Box(Modifier.size(100.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)))
            Icon(if (active) Icons.Filled.GppGood else Icons.Filled.GppMaybe, null, tint = color, modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active) { PulsingDot(color); Spacer(Modifier.width(8.dp)) }
            Text(if (state.aiEnabled) "AI Assistant is ON" else "AI Assistant is OFF", style = MaterialTheme.typography.titleLarge)
        }
        Text(state.protectionLevel + " · " + state.sensitivity.name.lowercase().replace('_', '-') + " sensitivity",
            color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Switch(checked = state.aiEnabled, onCheckedChange = onToggle, colors = alterSwitchColors())
    }
}

/**
 * The global call-screening switch (1.2.0) and what it does, step by step: the check runs in this order for every
 * incoming call, and the AI's voice is only loaded for the last step.
 */
@Composable
private fun ScreeningCard(state: ShieldUiState, onToggle: (Boolean) -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Screen unknown callers", style = MaterialTheme.typography.titleMedium)
                Text(if (state.screeningOn) "The AI checks who's calling before your phone rings" else "Off: every call rings straight through",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            Switch(checked = state.screeningOn, onCheckedChange = onToggle, colors = alterSwitchColors())
        }
        Spacer(Modifier.height(12.dp))
        val on = state.screeningOn
        val strict = on && state.sensitivity == Sensitivity.STRICT
        when {
            strict -> FlowStep(1, "Family rings straight away", "The people you chose, and your family guardians", AlterColors.Emerald)
            state.sensitivity == Sensitivity.CONTACTS_ONLY -> FlowStep(1, "Saved contacts ring straight away", "No AI, nothing loaded", AlterColors.Emerald)
            else -> FlowStep(1, "Contacts and family ring straight away", "No AI, nothing loaded", AlterColors.Emerald)
        }
        FlowStep(2, "Numbers you blocked are declined", "Always, even with screening off", AlterColors.Crimson)
        FlowStep(3, if (strict) "Everyone else talks to the AI first" else "Unknown callers talk to the AI first", if (on) "It asks who they are and why they're calling" else "Skipped: they ring like anyone else", if (on) AlterColors.Amber else AlterColors.TextMuted)
        FlowStep(4, "Real callers ring you; the rest leave a voice note", when {
            !on -> "Skipped"
            state.sensitivity == Sensitivity.BALANCED -> "Bank 1600 lines and numbers you allowed always ring"
            else -> "You can hear how urgent it is before you call back"
        }, if (on) AlterColors.Sky else AlterColors.TextMuted)
        if (on && state.dialerRoleHeld && state.callerAudioBlocked) {
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.shield_audio_blocked), style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
        }
        if (on && !state.dialerRoleHeld) {
            Spacer(Modifier.height(4.dp))
            Text("Make Callion your phone app for the AI to answer. Until then it can only silence likely spam.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
        }
    }
}

@Composable
private fun FlowStep(n: Int, title: String, detail: String, color: Color) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text("$n", color = color, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (color == AlterColors.TextMuted) AlterColors.TextMuted else AlterColors.TextPrimary)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}

@Composable
private fun RoleRow(title: String, subtitle: String, held: Boolean, available: Boolean, onSetup: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        when {
            held -> Pill("Active", AlterColors.Emerald)
            !available -> OutlinedButton(onClick = onSetup, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Text("How to", fontSize = 13.sp)
            }
            else -> Button(onClick = onSetup, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                Text("Set up", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: Int, color: Color, icon: ImageVector, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(AlterColors.CardHigh).padding(12.dp)) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(8.dp))
        Text(value.toString(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
    }
}
