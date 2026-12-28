package com.altercall.presentation.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.R
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.IntentChip
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.RiskBadge
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.components.TranscriptBubble
import com.altercall.presentation.ui.components.VoiceNoteCard
import com.altercall.presentation.ui.components.outcomeColor
import com.altercall.presentation.ui.components.outcomeLabel
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerSearchUi
import com.altercall.presentation.ui.model.SearchScope
import com.altercall.presentation.ui.model.isSpamOutcome
import com.altercall.ai.guard.RiskLevel
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.largeFont

/** How a call-log row shows its direction / result. */
private data class CallKind(val icon: ImageVector, val tint: Color, val label: String)

private fun kindOf(item: CallItemUi): CallKind = when {
    item.direction == CallDirection.OUTGOING -> CallKind(Icons.AutoMirrored.Filled.CallMade, AlterColors.Sky, "Outgoing")
    item.outcome == CallOutcome.BLOCKED -> CallKind(Icons.Filled.Block, AlterColors.Crimson, "Blocked")
    item.outcome == CallOutcome.AI_REJECTED -> CallKind(Icons.Filled.SmartToy, AlterColors.Crimson, "Rejected by AI")
    item.outcome == CallOutcome.MISSED -> CallKind(Icons.AutoMirrored.Filled.CallMissed, AlterColors.Crimson, "Missed")
    item.outcome == CallOutcome.DECLINED -> CallKind(Icons.Filled.CallEnd, AlterColors.Crimson, "Declined")
    item.decision == ScreeningDecision.SCREEN_WITH_AI -> CallKind(Icons.Filled.SmartToy, AlterColors.Amber, outcomeLabel(item.outcome))
    else -> CallKind(Icons.AutoMirrored.Filled.CallReceived, AlterColors.Emerald, "Incoming")
}

/**
 * Call history: incoming, outgoing, missed and AI-screened calls, newest first, behind the keypad.
 * A row expands to the AI's verdict, the transcript and actions; Recordings (screened calls) have a
 * Play button that reads the saved conversation aloud.
 */
@Composable
fun RecentsList(
    state: ActivityUiState,
    actions: RecentsActions,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (state.items.isEmpty()) {
            item {
                SectionCard(Modifier.padding(top = 6.dp)) {
                    Text(
                        when {
                            state.filter == ActivityFilterUi.MISSED -> "No missed calls"
                            state.filter == ActivityFilterUi.CONTACTS -> "No calls with your contacts yet"
                            state.filter == ActivityFilterUi.SPAM -> "No spam calls. Nice and quiet."
                            state.filter == ActivityFilterUi.RECORDINGS -> "No screened calls yet"
                            state.filter == ActivityFilterUi.VOICE_NOTES -> "No voice notes yet"
                            else -> "No calls yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (state.filter == ActivityFilterUi.RECORDINGS) "When the AI answers a caller for you, the conversation is saved here (as text, on this phone) and can be played back."
                        else if (state.filter == ActivityFilterUi.VOICE_NOTES) "When the AI doesn't connect a caller, it asks them for a voice note. Listen to it here before you decide to call back."
                        else "Incoming, outgoing and missed calls appear here once Callion is your phone app, with the AI's verdict. Nothing ever leaves this phone.",
                        color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        items(state.items, key = { it.id }) { item ->
            CallRow(item, expanded = state.expandedId == item.id, state = state, actions = actions)
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

/**
 * The Dialer's search results. Contacts and call history are always separate sections, each with its count, and the
 * pills above narrow the list to one of them. On All, the best few contacts come first so past calls stay in reach.
 * With nothing typed yet it lists recent calls (or, on Contacts, the address book).
 */
@Composable
fun SearchResults(search: DialerSearchUi, state: ActivityUiState, actions: RecentsActions, onPickContact: (ContactUi) -> Unit) {
    val list = rememberLazyListState()
    // The list keeps its place by row when rows are added above it, which would hide the best match after a new letter.
    LaunchedEffect(search.query, search.scope) { list.scrollToItem(0) }
    val keyboard = LocalSoftwareKeyboardController.current
    val typed = search.query.isNotBlank()
    val contacts = when (search.scope) {
        SearchScope.ALL -> if (typed) search.contacts.take(TOP_CONTACTS) else emptyList()
        SearchScope.CONTACTS -> search.contacts
        SearchScope.CALLS -> emptyList()
    }
    val calls = if (search.scope == SearchScope.CONTACTS) emptyList() else search.calls
    LazyColumn(
        Modifier.fillMaxSize().nestedScroll(rememberHideOnScroll(true) { keyboard?.hide() }), state = list,
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (contacts.isNotEmpty()) {
            item(key = "contacts", contentType = "header") {
                SearchSection("Contacts", search.contacts.size.takeIf { typed },
                    onSeeAll = { actions.onSearchScope(SearchScope.CONTACTS) }.takeIf { contacts.size < search.contacts.size })
            }
            items(contacts, key = { "c-${it.id}-${it.number}" }, contentType = { "contact" }) { c ->
                ContactResultRow(c, onPick = { onPickContact(c) }, onCall = { actions.onCallContact(c) })
            }
        }
        if (calls.isNotEmpty()) {
            item(key = "calls", contentType = "header") { SearchSection(if (typed) "Call history" else "Recent calls", search.calls.size.takeIf { typed }) }
            items(calls, key = { it.id }, contentType = { "call" }) { CallRow(it, expanded = state.expandedId == it.id, state = state, actions = actions) }
        }
        if (contacts.isEmpty() && calls.isEmpty()) item(key = "none") {
            SectionCard(Modifier.padding(top = 6.dp)) {
                val needsContacts = !search.contactsPermission && search.scope != SearchScope.CALLS
                Text(
                    when {
                        typed && search.scope == SearchScope.CONTACTS -> "No contacts match \"${search.query}\""
                        typed && search.scope == SearchScope.CALLS -> "No calls match \"${search.query}\""
                        typed -> "Nothing matches \"${search.query}\""
                        search.scope == SearchScope.CONTACTS -> "No contacts to search"
                        else -> "No calls yet"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (needsContacts) "Callion can't see your contacts. Allow Contacts for Callion in Android's app settings to search them here."
                    else "Search by any part of a name, or by digits of the number.",
                    color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** How many contacts All shows before the call history; the rest are one tap away. */
private const val TOP_CONTACTS = 5

@Composable
private fun SearchSection(title: String, count: Int?, onSeeAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (count != null) "$title · $count" else title, style = MaterialTheme.typography.labelLarge, color = AlterColors.Emerald,
            modifier = Modifier.weight(1f).semantics { heading() })
        if (onSeeAll != null) Text("See all", style = MaterialTheme.typography.labelLarge, color = AlterColors.Sky,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSeeAll).padding(horizontal = 8.dp, vertical = 6.dp))
    }
}

@Composable
private fun ContactResultRow(c: ContactUi, onPick: () -> Unit, onCall: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onPick).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(c.name, c.photoUri, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.number, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onCall) { Icon(Icons.Filled.Call, "Call ${c.name}", tint = AlterColors.Emerald) }
    }
}

@Composable
private fun CallRow(item: CallItemUi, expanded: Boolean, state: ActivityUiState, actions: RecentsActions) {
    val kind = kindOf(item)
    val recording = item.decision == ScreeningDecision.SCREEN_WITH_AI
    val playing = state.playingId == item.id
    val voice = item.voiceNote
    val voicePlayback = state.voicePlayback?.takeIf { it.callId == item.id }
    val missedLike = item.direction != CallDirection.OUTGOING && (item.outcome == CallOutcome.MISSED || isSpamOutcome(item.outcome))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (expanded) AlterColors.Card else Color.Transparent)
            .clickable { actions.onToggle(item.id) }.padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.isContact) ContactAvatar(item.title, null, 42.dp)
            else Box(Modifier.size(42.dp).clip(CircleShape).background(kind.tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(kind.icon, null, tint = kind.tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (missedLike) AlterColors.Crimson else AlterColors.TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(kind.icon, kind.label, tint = kind.tint, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (voice != null) listOf("Voice note ${voice.length}", item.shortTime).joinToString(" · ")
                        else listOfNotNull(kind.label, item.shortTime, item.shortDuration).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // At the largest font sizes the risk moves to the expanded row so the name keeps its space.
            if (state.showSpamId && item.direction != CallDirection.OUTGOING && item.riskScore >= 0.35 && !largeFont()) {
                RiskBadge(item.riskScore); Spacer(Modifier.width(4.dp))
            }
            // A voice note that hasn't been played is the row's news, so it carries a dot until it has.
            if (voice?.isNew == true) { Box(Modifier.size(8.dp).clip(CircleShape).background(AlterColors.Amber)); Spacer(Modifier.width(4.dp)) }
            if (voice != null) {
                val on = voicePlayback?.playing == true
                IconButton(onClick = { actions.onPlayVoiceNote(item) }) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(AlterColors.Amber.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(if (on) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(if (on) R.string.voice_note_pause else R.string.voice_note_play), tint = AlterColors.Amber)
                    }
                }
            } else if (recording) {
                IconButton(onClick = { actions.onPlay(item) }) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(AlterColors.Amber.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, if (playing) "Stop playback" else "Play recording", tint = AlterColors.Amber)
                    }
                }
            } else if (item.number != null) {
                IconButton(onClick = { actions.onCallBack(item) }) { Icon(Icons.Filled.Call, "Call back", tint = AlterColors.Emerald) }
            }
        }
        if (playing) Row(Modifier.padding(start = 54.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.GraphicEq, null, tint = AlterColors.Amber, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Playing back the screened conversation from its transcript", fontSize = 12.sp, color = AlterColors.Amber)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp)) {
                if (state.showSpamId && item.direction != CallDirection.OUTGOING) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(outcomeLabel(item.outcome), outcomeColor(item.outcome))
                        item.intent?.let { IntentChip(it) }
                        Text(item.reason, fontSize = 12.sp, color = AlterColors.TextMuted, maxLines = 2, modifier = Modifier.weight(1f))
                    }
                }
                Text(listOfNotNull(item.number?.takeIf { it != item.title }, item.timeLabel, item.durationLabel).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, modifier = Modifier.padding(top = 6.dp))
                if (voice != null) {
                    Spacer(Modifier.height(8.dp))
                    VoiceNoteCard(voice, voicePlayback, state.vaultLocked, onPlayPause = { actions.onPlayVoiceNote(item) },
                        onSeek = { actions.onSeekVoiceNote(item, it) }, onUnlock = actions.onUnlock)
                }
                item.summary?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                }
                state.copilot?.let { cp ->
                    Spacer(Modifier.height(8.dp))
                    CopilotCard(cp, item.note, onCalendar = { a -> actions.onAddToCalendar(item, a) }, onShare = { actions.onShareSummary(item) })
                }
                val risk = state.risk
                if (state.showSpamId && risk != null && (risk.level >= RiskLevel.LOW || isSpamOutcome(item.outcome))) {
                    Spacer(Modifier.height(8.dp))
                    RiskCard(risk, onReport = { actions.onReport(item) }.takeIf { item.number != null })
                }
                if (recording) {
                    Spacer(Modifier.height(8.dp))
                    if (state.vaultLocked && voice != null) Unit // the voice note's Unlock opens both
                    else if (state.vaultLocked) {
                        OutlinedButton(onClick = actions.onUnlock, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.Lock, null); Spacer(Modifier.width(8.dp)); Text("Unlock transcript")
                        }
                    } else if (state.transcript.isEmpty()) {
                        Text("No conversation was saved for this call.", color = AlterColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                    } else {
                        state.transcript.forEach { TranscriptBubble(it.speaker, it.text, it.timeLabel, it.intent) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (item.number != null) {
                        RowAction(Icons.Filled.Call, "Call", AlterColors.Emerald) { actions.onCallBack(item) }
                        RowAction(Icons.Filled.Message, "Message", AlterColors.Emerald) { actions.onMessage(item) }
                        if (!item.isContact) RowAction(Icons.Filled.PersonAdd, "Add contact", AlterColors.Sky) { actions.onAddContact(item) }
                    }
                }
                if (item.number != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { actions.onAllow(item) }) { Text("Always allow", color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold) }
                    TextButton(onClick = { actions.onBlock(item) }) { Text("Block number", color = AlterColors.Crimson, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@Composable
private fun RowAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tint)
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}
