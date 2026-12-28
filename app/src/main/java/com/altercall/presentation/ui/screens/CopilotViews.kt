package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.copilot.ActionItem
import com.altercall.ai.copilot.CallSummary
import com.altercall.presentation.ui.theme.AlterColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Copilot card in a call's expanded history row: the on-device summary, its action items with "Add to calendar",
 * and "Save to notes". Built from the note you typed and the AI-screened part of the call; no model or server.
 */
@Composable
fun CopilotCard(summary: CallSummary, note: String?, onCalendar: (ActionItem) -> Unit, onShare: () -> Unit) {
    // The summary keeps the first few lines of a note. When it leaves any out, show the whole note instead of those lines.
    val inBullets = summary.bullets.filter { it.startsWith(YOUR_NOTE) }.map { it.removePrefix(YOUR_NOTE).trim() }
    val fullNote = note?.trim()?.takeIf { n -> n.isNotEmpty() && n.lines().map { it.trim().trimStart('-', '•').trim() }.any { it.isNotEmpty() && it !in inBullets } }
    val bullets = if (fullNote == null) summary.bullets else summary.bullets.filterNot { it.startsWith(YOUR_NOTE) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AlterColors.CardHigh).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AutoAwesome, null, tint = AlterColors.Sky, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Call summary", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("Made on this phone", fontSize = 12.sp, color = AlterColors.TextMuted)
        }
        summary.warning?.let {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.WarningAmber, null, tint = AlterColors.Amber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(it, color = AlterColors.Amber, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (bullets.isNotEmpty()) Spacer(Modifier.height(6.dp))
        bullets.forEach { b ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text("•", color = AlterColors.TextSecondary, modifier = Modifier.width(14.dp))
                Text(b, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextPrimary)
            }
        }
        if (summary.actions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Action items", fontSize = 12.sp, color = AlterColors.TextSecondary)
            summary.actions.forEach { a ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckBoxOutlineBlank, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.text, style = MaterialTheme.typography.bodySmall)
                        a.dueAt?.let { Text(DUE.format(Date(it)), fontSize = 12.sp, color = AlterColors.Sky) }
                    }
                    IconButton(onClick = { onCalendar(a) }) { Icon(Icons.Filled.EditCalendar, "Add to calendar", tint = AlterColors.Emerald) }
                }
            }
        }
        if (fullNote != null) {
            Spacer(Modifier.height(8.dp))
            Text("Your note", fontSize = 12.sp, color = AlterColors.TextSecondary)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.AutoMirrored.Filled.Notes, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(fullNote, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextPrimary)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onShare) {
                Icon(Icons.Filled.Share, null, tint = AlterColors.Sky, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text("Save to notes", color = AlterColors.Sky)
            }
        }
    }
}

private const val YOUR_NOTE = "Your note:"
private val DUE = SimpleDateFormat("EEE d MMM, h:mm a", Locale.getDefault())
