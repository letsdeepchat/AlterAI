package com.altercall.presentation.ui.screens

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.presentation.ui.components.CheckRow
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.VoicePreviewUi
import com.altercall.presentation.ui.model.VoiceUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.MonoStyle

class VoiceActions(
    val onVoice: (String) -> Unit = {},
    val onSpeed: (Float) -> Unit = {},
    val onPreview: () -> Unit = {},
    val onTestInSimulator: () -> Unit = {},
    val onImportModel: () -> Unit = {},
)

/** Rules › Voice style & speed (directly under AI greeting script). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceStyleSection(v: VoiceUi, actions: VoiceActions) {
    var speed by remember(v.speed) { mutableFloatStateOf(v.speed) }
    SectionCard(title = "Voice style & speed") {
        CheckRow(v.engineLabel, v.engineDetail, v.engineCheck)
        Spacer(Modifier.height(8.dp))
        v.options.groupBy { it.group }.forEach { (group, opts) ->
            Text(group, style = MaterialTheme.typography.labelLarge, color = AlterColors.TextSecondary)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                opts.forEach { o ->
                    FilterChip(
                        selected = o.id == v.selectedId, onClick = { actions.onVoice(o.id) },
                        label = { Text(o.label) }, shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = AlterColors.CardHigh, labelColor = AlterColors.TextSecondary,
                            selectedContainerColor = AlterColors.Emerald.copy(alpha = 0.2f), selectedLabelColor = AlterColors.Emerald,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        v.options.firstOrNull { it.id == v.selectedId }?.let {
            Text(it.description, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
        }
        v.playsAs?.let {
            Text("On this phone: $it", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Speed", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
            Slider(
                value = speed, onValueChange = { speed = it }, onValueChangeFinished = { actions.onSpeed(speed) },
                valueRange = 0.75f..1.35f, steps = 11, modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = AlterColors.Emerald, activeTrackColor = AlterColors.Emerald),
            )
            Text("%.2f×".format(speed), style = MonoStyle, modifier = Modifier.width(52.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            val p = v.preview
            Button(onClick = actions.onPreview, modifier = Modifier.weight(1f)) {
                when (p.phase) {
                    VoicePreviewUi.Phase.LOADING -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    VoicePreviewUi.Phase.PLAYING -> Icon(Icons.Filled.Stop, null, modifier = Modifier.size(18.dp))
                    else -> Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    when (p.phase) {
                        VoicePreviewUi.Phase.LOADING, VoicePreviewUi.Phase.PLAYING -> stringResource(R.string.voice_stop)
                        else -> stringResource(R.string.voice_preview)
                    },
                    maxLines = 1,
                )
            }
            OutlinedButton(onClick = actions.onTestInSimulator, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Science, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Simulator", maxLines = 1)
            }
        }
        PreviewStatus(v.preview)
        v.warning?.let { w ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.WarningAmber, null, tint = AlterColors.Amber, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                Spacer(Modifier.width(6.dp))
                Text(w, style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
            }
        }
        TextButton(onClick = actions.onImportModel, enabled = !v.importing) {
            Icon(Icons.Filled.FileOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (v.importing) "Verifying model…" else "Import voice model (.zip, offline)")
        }
    }
}

/** One line under the Preview button: loading, what is playing, or why it can't play (announced to TalkBack). */
@Composable
private fun PreviewStatus(p: VoicePreviewUi) {
    val (text, color, icon) = when (p.phase) {
        VoicePreviewUi.Phase.IDLE -> return
        VoicePreviewUi.Phase.LOADING -> Triple(stringResource(R.string.voice_loading, p.voiceLabel), AlterColors.TextSecondary, null)
        VoicePreviewUi.Phase.PLAYING -> Triple(stringResource(R.string.voice_playing, p.voiceLabel, p.message.orEmpty()), AlterColors.Emerald, null)
        VoicePreviewUi.Phase.ERROR -> Triple(stringResource(R.string.voice_cant_play, p.voiceLabel, p.message.orEmpty()), AlterColors.Crimson, Icons.Filled.ErrorOutline)
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.Top) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp).padding(top = 1.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}
