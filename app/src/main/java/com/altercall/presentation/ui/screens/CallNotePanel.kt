package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.presentation.ui.components.OpenKeyboardOn
import com.altercall.presentation.ui.model.InCallUiState
import com.altercall.presentation.ui.model.NoteSaveUi
import com.altercall.presentation.ui.model.RecentNoteUi
import com.altercall.presentation.ui.model.RecentNotesUi
import com.altercall.presentation.ui.theme.AlterColors

/** What fits in one note; the call service keeps the same limit. */
private const val NOTE_MAX = 2_000

/**
 * More › Take a note (1.5.0). It covers the call screen, so the field has room above the keyboard, takes the cursor and
 * the keyboard at once, and is saved as you type. Until 1.4.3 it was squeezed into whatever height the call controls left,
 * which on most phones was too little to tap. Below it: notes from earlier calls, this caller's first.
 */
@Composable
fun CallNotePanel(
    state: InCallUiState,
    recent: RecentNotesUi,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
    onHangUp: () -> Unit,
    onUnlock: () -> Unit,
    onOpenCall: (Long) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(AlterColors.Background)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.ime))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.note_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(listOf(state.label, state.elapsedLabel).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onDone) { Text(stringResource(R.string.note_done), color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.width(4.dp))
            // The call goes on underneath, so ending it stays one tap away.
            IconButton(onClick = onHangUp, colors = IconButtonDefaults.iconButtonColors(containerColor = AlterColors.Crimson, contentColor = AlterColors.TextPrimary),
                modifier = Modifier.size(48.dp).clip(CircleShape)) {
                Icon(Icons.Filled.CallEnd, stringResource(R.string.note_end_call))
            }
        }
        Spacer(Modifier.height(10.dp))
        // A new field per call: when one call ends and another takes its place, its note starts from that call's text.
        key(state.noteKey) { NoteField(state.note.orEmpty(), state.noteKey, onChange) }
        Text(
            stringResource(when (state.noteSave) {
                NoteSaveUi.IDLE -> R.string.note_hint
                NoteSaveUi.SAVING -> R.string.note_saving
                NoteSaveUi.SAVED -> R.string.note_saved
                NoteSaveUi.FAILED -> R.string.note_failed
            }),
            style = MaterialTheme.typography.bodySmall,
            color = when (state.noteSave) { NoteSaveUi.FAILED -> AlterColors.Amber; NoteSaveUi.SAVED -> AlterColors.Emerald; else -> AlterColors.TextMuted },
            modifier = Modifier.padding(start = 4.dp, top = 6.dp),
        )
        Spacer(Modifier.height(14.dp))
        RecentNotes(recent, onUnlock, onOpenCall, Modifier.weight(1f))
    }
}

@Composable
private fun NoteField(saved: String, noteKey: Long, onChange: (String) -> Unit) {
    var value by rememberSaveable(noteKey, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(saved, TextRange(saved.length))) }
    val focus = remember { FocusRequester() }
    val label = stringResource(R.string.note_title)
    OutlinedTextField(
        value = value,
        onValueChange = { v ->
            val next = if (v.text.length <= NOTE_MAX) v else v.copy(text = v.text.take(NOTE_MAX))
            val typed = next.text != value.text // moving the cursor isn't a change
            value = next
            if (typed) onChange(next.text)
        },
        placeholder = { Text(stringResource(R.string.note_placeholder), color = AlterColors.TextMuted) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp, max = 180.dp).focusRequester(focus).semantics { contentDescription = label },
    )
    OpenKeyboardOn(focus)
}

@Composable
private fun RecentNotes(recent: RecentNotesUi, onUnlock: () -> Unit, onOpenCall: (Long) -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.note_recent), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp).semantics { heading() })
        Spacer(Modifier.height(6.dp))
        when {
            recent.locked -> OutlinedButton(onClick = onUnlock) {
                Icon(Icons.Filled.Lock, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.note_unlock))
            }
            recent.loading -> Unit
            recent.notes.isEmpty() -> Text(stringResource(R.string.note_recent_empty), style = MaterialTheme.typography.bodyMedium,
                color = AlterColors.TextSecondary, modifier = Modifier.padding(start = 4.dp))
            else -> {
                val (mine, others) = recent.notes.partition { it.thisCaller }
                LazyColumn(contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mine.isNotEmpty()) item(key = "mine") { GroupLabel(stringResource(R.string.note_group_caller)) }
                    items(mine, key = { it.callId }) { NoteCard(it, onOpenCall) }
                    if (mine.isNotEmpty() && others.isNotEmpty()) item(key = "others") { GroupLabel(stringResource(R.string.note_group_others)) }
                    items(others, key = { it.callId }) { NoteCard(it, onOpenCall) }
                }
            }
        }
    }
}

@Composable
private fun GroupLabel(text: String) =
    Text(text, style = MaterialTheme.typography.labelMedium, color = AlterColors.TextSecondary, modifier = Modifier.padding(start = 4.dp, top = 4.dp))

/** Two lines of an earlier note; a tap shows all of it and the way to that call. */
@Composable
private fun NoteCard(n: RecentNoteUi, onOpenCall: (Long) -> Unit) {
    var open by rememberSaveable(n.callId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AlterColors.Card).clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n.who, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(n.timeLabel, style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted, maxLines = 1)
        }
        Spacer(Modifier.height(2.dp))
        Text(n.text, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary,
            maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        if (open) TextButton(onClick = { onOpenCall(n.callId) }, modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.note_open_call), color = AlterColors.Sky)
        }
    }
}
