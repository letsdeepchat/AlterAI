package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.domain.FontSizePreset
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.SegmentedControl
import com.altercall.presentation.ui.theme.AlterColors

/** The name of [p] as Settings shows it. */
@Composable
fun fontSizeLabel(p: FontSizePreset): String = when (p) {
    FontSizePreset.COMPACT -> stringResource(R.string.font_size_compact)
    FontSizePreset.STANDARD -> stringResource(R.string.font_size_standard)
    FontSizePreset.LARGE -> stringResource(R.string.font_size_large)
}

/**
 * Settings › Font size (1.4.0): Compact, Standard or Large, with a live preview of a message thread, a call row and a
 * subtitle. A choice is saved at once and every Callion screen rescales immediately, this one included, so the preview
 * always shows the size in use.
 */
@Composable
fun FontSizePage(selected: FontSizePreset, elderMode: Boolean, onSelect: (FontSizePreset) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.font_size_intro), style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 4.dp))
        SegmentedControl(FontSizePreset.entries.map { it to fontSizeLabel(it) }, selected, onSelect)
        FontSizePreview()
        if (elderMode) Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Info, null, tint = AlterColors.TextMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.font_size_elder_note), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}

@Composable
private fun FontSizePreview() {
    val card = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(card).background(AlterColors.Card).border(1.dp, AlterColors.Outline, card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.font_size_preview).uppercase(), style = MaterialTheme.typography.labelMedium, color = AlterColors.TextSecondary)
        // A message bubble each way, sized exactly like ThreadScreen's.
        PreviewBubble(stringResource(R.string.font_size_preview_incoming), stringResource(R.string.font_size_preview_time_1), outgoing = false)
        PreviewBubble(stringResource(R.string.font_size_preview_outgoing), stringResource(R.string.font_size_preview_time_2), outgoing = true)
        HorizontalDivider(color = AlterColors.Outline)
        // A call history row, sized like ActivityScreen's.
        Row(verticalAlignment = Alignment.CenterVertically) {
            val name = stringResource(R.string.font_size_preview_caller)
            ContactAvatar(name, null, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Filled.CallReceived, null, tint = AlterColors.Emerald, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.font_size_preview_call_detail), style = MaterialTheme.typography.bodySmall,
                        color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.font_size_preview_time_3), style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted)
                Spacer(Modifier.height(4.dp))
                Pill(stringResource(R.string.font_size_preview_pill), AlterColors.Emerald)
            }
        }
        HorizontalDivider(color = AlterColors.Outline)
        Text(stringResource(R.string.font_size_preview_subtitle), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
    }
}

@Composable
private fun PreviewBubble(text: String, time: String, outgoing: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start) {
        val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (outgoing) 18.dp else 4.dp, bottomEnd = if (outgoing) 4.dp else 18.dp)
        Text(text, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.widthIn(max = 280.dp).clip(shape)
                .background(if (outgoing) AlterColors.Emerald.copy(alpha = 0.22f) else AlterColors.CardHigh)
                .padding(horizontal = 14.dp, vertical = 10.dp))
        Text(time, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}
