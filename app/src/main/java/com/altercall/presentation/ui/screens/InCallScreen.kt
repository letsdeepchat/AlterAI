package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Message
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import com.altercall.domain.AnswerGesture
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.SwapCalls
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.AddIcCall
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
import com.altercall.presentation.ui.components.cappedSp
import androidx.compose.ui.text.style.TextOverflow
import com.altercall.presentation.ui.components.AppDropdownMenuItem
import com.altercall.presentation.ui.components.AppDropdownMenu
import com.altercall.presentation.ui.components.AppAlertDialog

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
    /** Decline and text the caller one of the quick responses. */
    onReply: (String) -> Unit = {},
    onDtmf: (Char) -> Unit = {},
    onSwap: () -> Unit = {},
    onMerge: () -> Unit = {},
    onAddCall: () -> Unit = {},
    /** Answer the waiting call; true hangs up the current call first, false holds it. */
    onAnswerWaiting: (Boolean) -> Unit = {},
    onSeparate: (Long) -> Unit = {},
    onEndParticipant: (Long) -> Unit = {},
    onSelectSim: (String) -> Unit = {},
    /** Move the call to the Bluetooth headset or car kit, or back to the phone. */
    onBluetooth: () -> Unit = {},
    /** No Bluetooth device connected: open Android's Bluetooth settings to connect one. */
    onBluetoothSettings: () -> Unit = {},
    /** ⋮ › View contact (saved number) or Add to contacts. */
    onContact: () -> Unit = {},
    /** ⋮ › Block number: future calls and texts are declined and this call ends. */
    onBlock: () -> Unit = {},
    /** ⋮ › Note: saved with this call in the history. */
    onNote: (String) -> Unit = {},
    /** 1.3.0 · Say for me: the screening assistant says the line to the caller; true hangs up after it. */
    onSayForMe: (String, Boolean) -> Unit = { _, _ -> },
    /** Opens the ⋮ menu on first draw (screenshots only). */
    menuOpenInitially: Boolean = false,
    /** Opens the note editor on first draw (screenshots only). */
    noteOpenInitially: Boolean = false,
) {
    var showReplies by remember { mutableStateOf(false) }
    var showKeypad by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(noteOpenInitially) }
    // After a "say this and hang up" line, the call is ending: no more lines to pick.
    var endingReply by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    if (confirmBlock) AppAlertDialog(
        onDismissRequest = { confirmBlock = false },
        title = { Text("Block ${state.label.ifBlank { state.number ?: "this number" }}?") },
        text = { Text("This call ends now and future calls from this number are declined. You can unblock it in Settings › Blocked numbers.") },
        confirmButton = { TextButton(onClick = { confirmBlock = false; onBlock() }) { Text("Block", color = AlterColors.Crimson) } },
        dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("Cancel") } },
    )
    val accent = when (state.phase) {
        InCallPhase.AI_SCREENING -> AlterColors.Amber
        InCallPhase.AI_ESCALATED, InCallPhase.ACTIVE -> AlterColors.Emerald
        InCallPhase.RINGING -> AlterColors.Sky
        else -> AlterColors.TextSecondary
    }
    Surface(Modifier.fillMaxSize(), color = AlterColors.Background, contentColor = AlterColors.TextPrimary) {
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.22f), AlterColors.Background, AlterColors.Background)))
            // Keep the held-call bar and the End button clear of the status bar, camera cutout and gesture bar.
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Swap and Merge live on the held-call bar, next to the call they act on.
        state.otherCalls.forEachIndexed { i, c -> OtherCallBar(c, canSwap = state.canSwap, onSwap = onSwap, canMerge = i == 0 && state.canMerge, onMerge = onMerge) }
        Spacer(Modifier.height(if (state.otherCalls.isEmpty()) 24.dp else 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (state.phase == InCallPhase.AI_SCREENING || state.phase == InCallPhase.RINGING) { PulsingDot(accent); Spacer(Modifier.width(8.dp)) }
            Text(phaseTitle(state.phase), color = accent, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, fontSize = 13.sp)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.size(88.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(if (state.phase == InCallPhase.AI_SCREENING) Icons.Filled.SmartToy else Icons.Filled.PhoneInTalk, null, tint = accent, modifier = Modifier.size(42.dp))
        }
        Spacer(Modifier.height(14.dp))
        // Capped so a number still fits on one line at the largest font sizes (uncapped, 200 % showed only "+91").
        Text(state.label, style = MaterialTheme.typography.headlineMedium, fontSize = cappedSp(20.sp, 1.1f),
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        if (state.number != null && state.number != state.label) Text(state.number, color = AlterColors.TextSecondary)
        if (state.elapsedLabel.isNotEmpty()) Text(state.elapsedLabel, color = AlterColors.TextSecondary, fontSize = 14.sp)
        if (state.showSpamId) state.callerInfo.forEach {
            Text(it, color = AlterColors.Sky, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        }
        // Copilot: what an unknown caller is probably calling about, before anyone speaks (on-device clues only).
        if (state.showSpamId && state.predicted != null && state.live?.intent == null) {
            Spacer(Modifier.height(8.dp))
            Pill(state.predicted, AlterColors.Sky, icon = Icons.Filled.AutoAwesome)
            state.predictedWhy?.takeIf { why -> state.callerInfo.none { why.contains(it) || it.contains(why) } }?.let {
                Text(it, color = AlterColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Once the caller has spoken, the explained risk card below replaces the pre-answer score.
            if (state.showSpamId && (state.risk == null || state.risk.level < com.altercall.ai.guard.RiskLevel.MEDIUM)) state.riskScore?.let { RiskBadge(it) }
            state.live?.intent?.let { IntentChip(it.intent) }
        }
        if (state.showSpamId && state.phase == InCallPhase.RINGING && (state.riskScore ?: 0.0) >= 0.35 && state.reason != null) {
            Spacer(Modifier.height(6.dp))
            Text(state.reason, color = AlterColors.Amber, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        if (state.guardWatching) {
            Spacer(Modifier.height(6.dp))
            Pill("Scam Guard: never share an OTP on a call", AlterColors.Emerald, icon = Icons.Filled.Shield)
        }
        val risk = state.risk
        if (state.showSpamId && risk != null && risk.level >= com.altercall.ai.guard.RiskLevel.MEDIUM) {
            Spacer(Modifier.height(10.dp))
            RiskCard(risk, slim = true)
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
        } else if (state.sims.isNotEmpty() && state.phase == InCallPhase.DIALING) {
            Spacer(Modifier.height(18.dp))
            SimChooser(state.sims, onSelectSim)
            Spacer(Modifier.weight(1f))
        } else if (state.participants.isNotEmpty() && !showKeypad) {
            Spacer(Modifier.height(14.dp))
            // The card hugs its rows; with a long list it fills the free space and scrolls.
            Box(Modifier.weight(1f).fillMaxWidth()) { ConferenceMembers(state.participants, onSeparate, onEndParticipant, Modifier) }
        } else if (showNote && state.phase != InCallPhase.RINGING && state.phase != InCallPhase.ENDED) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) { NoteEditor(state.note.orEmpty(), onChange = onNote, onDone = { onNote(it); showNote = false }) }
        } else if (showKeypad && (state.phase == InCallPhase.ACTIVE || state.phase == InCallPhase.HOLDING)) {
            Spacer(Modifier.weight(1f))
            InCallKeypad(onDtmf)
        } else if (showReplies && state.phase == InCallPhase.RINGING) {
            Spacer(Modifier.height(14.dp))
            Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AlterColors.Card).padding(8.dp)) {
                Text("Decline and send", color = AlterColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(state.quickResponses) { r ->
                        Text(r, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { showReplies = false; onReply(r) }.padding(horizontal = 12.dp, vertical = 12.dp))
                    }
                }
            }
        } else Spacer(Modifier.weight(1f))

        Spacer(Modifier.height(16.dp))
        when (state.phase) {
            InCallPhase.RINGING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (state.quickResponses.isNotEmpty()) {
                    TextButton(onClick = { showReplies = !showReplies }) {
                        Icon(Icons.Filled.Message, null, tint = AlterColors.TextSecondary); Spacer(Modifier.width(6.dp))
                        Text(if (showReplies) "Hide replies" else "Message", color = AlterColors.TextSecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (state.waitingBehind != null) {
                    Text("You're on a call with ${state.waitingBehind}", color = AlterColors.TextSecondary, fontSize = 13.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        RoundAction(Icons.Filled.CallEnd, "Decline", AlterColors.Crimson, onDecline)
                        RoundAction(Icons.Filled.PhoneForwarded, "End & answer", AlterColors.Amber) { onAnswerWaiting(true) }
                        RoundAction(Icons.Filled.Call, "Hold & answer", AlterColors.Emerald) { onAnswerWaiting(false) }
                    }
                } else if (state.gesture == AnswerGesture.SWIPE) SwipeToAnswer(onAnswer, onDecline)
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RoundAction(Icons.Filled.CallEnd, "Decline", AlterColors.Crimson, onDecline)
                    RoundAction(Icons.Filled.Call, "Answer", AlterColors.Emerald, onAnswer)
                }
            }
            // The activity is closing: no buttons that would act on a call that no longer exists.
            InCallPhase.ENDED -> Spacer(Modifier.height(72.dp))
            InCallPhase.AI_SCREENING, InCallPhase.AI_ESCALATED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // While the assistant is still on the line (not yet ringing you), tap a line for it to say.
                val live = state.live
                if (state.phase == InCallPhase.AI_SCREENING && live != null && live.resolution == null && !endingReply) {
                    Column(Modifier.fillMaxWidth()) {
                        CallReplyChips(live.intent?.intent, compact = true) { text, end -> if (end) endingReply = true; onSayForMe(text, end) }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Button(
                    onClick = onTakeOver, modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
                    shape = RoundedCornerShape(28.dp),
                ) { Icon(Icons.Filled.PhoneInTalk, null); Spacer(Modifier.width(8.dp)); Text("Take Over Call", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                Spacer(Modifier.height(14.dp))
                RoundAction(Icons.Filled.CallEnd, "Hang up", AlterColors.Crimson, onHangUp)
            }
            // 1.2.0: the controls you need mid-call stay on screen (Mute, Speaker, Hold, Keypad, Bluetooth); the rest
            // (add call, contact, note, block, recording) is one tap away under More.
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ToggleAction(if (state.muted) Icons.Filled.MicOff else Icons.Filled.Mic, "Mute", state.muted, onMute)
                    ToggleAction(Icons.AutoMirrored.Filled.VolumeUp, "Speaker", state.speaker, onSpeaker)
                    ToggleAction(Icons.Filled.Pause, if (state.phase == InCallPhase.HOLDING) "Resume" else "Hold", state.phase == InCallPhase.HOLDING, onHold)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ToggleAction(Icons.Filled.Dialpad, "Keypad", showKeypad, onClick = { showKeypad = !showKeypad; if (showKeypad) showNote = false; onKeypad() })
                    if (state.bluetoothAvailable) {
                        ToggleAction(if (state.bluetoothOn) Icons.Filled.BluetoothAudio else Icons.Filled.Bluetooth,
                            state.bluetoothName ?: "Bluetooth", state.bluetoothOn, onBluetooth)
                    } else ToggleAction(Icons.Filled.BluetoothDisabled, "Bluetooth", false, onBluetoothSettings, dimmed = true)
                    MoreAction(state, menuOpenInitially, onAddCall = onAddCall, onMerge = onMerge, onContact = onContact, onBlock = { confirmBlock = true },
                        onNote = { showNote = true; showKeypad = false })
                }
                Spacer(Modifier.height(20.dp))
                RoundAction(Icons.Filled.CallEnd, "End", AlterColors.Crimson, onHangUp)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    }
}

/** "On hold · Mom   Swap": the other call while you talk on this one. */
@Composable
private fun OtherCallBar(
    call: com.altercall.presentation.ui.model.OtherCallUi, canSwap: Boolean, onSwap: () -> Unit,
    canMerge: Boolean = false, onMerge: () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(16.dp)).background(AlterColors.Card)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Pause, null, tint = AlterColors.Amber, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(call.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(call.status, color = AlterColors.TextSecondary, fontSize = 12.sp)
        }
        if (canMerge) TextButton(onClick = onMerge) {
            Icon(Icons.Filled.CallMerge, null, tint = AlterColors.Sky); Spacer(Modifier.width(4.dp))
            Text("Merge", color = AlterColors.Sky, maxLines = 1)
        }
        if (canSwap) TextButton(onClick = onSwap) {
            Icon(Icons.Filled.SwapCalls, null, tint = AlterColors.Emerald); Spacer(Modifier.width(4.dp))
            Text("Swap", color = AlterColors.Emerald, maxLines = 1)
        }
    }
}

/**
 * More (⋮): what you need less often during a call. Recording is listed but switched off, with the reason, because
 * Android doesn't let a dialer that isn't part of the phone's system record call audio; Callion never pretends to.
 */
@Composable
private fun MoreAction(
    state: InCallUiState, openInitially: Boolean,
    onAddCall: () -> Unit, onMerge: () -> Unit, onContact: () -> Unit, onBlock: () -> Unit, onNote: () -> Unit,
) {
    var open by remember { mutableStateOf(openInitially) }
    Box {
        ToggleAction(Icons.Filled.MoreVert, "More", open, onClick = { open = true })
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.background(AlterColors.CardHigh)) {
            if (state.canAddCall) MenuRow(Icons.Filled.AddIcCall, "Add call") { open = false; onAddCall() }
            if (state.canMerge && state.otherCalls.isEmpty()) MenuRow(Icons.Filled.CallMerge, "Merge calls") { open = false; onMerge() }
            if (state.number != null) {
                if (state.known) MenuRow(Icons.Filled.Person, "View contact") { open = false; onContact() }
                else MenuRow(Icons.Filled.PersonAdd, "Add to contacts") { open = false; onContact() }
            }
            MenuRow(Icons.Filled.EditNote, if (state.note.isNullOrBlank()) "Take a note" else "Edit note") { open = false; onNote() }
            if (state.number != null && !state.known) MenuRow(Icons.Filled.Block, "Block number", "Ends this call. Future calls and texts are declined", AlterColors.Crimson) { open = false; onBlock() }
            MenuRow(Icons.Filled.FiberManualRecord, "Record call", "Android doesn't let dialer apps record calls", enabled = false) {}
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, subtitle: String? = null, tint: Color = AlterColors.TextPrimary, enabled: Boolean = true, onClick: () -> Unit) {
    AppDropdownMenuItem(
        text = {
            Column {
                Text(title, color = if (enabled) tint else AlterColors.TextMuted)
                subtitle?.let { Text(it, fontSize = cappedSp(12.sp), color = AlterColors.TextMuted) }
            }
        },
        leadingIcon = { Icon(icon, null, tint = if (enabled) tint else AlterColors.TextMuted) },
        enabled = enabled, onClick = onClick,
    )
}

/** ⋮ › Note: jot something down while you talk. Saved with this call as you type; the call summary turns to-dos into action items. */
@Composable
private fun NoteEditor(initial: String, onChange: (String) -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AlterColors.Card).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Note for this call", color = AlterColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { onDone(text) }) { Text("Done", color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold) }
        }
        OutlinedTextField(
            // Saved as you type, so a call that ends with the note still open keeps it.
            value = text, onValueChange = { text = it.take(2_000); onChange(text) },
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 120.dp),
            placeholder = { Text("Names, numbers, \"call back tomorrow at 5\"…", color = AlterColors.TextMuted) },
        )
        Text("Saved on this phone with the call. To-dos become action items in the call summary.",
            fontSize = 12.sp, color = AlterColors.TextMuted, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Dual-SIM "Ask every time": the call waits here until a SIM is picked. */
@Composable
private fun SimChooser(sims: List<com.altercall.presentation.ui.model.SimOptionUi>, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AlterColors.Card).padding(14.dp)) {
        Text("Call using", color = AlterColors.TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        sims.forEach { sim ->
            Button(
                onClick = { onSelect(sim.id) }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AlterColors.CardHigh, contentColor = AlterColors.TextPrimary),
                shape = RoundedCornerShape(14.dp),
            ) { Icon(Icons.Filled.SimCard, null, tint = AlterColors.Emerald); Spacer(Modifier.width(10.dp)); Text(sim.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** People in the conference, each with Private (split off) and End when the network allows it. */
@Composable
private fun ConferenceMembers(
    members: List<com.altercall.presentation.ui.model.ConferenceMemberUi>,
    onSeparate: (Long) -> Unit, onEnd: (Long) -> Unit, modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(AlterColors.Card).padding(12.dp)) {
        Text("In this call · ${members.size}", color = AlterColors.TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        LazyColumn {
            items(members, key = { it.key }) { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (m.canSeparate) TextButton(onClick = { onSeparate(m.key) }) { Text("Private", color = AlterColors.Sky, maxLines = 1) }
                    if (m.canEnd) TextButton(onClick = { onEnd(m.key) }) { Text("End", color = AlterColors.Crimson, maxLines = 1) }
                }
            }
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
    Column(Modifier.width(100.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(68.dp).clip(CircleShape).background(color).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = cappedSp(12.sp), color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ToggleAction(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit, dimmed: Boolean = false) {
    Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(62.dp).clip(CircleShape).background(if (on) AlterColors.TextPrimary else AlterColors.CardHigh)
            .semantics { role = Role.Button; stateDescription = if (on) "On" else "Off" }
            .clickable(onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = when { on -> AlterColors.Background; dimmed -> AlterColors.TextMuted; else -> AlterColors.TextPrimary })
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = cappedSp(12.sp), color = if (dimmed) AlterColors.TextMuted else AlterColors.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Incoming call gesture "Swipe to answer": drag the handle right to answer, left to decline (the ends are tappable too). */
@Composable
private fun SwipeToAnswer(onAnswer: () -> Unit, onDecline: () -> Unit) {
    var width by remember { mutableStateOf(0) }
    var offset by remember { mutableStateOf(0f) }
    val half = width / 2f
    val handle = 64.dp
    Box(
        Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(38.dp)).background(AlterColors.Card)
            .onSizeChanged { width = it.width },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Decline", color = AlterColors.Crimson, fontWeight = FontWeight.SemiBold, fontSize = cappedSp(16.sp, 1.1f), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onDecline).padding(8.dp))
            Spacer(Modifier.weight(1f))
            Text("Answer ›", color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold, fontSize = cappedSp(16.sp, 1.1f), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onAnswer).padding(8.dp))
        }
        val tint = when {
            offset > half * 0.25f -> AlterColors.Emerald
            offset < -half * 0.25f -> AlterColors.Crimson
            else -> AlterColors.Sky
        }
        Box(
            Modifier.offset { IntOffset(offset.roundToInt(), 0) }.size(handle).clip(CircleShape).background(tint)
                .pointerInput(width) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                offset > half * 0.55f -> onAnswer()
                                offset < -half * 0.55f -> onDecline()
                            }
                            offset = 0f
                        },
                        onDragCancel = { offset = 0f },
                    ) { change, dx ->
                        change.consume()
                        val limit = (half - handle.toPx() / 2).coerceAtLeast(0f)
                        offset = (offset + dx).coerceIn(-limit, limit)
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Call, "Swipe right to answer, left to decline", tint = Color.White, modifier = Modifier.size(28.dp)) }
    }
}

private val DTMF_KEYS = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')

@Composable
private fun InCallKeypad(onDtmf: (Char) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(typed.takeLast(20).ifEmpty { " " }, fontSize = 26.sp, color = AlterColors.TextPrimary)
        Spacer(Modifier.height(8.dp))
        DTMF_KEYS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { k ->
                    Box(
                        Modifier.padding(4.dp).size(width = 84.dp, height = 52.dp).clip(RoundedCornerShape(26.dp)).background(AlterColors.CardHigh)
                            .clickable { typed += k; onDtmf(k) },
                        contentAlignment = Alignment.Center,
                    ) { Text(k.toString(), fontSize = 24.sp) }
                }
            }
        }
    }
}
