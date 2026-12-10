package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.components.IntentChip
import com.altercall.presentation.ui.components.LevelMeter
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.PulsingDot
import com.altercall.presentation.ui.components.RiskBadge
import com.altercall.presentation.ui.components.TranscriptBubble
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.model.InCallUiState
import com.altercall.presentation.ui.theme.AlterColors

/** Full-screen in-call + Live Screening Takeover UI. Shown over the lock screen by InCallActivity. */
@Composable
fun InCallScreen(
    state: InCallUiState,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onTakeOver: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onHold: () -> Unit,
    onKeypad: () -> Unit,
) {
    val accent = when (state.phase) {
        InCallPhase.AI_SCREENING -> AlterColors.Amber
        InCallPhase.AI_ESCALATED, InCallPhase.ACTIVE -> AlterColors.Emerald
        InCallPhase.RINGING -> AlterColors.Sky
        else -> AlterColors.TextSecondary
    }
    Surface(Modifier.fillMaxSize(), color = AlterColors.Background, contentColor = AlterColors.TextPrimary) {
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), AlterColors.Background, AlterColors.Background)))
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.phase == InCallPhase.AI_SCREENING || state.phase == InCallPhase.RINGING) { PulsingDot(accent); Spacer(Modifier.width(8.dp)) }
            Text(phaseTitle(state.phase), color = accent, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, fontSize = 13.sp)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.size(88.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(if (state.phase == InCallPhase.AI_SCREENING) Icons.Filled.SmartToy else Icons.Filled.PhoneInTalk, null, tint = accent, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(state.label, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        if (state.number != null && state.number != state.label) Text(state.number, color = AlterColors.TextSecondary)
        if (state.elapsedLabel.isNotEmpty()) Text(state.elapsedLabel, color = AlterColors.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.riskScore?.let { RiskBadge(it) }
            state.live?.intent?.let { IntentChip(it.intent) }
        }

        // Live transcript (AI vs caller)
        val live = state.live
        if (live != null && live.turns.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AlterColors.Card).padding(12.dp)) {
                state.summary?.let {
                    Pill("AI summary", AlterColors.Emerald); Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.height(10.dp))
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(live.turns) { TranscriptBubble(it.speaker, it.text, null, it.intent) }
                    if (live.partial.isNotBlank()) item { TranscriptBubble(com.altercall.domain.Speaker.CALLER, live.partial + "…", "live") }
                }
                if (state.phase == InCallPhase.AI_SCREENING) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(phaseLabel(live.phase), color = AlterColors.Amber, fontSize = 12.sp); Spacer(Modifier.width(10.dp))
                        LevelMeter(live.level, AlterColors.Amber)
                    }
                }
            }
        } else Spacer(Modifier.weight(1f))

        Spacer(Modifier.height(16.dp))
        when (state.phase) {
            InCallPhase.RINGING -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(Icons.Filled.CallEnd, "Decline", AlterColors.Crimson, onDecline)
                RoundAction(Icons.Filled.Call, "Answer", AlterColors.Emerald, onAnswer)
            }
            // The activity is closing: no buttons that would act on a call that no longer exists.
            InCallPhase.ENDED -> Spacer(Modifier.height(72.dp))
            InCallPhase.AI_SCREENING, InCallPhase.AI_ESCALATED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Button(
                    onClick = onTakeOver, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
                    shape = RoundedCornerShape(28.dp),
                ) { Icon(Icons.Filled.PhoneInTalk, null); Spacer(Modifier.width(8.dp)); Text("Take Over Call", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Spacer(Modifier.height(14.dp))
                RoundAction(Icons.Filled.CallEnd, "Hang up", AlterColors.Crimson, onHangUp)
            }
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ToggleAction(if (state.muted) Icons.Filled.MicOff else Icons.Filled.Mic, "Mute", state.muted, onMute)
                    ToggleAction(Icons.Filled.Dialpad, "Keypad", false, onKeypad)
                    ToggleAction(Icons.Filled.VolumeUp, "Speaker", state.speaker, onSpeaker)
                    ToggleAction(Icons.Filled.Pause, "Hold", state.phase == InCallPhase.HOLDING, onHold)
                }
                Spacer(Modifier.height(20.dp))
                RoundAction(Icons.Filled.CallEnd, "End", AlterColors.Crimson, onHangUp)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    }
}

private fun phaseTitle(p: InCallPhase) = when (p) {
    InCallPhase.RINGING -> "INCOMING CALL"
    InCallPhase.DIALING -> "CALLING…"
    InCallPhase.ACTIVE -> "ON CALL"
    InCallPhase.HOLDING -> "ON HOLD"
    InCallPhase.AI_SCREENING -> "AI IS SCREENING THIS CALL"
    InCallPhase.AI_ESCALATED -> "AI SAYS: WORTH TAKING"
    InCallPhase.ENDED -> "CALL ENDED"
}

@Composable
private fun RoundAction(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(color).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(6.dp)); Text(label, fontSize = 12.sp, color = AlterColors.TextSecondary)
    }
}

@Composable
private fun ToggleAction(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp).clip(CircleShape).background(if (on) AlterColors.TextPrimary else AlterColors.CardHigh).clickable(onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (on) AlterColors.Background else AlterColors.TextPrimary)
        }
        Spacer(Modifier.height(6.dp)); Text(label, fontSize = 12.sp, color = AlterColors.TextSecondary)
    }
}
