package com.altercall.presentation.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.ai.receptionist.RuleAction
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.theme.AlterColors

/** One choice in a receptionist row: the label the user sees and the action it stores. */
data class ReceptionistChoice(val label: String, val action: RuleAction)

object ReceptionistChoices {
    val delivery = listOf(
        ReceptionistChoice("Ring me", RuleAction.Ring),
        ReceptionistChoice("Ask them to leave it at the door", RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[0])),
        ReceptionistChoice("Ask them to leave it with the guard", RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[1])),
        ReceptionistChoice("Ask them to come after 6 PM", RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[2])),
        ReceptionistChoice("Take a message", RuleAction.TakeMessage),
    )
    val appointments = listOf(
        ReceptionistChoice("Ring me", RuleAction.Ring),
        ReceptionistChoice("Ask them to send an SMS", RuleAction.ReplyAndEnd(ReceptionistRules.APPOINTMENT_REPLIES[0])),
        ReceptionistChoice("Take a message", RuleAction.TakeMessage),
    )
    val sales = listOf(
        ReceptionistChoice("Decline and hang up", RuleAction.Decline),
        ReceptionistChoice("Take a message", RuleAction.TakeMessage),
        ReceptionistChoice("Ring me", RuleAction.Ring),
    )
    val scams = listOf(
        ReceptionistChoice("Decline and hang up", RuleAction.Decline),
        ReceptionistChoice("Keep them busy (time-waster)", RuleAction.KeepBusy),
    )

    fun label(list: List<ReceptionistChoice>, a: RuleAction) = list.firstOrNull { it.action == a }?.label
        ?: (a as? RuleAction.ReplyAndEnd)?.let { "Say: “${it.text}”" } ?: list.first().label
}

/** Rules › AI receptionist: what the assistant does once it knows why someone is calling. */
@Composable
fun ReceptionistCard(rules: ReceptionistRules, onChange: (ReceptionistRules) -> Unit) {
    SectionCard(title = "AI receptionist") {
        Text("What the assistant does once it's sure why an unknown caller is calling.",
            style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        RuleRow("Deliveries", ReceptionistChoices.delivery, rules.delivery) { onChange(rules.copy(delivery = it)) }
        RuleRow("Banks, clinics and offices", ReceptionistChoices.appointments, rules.appointments) { onChange(rules.copy(appointments = it)) }
        RuleRow("Sales calls", ReceptionistChoices.sales, rules.sales) { onChange(rules.copy(sales = it)) }
        RuleRow("Scam calls", ReceptionistChoices.scams, rules.scams) { onChange(rules.copy(scams = it)) }
        Spacer(Modifier.height(6.dp))
        Text("Family and friends always ring through. Callers the assistant isn't sure about get one follow-up question first.",
            style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
        if (rules.scams == RuleAction.KeepBusy) {
            Spacer(Modifier.height(6.dp))
            Text("Time-waster: the assistant plays a slow, chatty listener for up to about three minutes and never shares anything real. Scammers stuck on your line aren't calling someone else.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
        }
    }
}

@Composable
private fun RuleRow(title: String, choices: List<ReceptionistChoice>, current: RuleAction, onPick: (RuleAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Change what happens with $title") { open = true }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(ReceptionistChoices.label(choices, current), style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald)
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.ArrowDropDown, null, tint = AlterColors.TextSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.label) },
                    trailingIcon = { if (c.action == current) Icon(Icons.Filled.Check, "Selected", tint = AlterColors.Emerald) },
                    onClick = { open = false; onPick(c.action) },
                )
            }
        }
    }
}
