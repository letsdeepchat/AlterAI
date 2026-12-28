package com.altercall.presentation.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.presentation.ui.model.VoiceNoteUi
import com.altercall.presentation.ui.model.VoicePlaybackUi
import com.altercall.presentation.ui.theme.AlterColors

/**
 * The voice note a caller left with the AI (1.5.0): play or pause, a bar to move through it, and how long it is. It sits
 * with the caller's details and above Call, so the user can hear how urgent it is before deciding to call back.
 */
@Composable
fun VoiceNoteCard(
    note: VoiceNoteUi,
    playback: VoicePlaybackUi?,
    locked: Boolean,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AlterColors.CardHigh).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Voicemail, null, tint = AlterColors.Amber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.voice_note_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (note.isNew) Pill(stringResource(R.string.voice_note_new), AlterColors.Amber)
        }
        if (locked) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onUnlock, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Lock, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.voice_note_unlock, note.length))
            }
            return@Column
        }
        val playing = playback?.playing == true
        val at = playback?.positionMs ?: 0L
        // While dragging, the thumb follows the finger rather than the audio.
        var drag by remember { mutableStateOf<Float?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPlayPause, modifier = Modifier.size(48.dp)) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(AlterColors.Amber), contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        stringResource(if (playing) R.string.voice_note_pause else R.string.voice_note_play), tint = AlterColors.Background)
                }
            }
            val position = stringResource(R.string.voice_note_position)
            val clock = "${VoiceNoteUi.clock(drag?.toLong() ?: at)} / ${note.length}"
            Slider(
                value = drag ?: at.toFloat().coerceIn(0f, note.durationMs.toFloat()),
                onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { onSeek(it.toLong()) }; drag = null },
                valueRange = 0f..note.durationMs.coerceAtLeast(1).toFloat(),
                enabled = playback != null,
                colors = SliderDefaults.colors(thumbColor = AlterColors.Amber, activeTrackColor = AlterColors.Amber, inactiveTrackColor = AlterColors.Outline,
                    disabledThumbColor = AlterColors.Amber, disabledInactiveTrackColor = AlterColors.Outline, disabledActiveTrackColor = AlterColors.Amber),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = position; stateDescription = clock },
            )
            Text(clock, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1)
        }
    }
}
