package com.altercall.presentation.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.ai.receptionist.RuleAction
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.theme.AlterColors

/** One choice for a kind of caller: its name, the one line that says what the AI then does, and the stored action. */
data class ReceptionistChoice(val label: Int, val helper: Int, val action: RuleAction)

object ReceptionistChoices {
    private val ring = ReceptionistChoice(R.string.rx_ring, R.string.rx_ring_help, RuleAction.Ring)
    private val decline = ReceptionistChoice(R.string.rx_decline, R.string.rx_decline_help, RuleAction.Decline)
    private val message = ReceptionistChoice(R.string.rx_message, R.string.rx_message_help, RuleAction.TakeMessage)

    val delivery = listOf(
        ring,
        ReceptionistChoice(R.string.rx_door, R.string.rx_door_help, RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[0])),
        ReceptionistChoice(R.string.rx_guard, R.string.rx_guard_help, RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[1])),
        ReceptionistChoice(R.string.rx_later, R.string.rx_later_help, RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[2])),
        message,
    )
    val appointments = listOf(
        ring,
        ReceptionistChoice(R.string.rx_sms, R.string.rx_sms_help, RuleAction.ReplyAndEnd(ReceptionistRules.APPOINTMENT_REPLIES[0])),
        message,
    )
    val sales = listOf(decline, message, ring)
    val scams = listOf(decline, message, ReceptionistChoice(R.string.rx_busy, R.string.rx_busy_help, RuleAction.KeepBusy))

    /** The choice that stores [a], or null for a reply that isn't one of the listed ones (shown as a custom reply). */
    fun find(list: List<ReceptionistChoice>, a: RuleAction) = list.firstOrNull { it.action == a }
}

private enum class Category(val title: Int, val subtitle: Int, val icon: ImageVector, val tint: Color) {
    DELIVERY(R.string.rx_cat_delivery, R.string.rx_cat_delivery_sub, Icons.Filled.LocalShipping, AlterColors.Sky),
    BANK(R.string.rx_cat_bank, R.string.rx_cat_bank_sub, Icons.Filled.AccountBalance, AlterColors.Emerald),
    SALES(R.string.rx_cat_sales, R.string.rx_cat_sales_sub, Icons.Filled.Campaign, AlterColors.Amber),
    SCAM(R.string.rx_cat_scam, R.string.rx_cat_scam_sub, Icons.Filled.GppBad, AlterColors.Crimson),
}

/**
 * Rules › AI receptionist (1.4.0 layout). One card per kind of caller, each with its icon, the current choice as a
 * tonal pill and that choice's one-line explanation. Tapping a card opens its options as radio cards, each with its
 * own one-line helper, so it's clear what "Ring me" or "Decline and hang up" will actually do.
 */
@Composable
fun ReceptionistCard(rules: ReceptionistRules, onChange: (ReceptionistRules) -> Unit) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    SectionCard(title = stringResource(R.string.rx_title)) {
        Text(stringResource(R.string.rx_intro), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fun toggle(c: Category) { open = if (open == c.name) null else c.name }
            CategoryCard(Category.DELIVERY, ReceptionistChoices.delivery, rules.delivery, open == Category.DELIVERY.name, { toggle(Category.DELIVERY) }) {
                onChange(rules.copy(delivery = it))
            }
            CategoryCard(Category.BANK, ReceptionistChoices.appointments, rules.appointments, open == Category.BANK.name, { toggle(Category.BANK) }) {
                onChange(rules.copy(appointments = it))
            }
            CategoryCard(Category.SALES, ReceptionistChoices.sales, rules.sales, open == Category.SALES.name, { toggle(Category.SALES) }) {
                onChange(rules.copy(sales = it))
            }
            CategoryCard(Category.SCAM, ReceptionistChoices.scams, rules.scams, open == Category.SCAM.name, { toggle(Category.SCAM) }) {
                onChange(rules.copy(scams = it))
            }
            InfoRow(Icons.Filled.HelpOutline, R.string.rx_cat_unknown, R.string.rx_cat_unknown_help)
            InfoRow(Icons.Filled.Groups, R.string.rx_cat_family, R.string.rx_cat_family_help)
        }
    }
}

@Composable
private fun CategoryCard(
    category: Category,
    choices: List<ReceptionistChoice>,
    current: RuleAction,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (RuleAction) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val chosen = ReceptionistChoices.find(choices, current)
    val title = stringResource(category.title)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(AlterColors.CardHigh.copy(alpha = 0.55f))
            .border(1.dp, if (expanded) category.tint.copy(alpha = 0.45f) else AlterColors.Outline.copy(alpha = 0.6f), shape),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.rx_change, title), onClick = onToggle).padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(category.tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(category.icon, null, tint = category.tint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stringResource(category.subtitle), style = MaterialTheme.typography.labelMedium, color = AlterColors.TextMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                Pill(chosen?.let { stringResource(it.label) } ?: stringResource(R.string.rx_custom), AlterColors.Emerald)
                Spacer(Modifier.height(4.dp))
                Text(
                    chosen?.let { stringResource(it.helper) } ?: stringResource(R.string.rx_custom_help, (current as? RuleAction.ReplyAndEnd)?.text.orEmpty()),
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                )
            }
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = AlterColors.TextSecondary)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.selectableGroup().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices.forEach { c -> OptionCard(c, selected = c.action == current, tint = category.tint) { onPick(c.action) } }
            }
        }
    }
}

/** A radio card: the whole card is the control; the selected one is tinted and outlined. */
@Composable
private fun OptionCard(c: ReceptionistChoice, selected: Boolean, tint: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
            .background(if (selected) tint.copy(alpha = 0.12f) else AlterColors.Card)
            .border(1.dp, if (selected) tint.copy(alpha = 0.6f) else AlterColors.Outline.copy(alpha = 0.6f), shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = tint), modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(stringResource(c.label), style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            Text(stringResource(c.helper), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: Int, help: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(AlterColors.CardHigh), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(stringResource(help), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}
