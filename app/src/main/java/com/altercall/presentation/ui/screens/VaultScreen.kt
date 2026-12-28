package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.altercall.R
import com.altercall.presentation.ui.model.KeyStorageUi
import com.altercall.presentation.ui.model.PrivacyUi
import com.altercall.presentation.ui.model.SmsAccessUi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.LiveScreeningState
import com.altercall.ai.ScreeningStateMachine
import com.altercall.presentation.ui.components.IntentChip
import com.altercall.presentation.ui.components.LevelMeter
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.PulsingDot
import com.altercall.presentation.ui.components.ScreenHeader
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.components.TranscriptBubble
import com.altercall.presentation.ui.components.VoiceNoteCard
import com.altercall.presentation.ui.model.VaultUiState
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.MonoStyle
import com.altercall.presentation.ui.components.AppDropdownMenuItem
import com.altercall.presentation.ui.components.AppDropdownMenu
import com.altercall.presentation.ui.components.AppAlertDialog

@Composable
fun VaultScreen(
    state: VaultUiState,
    onStartSimulator: () -> Unit,
    onStopSimulator: () -> Unit,
    onGrantMic: () -> Unit,
    onWipe: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    /** 1.3.0: a tapped reply for the assistant to say; true = hang up after it. */
    onReply: (String, Boolean) -> Unit = { _, _ -> },
    /** 1.5.0: play back the voice note you left as the mock caller. */
    onPlayVoiceNote: () -> Unit = {},
    onSeekVoiceNote: (Long) -> Unit = {},
    /** 1.4.0: the Secret vault card (set up / change / forgot / turn off). */
    secretVault: (@Composable () -> Unit)? = null,
) {
    var confirmWipe by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenHeader("Vault & Simulator", "Secret vault · privacy check · offline test mode") }
        if (secretVault != null) item(key = "secret-vault") { secretVault() }
        item { Simulator(state, onStartSimulator, onStopSimulator, onGrantMic, onReply, onPlayVoiceNote, onSeekVoiceNote) }
        item(key = "privacy") { PrivacyCheck(state.privacy) }
        item {
            SectionCard(title = "Danger zone") {
                Text("Cryptographic wipe destroys the hardware-backed key first, making every stored call, rule and transcript permanently unreadable — then deletes the files.",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { confirmWipe = true }, enabled = !state.wiping, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Crimson, contentColor = Color.White),
                ) { Icon(Icons.Filled.DeleteForever, null); Spacer(Modifier.width(8.dp)); Text(if (state.wiping) "Wiping…" else "Wipe everything") }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (confirmWipe) {
        AppAlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Wipe all data?") },
            text = { Text("This cannot be undone. Call history, transcripts, rules and settings will be destroyed.") },
            confirmButton = { TextButton(onClick = { confirmWipe = false; onWipe() }) { Text("Wipe", color = AlterColors.Crimson) } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel") } },
            containerColor = AlterColors.Card,
        )
    }
}

/**
 * Vault tab › Privacy check (1.4.0): measured live, said in plain words. A headline for the network counter, then one
 * row per fact with an icon, a label and a short value that wraps instead of overflowing. No cipher names, flags or
 * monospaced dumps.
 */
@Composable
private fun PrivacyCheck(p: PrivacyUi) {
    SectionCard(title = stringResource(R.string.privacy_title)) {
        val sent = p.txBytes
        val (headline, tint) = when {
            sent == null -> stringResource(R.string.privacy_headline_unknown) to AlterColors.TextSecondary
            sent == 0L -> stringResource(R.string.privacy_headline_none) to AlterColors.Emerald
            else -> stringResource(R.string.privacy_headline_some) to AlterColors.Amber
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(if (sent == 0L) Icons.Filled.CloudOff else Icons.Filled.Cloud, null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(headline, style = MaterialTheme.typography.titleMedium)
                if (sent != null) Text(
                    stringResource(R.string.privacy_traffic, bytes(sent), bytes(p.rxBytes ?: 0L)),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                )
            }
        }
        Text(stringResource(R.string.privacy_traffic_note), style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
        HorizontalDivider(color = AlterColors.Outline.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 6.dp))
        AuditRow(Icons.Filled.Public, R.string.privacy_internet,
            stringResource(if (p.internetDeclared) R.string.privacy_internet_declared else R.string.privacy_internet_none), !p.internetDeclared)
        AuditRow(Icons.Filled.Sms, R.string.privacy_sms, stringResource(when (p.sms) {
            SmsAccessUi.ROLE_ONLY -> R.string.privacy_sms_role
            SmsAccessUi.OUTSIDE_ROLE -> R.string.privacy_sms_outside
            SmsAccessUi.NONE -> R.string.privacy_sms_none
        }), p.smsOk)
        AuditRow(Icons.Filled.History, R.string.privacy_call_log,
            stringResource(if (p.callLogDeclared) R.string.privacy_requested else R.string.privacy_never), !p.callLogDeclared)
        AuditRow(Icons.Filled.Lock, R.string.privacy_storage, stringResource(R.string.privacy_storage_value), true)
        AuditRow(Icons.Filled.Key, R.string.privacy_key, stringResource(when (p.keyStorage) {
            KeyStorageUi.STRONGBOX -> R.string.privacy_key_strongbox
            KeyStorageUi.SECURE_HARDWARE, KeyStorageUi.UNKNOWN -> R.string.privacy_key_hardware
            KeyStorageUi.SOFTWARE -> R.string.privacy_key_software
        }), true)
        AuditRow(Icons.Filled.Block, R.string.privacy_trackers, stringResource(R.string.privacy_trackers_value), true)
        AuditRow(Icons.Filled.AutoDelete, R.string.privacy_purge, pluralStringResource(R.plurals.privacy_purge_value, p.retentionDays, p.retentionDays), true)
    }
}

/** "0 B", "12 KB", "3.4 MB": byte counts people can read. */
private fun bytes(n: Long): String = when {
    n < 1_024 -> "$n B"
    n < 1_024 * 1_024 -> "${n / 1_024} KB"
    else -> String.format(java.util.Locale.getDefault(), "%.1f MB", n / (1_024.0 * 1_024.0))
}

@Composable
private fun AuditRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, value: String, good: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = if (good) AlterColors.TextSecondary else AlterColors.Amber,
            textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Icon(if (good) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
            tint = if (good) AlterColors.Emerald else AlterColors.Amber, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun Simulator(
    state: VaultUiState, onStart: () -> Unit, onStop: () -> Unit, onGrantMic: () -> Unit, onReply: (String, Boolean) -> Unit,
    onPlayVoiceNote: () -> Unit, onSeekVoiceNote: (Long) -> Unit,
) {
    val sim = state.simulator
    val live = sim.live
    SectionCard(title = "Offline AI call simulator", trailing = {
        if (sim.running) Row(verticalAlignment = Alignment.CenterVertically) { PulsingDot(AlterColors.Amber, 8.dp); Spacer(Modifier.width(6.dp)); Text(phaseLabel(live.phase), fontSize = 12.sp, color = AlterColors.Amber) }
        else Pill(if (live.sttMode == LiveScreeningState.SttMode.ON_DEVICE) "On-device STT" else "VAD fallback", AlterColors.Sky)
    }) {
        Text("You play the caller. Hear the greeting, answer into the mic, and watch the local intent classifier decide — no second phone, no network.",
            style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        if (live.voiceLabel.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Pill("Voice: " + live.voiceLabel, if (live.voiceLabel.startsWith("System")) AlterColors.TextMuted else AlterColors.Emerald)
        }
        Spacer(Modifier.height(10.dp))
        if (live.turns.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AlterColors.Background).padding(10.dp)) {
                live.turns.takeLast(8).forEach { TranscriptBubble(it.speaker, it.text, null, it.intent) }
                if (live.partial.isNotBlank()) TranscriptBubble(com.altercall.domain.Speaker.CALLER, live.partial + "…", "live")
            }
            Spacer(Modifier.height(10.dp))
        }
        if (live.keepingBusy && live.resolution == null) {
            Pill("Keeping a scammer busy · nothing real is shared", AlterColors.Amber); Spacer(Modifier.height(10.dp))
        }
        if (sim.running && live.resolution == null && live.phase != LiveScreeningState.Phase.GREETING) {
            CallReplyChips(live.intent?.intent, onReply = onReply)
            Spacer(Modifier.height(10.dp))
        }
        if (sim.running && (live.phase == LiveScreeningState.Phase.LISTENING || live.phase == LiveScreeningState.Phase.RECORDING)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Mic, null, tint = AlterColors.Amber); Spacer(Modifier.width(8.dp))
                LevelMeter(live.level, AlterColors.Amber)
            }
            Spacer(Modifier.height(10.dp))
        }
        live.intent?.let { i ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Intent", color = AlterColors.TextSecondary, fontSize = 13.sp); Spacer(Modifier.width(8.dp))
                IntentChip(i.intent); Spacer(Modifier.width(8.dp))
                Text("${(i.confidence * 100).toInt()}% conf.", fontSize = 12.sp, color = AlterColors.TextMuted)
                i.extractedName?.let { Spacer(Modifier.width(8.dp)); Text("· $it", fontSize = 12.sp, color = AlterColors.TextSecondary) }
            }
            if (i.matchedTerms.isNotEmpty()) Text("cues: " + i.matchedTerms.take(6).joinToString(), style = MonoStyle, color = AlterColors.TextMuted)
            Spacer(Modifier.height(8.dp))
        }
        live.resolution?.let { r ->
            val (txt, c) = when (r) {
                ScreeningStateMachine.Resolution.REJECTED_SPAM -> "Decision: reject as spam & hang up" to AlterColors.Crimson
                ScreeningStateMachine.Resolution.REJECTED_DEAD_AIR -> "Decision: nobody spoke, hang up" to AlterColors.Crimson
                ScreeningStateMachine.Resolution.ESCALATED -> "Decision: ring you with summary" to AlterColors.Emerald
                ScreeningStateMachine.Resolution.MESSAGE_TAKEN -> "Decision: voice note taken" to AlterColors.Amber
                ScreeningStateMachine.Resolution.NO_MESSAGE -> "Asked for a voice note, none left" to AlterColors.TextSecondary
                ScreeningStateMachine.Resolution.REPLIED -> "Decision: reply for you & hang up" to AlterColors.Sky
                ScreeningStateMachine.Resolution.FAILED_OPEN -> "Engine unavailable → would ring normally" to AlterColors.Amber
                else -> "Ended" to AlterColors.TextSecondary
            }
            Pill(txt, c); Spacer(Modifier.height(10.dp))
        }
        sim.voiceNote?.let { v ->
            VoiceNoteCard(v, sim.voicePlayback, locked = false, onPlayPause = onPlayVoiceNote, onSeek = onSeekVoiceNote, onUnlock = {})
            Spacer(Modifier.height(10.dp))
        }
        when {
            !sim.micGranted -> OutlinedButton(onClick = onGrantMic, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Mic, null); Spacer(Modifier.width(8.dp)); Text("Allow microphone") }
            sim.running -> OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop simulation") }
            else -> Button(onClick = onStart, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Sky)) {
                Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text(if (live.turns.isEmpty()) "Start mock call" else "Run again")
            }
        }
    }
}

fun phaseLabel(p: LiveScreeningState.Phase) = when (p) {
    LiveScreeningState.Phase.IDLE -> "Idle"
    LiveScreeningState.Phase.GREETING -> "Greeting"
    LiveScreeningState.Phase.LISTENING -> "Listening"
    LiveScreeningState.Phase.THINKING -> "Classifying"
    LiveScreeningState.Phase.PROBING -> "Follow-up"
    LiveScreeningState.Phase.RECORDING -> "Recording voice note"
    LiveScreeningState.Phase.CLOSING -> "Closing"
    LiveScreeningState.Phase.ESCALATED -> "Escalated"
    LiveScreeningState.Phase.DONE -> "Done"
    LiveScreeningState.Phase.FAILED -> "Fallback"
}

/**
 * Lines the user can tap for the assistant to say to the caller, picked for what the caller said. Lines that hang up
 * afterwards carry an end-call mark. [compact] puts them in one sideways-scrolling row (the live call screen, where the
 * transcript needs the height).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CallReplyChips(intent: com.altercall.domain.CallerIntent?, compact: Boolean = false, onReply: (String, Boolean) -> Unit) {
    val replies = com.altercall.ai.receptionist.CallQuickReplies.forIntent(intent)
    if (compact && androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f) {
        // Largest font sizes: one button and a menu, so the transcript keeps its room on the call screen.
        var open by remember { mutableStateOf(false) }
        Box {
            androidx.compose.material3.OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Say for me…", color = AlterColors.TextPrimary)
            }
            AppDropdownMenu(open, onDismissRequest = { open = false }) {
                replies.forEach { r ->
                    AppDropdownMenuItem(
                        text = { Text(r.text) },
                        onClick = { open = false; onReply(r.text, r.endsCall) },
                        trailingIcon = if (r.endsCall) { { Icon(Icons.Filled.CallEnd, contentDescription = "Hangs up after", tint = AlterColors.Sky) } } else null,
                    )
                }
            }
        }
        return
    }
    Text("Say for me", fontSize = if (compact) com.altercall.presentation.ui.components.cappedSp(12.sp) else 12.sp, color = AlterColors.TextSecondary)
    Spacer(Modifier.height(6.dp))
    val chip: @Composable (com.altercall.ai.receptionist.CallQuickReply) -> Unit = { r ->
        Row(
            Modifier.then(if (compact) Modifier.widthIn(max = 230.dp) else Modifier)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, (if (r.endsCall) AlterColors.Sky else AlterColors.Emerald).copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .clickable(onClickLabel = if (r.endsCall) "Say this and hang up" else "Say this") { onReply(r.text, r.endsCall) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // On the call screen the size is capped, so the lines stay readable without pushing the transcript away.
            Text(r.text, fontSize = if (compact) com.altercall.presentation.ui.components.cappedSp(13.sp) else 13.sp, color = AlterColors.TextPrimary, maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (r.endsCall) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Filled.CallEnd, contentDescription = null, tint = AlterColors.Sky, modifier = Modifier.size(14.dp))
            }
        }
    }
    if (compact) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        replies.forEach { chip(it) }
    } else androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        replies.forEach { chip(it) }
    }
}
