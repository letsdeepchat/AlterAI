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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.domain.ScreeningDecision
import com.altercall.presentation.ui.components.IntentChip
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.RiskBadge
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.components.TranscriptBubble
import com.altercall.presentation.ui.components.outcomeColor
import com.altercall.presentation.ui.components.outcomeLabel
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.theme.AlterColors

/**
 * Call history with AI verdicts and transcripts (formerly the Activity tab; now Dialer › Recents).
 * Filtering and search are driven by the Dialer header pills.
 */
@Composable
fun RecentsList(
    state: ActivityUiState,
    onToggle: (Long) -> Unit,
    onUnlock: () -> Unit,
    onAllow: (CallItemUi) -> Unit,
    onBlock: (CallItemUi) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.items.isEmpty()) {
            item {
                SectionCard {
                    Text(if (state.query.isBlank()) "No calls yet" else "No matches", style = MaterialTheme.typography.titleMedium)
                    Text("Screened, blocked and allowed calls appear here with the AI's verdict and transcript. Nothing ever leaves this phone.",
                        color = AlterColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(state.items, key = { it.id }) { item ->
            CallRow(item, expanded = state.expandedId == item.id, state = state, onToggle = onToggle,
                onUnlock = onUnlock, onAllow = onAllow, onBlock = onBlock)
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun CallRow(
    item: CallItemUi, expanded: Boolean, state: ActivityUiState,
    onToggle: (Long) -> Unit, onUnlock: () -> Unit, onAllow: (CallItemUi) -> Unit, onBlock: (CallItemUi) -> Unit,
) {
    SectionCard(Modifier.clickable { onToggle(item.id) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = when (item.decision) {
                ScreeningDecision.BLOCK -> Icons.Filled.Block to AlterColors.Crimson
                ScreeningDecision.SCREEN_WITH_AI -> Icons.Filled.SmartToy to AlterColors.Amber
                ScreeningDecision.ALLOW -> Icons.Filled.Verified to AlterColors.Emerald
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(listOfNotNull(item.number?.takeIf { it != item.title }, item.timeLabel, item.durationLabel).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            Pill(outcomeLabel(item.outcome), outcomeColor(item.outcome))
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            RiskBadge(item.riskScore)
            item.intent?.let { IntentChip(it) }
            Text(item.reason, fontSize = 12.sp, color = AlterColors.TextMuted, maxLines = 1, modifier = Modifier.weight(1f))
        }
        item.summary?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(top = 12.dp)) {
                if (state.vaultLocked) {
                    OutlinedButton(onClick = onUnlock, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Lock, null); Spacer(Modifier.width(8.dp)); Text("Unlock transcript")
                    }
                } else if (state.transcript.isEmpty()) {
                    Text("No conversation recorded for this call.", color = AlterColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    state.transcript.forEach { TranscriptBubble(it.speaker, it.text, it.timeLabel, it.intent) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { onAllow(item) }) { Text("Always allow", color = AlterColors.Emerald, fontWeight = FontWeight.SemiBold) }
                    TextButton(onClick = { onBlock(item) }) { Text("Block number", color = AlterColors.Crimson, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}
