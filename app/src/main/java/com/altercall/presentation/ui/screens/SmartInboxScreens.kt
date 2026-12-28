package com.altercall.presentation.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Quickreply
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.altercall.ai.inbox.AutoReplyPolicy
import com.altercall.ai.inbox.AutoReplyRule
import com.altercall.presentation.ui.components.FilterPills
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.components.largeFont
import com.altercall.presentation.ui.model.AutoRepliesUiState
import com.altercall.presentation.ui.model.AutoReplyDraft
import com.altercall.presentation.ui.model.AutoReplyUi
import com.altercall.presentation.ui.model.MoneyTxnUi
import com.altercall.presentation.ui.model.MoneyUiState
import com.altercall.presentation.ui.model.PayeeUi
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.alterSwitchColors
import com.altercall.presentation.ui.components.AppAlertDialog

/** The one bar colour of "Where it went" (a single series: one hue, checked for contrast on the dark card). */
private val PayeeBar = Color(0xFF0EA5E9)

class MoneyActions(
    val onBack: () -> Unit = {},
    val onMonth: (Int) -> Unit = {},
    val onOpen: (String) -> Unit = {},
)

/** Messages › Money: debits and credits read from bank, card, UPI and wallet texts, on this phone only. */
@Composable
fun MoneyScreen(state: MoneyUiState, actions: MoneyActions, contentPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Money", actions.onBack, subtitle = "Read from your bank and UPI texts, on this phone")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.months.size > 1) item(key = "months") {
                FilterPills(state.months.indices.toList(), state.month, { state.months[it] }, actions.onMonth)
            }
            if (!state.loading && state.months.isEmpty()) item(key = "empty") {
                SectionCard {
                    Text("No bank or UPI texts yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When your bank, card or UPI app texts you about a payment, it shows up here, sorted by month. " +
                            "Checked ${state.scanned} texts from the last 3 months.",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                    )
                }
            }
            if (state.months.isNotEmpty()) {
                item(key = "tiles") {
                    val spentDetail = "${state.spentCount} payment" + if (state.spentCount == 1) "" else "s"
                    val receivedDetail = "${state.receivedCount} credit" + if (state.receivedCount == 1) "" else "s"
                    // Side by side normally; stacked at the largest font sizes so the amounts are never cut off.
                    if (largeFont()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Spent", state.spent, spentDetail, Icons.Filled.CallMade, AlterColors.Crimson, Modifier.fillMaxWidth())
                        StatTile("Received", state.received, receivedDetail, Icons.Filled.CallReceived, AlterColors.Emerald, Modifier.fillMaxWidth())
                    } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Spent", state.spent, spentDetail, Icons.Filled.CallMade, AlterColors.Crimson, Modifier.weight(1f))
                        StatTile("Received", state.received, receivedDetail, Icons.Filled.CallReceived, AlterColors.Emerald, Modifier.weight(1f))
                    }
                }
                if (state.payees.isNotEmpty()) item(key = "payees") { PayeesCard(state.payees) }
                item(key = "list-title") {
                    Text("TRANSACTIONS", style = MaterialTheme.typography.labelSmall, color = AlterColors.TextSecondary, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                }
                items(state.txns, key = { it.id }) { t -> TxnRow(t) { actions.onOpen(t.threadKey) } }
                item(key = "note") {
                    Text(
                        "Callion reads these texts only on this phone and uploads nothing. Payments your bank didn't text you about won't appear.",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted, modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, mark: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(AlterColors.Card).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = mark, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = AlterColors.TextSecondary)
        }
        Spacer(Modifier.height(6.dp))
        // Never cut an amount short: a smaller size at the largest font settings, and room for a second line.
        Text(value, style = if (largeFont()) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold, color = AlterColors.TextPrimary, maxLines = 2)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
    }
}

/** Top payees as thin ranked bars: one hue, names and amounts in text colours, no legend (one series). */
@Composable
private fun PayeesCard(payees: List<PayeeUi>) {
    SectionCard(title = "Where it went") {
        payees.forEachIndexed { i, p ->
            if (i > 0) Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(p.amount, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = AlterColors.TextPrimary)
            }
            Spacer(Modifier.height(4.dp))
            Box(Modifier.fillMaxWidth().height(6.dp)) {
                Box(Modifier.fillMaxWidth(p.fraction.coerceIn(0.02f, 1f)).height(6.dp).clip(RoundedCornerShape(4.dp)).background(PayeeBar))
            }
            Text("${p.count} payment" + if (p.count == 1) "" else "s", style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted)
        }
    }
}

@Composable
private fun TxnRow(t: MoneyTxnUi, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(AlterColors.Card).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(t.amount, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = if (t.credit) AlterColors.Emerald else AlterColors.TextPrimary)
            Text(t.dateLabel, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted)
        }
    }
}

class AutoRepliesActions(
    val onBack: () -> Unit = {},
    val onToggle: (Long, Boolean) -> Unit = { _, _ -> },
    val onEdit: (AutoReplyUi) -> Unit = {},
    val onNew: () -> Unit = {},
    val onPreset: (String) -> Unit = {},
    val onReminders: (Boolean) -> Unit = {},
)

/** Messages › Auto-replies & reminders. */
@Composable
fun AutoRepliesScreen(state: AutoRepliesUiState, actions: AutoRepliesActions, contentPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Auto-replies & reminders", actions.onBack, subtitle = "Sent from your number, on this phone")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "reminders") {
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.NotificationsActive, null, tint = AlterColors.Amber)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Reminders", style = MaterialTheme.typography.titleMedium)
                            Text("Bills, EMIs and recharges due in the next 3 days, and texts waiting for your reply. Shown in Messages and once each morning.",
                                style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = state.reminders, onCheckedChange = actions.onReminders, colors = alterSwitchColors())
                    }
                }
            }
            item(key = "ar-title") {
                Column(Modifier.padding(top = 6.dp, start = 4.dp)) {
                    Text("AUTO-REPLIES", style = MaterialTheme.typography.labelSmall, color = AlterColors.TextSecondary)
                    Text(
                        if (state.canSend) "During these times Callion texts back people who call or message you. Each person gets at most one reply every 30 minutes, and never businesses, short codes or spam."
                        else "Make Callion your SMS app to send auto-replies.",
                        style = MaterialTheme.typography.bodySmall, color = if (state.canSend) AlterColors.TextMuted else AlterColors.Amber,
                    )
                    if (state.repliesToday > 0) Text("Replied to ${state.repliesToday} " + (if (state.repliesToday == 1) "person" else "people") + " today",
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald)
                }
            }
            items(state.rules, key = { it.id }) { r -> RuleRow(r, actions) }
            if (state.rules.isEmpty()) item(key = "none") {
                SectionCard { Text("No auto-replies yet. Add one below, or start from a preset.", style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary) }
            }
            item(key = "add") {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = actions.onNew) { Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New auto-reply") }
                    state.presets.forEach { p -> OutlinedButton(onClick = { actions.onPreset(p) }) { Text(p) } }
                }
            }
        }
    }
}

@Composable
private fun RuleRow(r: AutoReplyUi, actions: AutoRepliesActions) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(AlterColors.Card).clickable { actions.onEdit(r) }.padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(AlterColors.Sky.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Quickreply, null, tint = AlterColors.Sky, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (r.activeNow && r.enabled) {
                        Spacer(Modifier.width(6.dp))
                        Text("On now", style = MaterialTheme.typography.labelSmall, color = AlterColors.Emerald,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(AlterColors.Emerald.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp))
                    }
                }
                Text(r.schedule, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            Switch(checked = r.enabled, onCheckedChange = { actions.onToggle(r.id, it) }, colors = alterSwitchColors())
        }
        Spacer(Modifier.height(6.dp))
        Text("“${r.message}”", style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(r.triggers, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextMuted)
    }
}

/** Add or edit one auto-reply. Times come from the platform clock picker via [onPickTime]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoReplyDialog(
    draft: AutoReplyDraft,
    onChange: (AutoReplyDraft) -> Unit,
    onPickTime: (start: Boolean) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val valid = draft.name.isNotBlank() && draft.message.isNotBlank() && draft.days != 0 && (draft.missedCalls || draft.texts)
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.id == 0L) "New auto-reply" else "Edit auto-reply") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(draft.name, { onChange(draft.copy(name = it.take(30))) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    draft.message, { onChange(draft.copy(message = it.take(AutoReplyPolicy.MAX_LENGTH))) }, label = { Text("Reply") },
                    supportingText = { Text("${draft.message.length} / ${AutoReplyPolicy.MAX_LENGTH}") }, minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton("From", draft.startMinute, Modifier.weight(1f)) { onPickTime(true) }
                    TimeButton("Until", draft.endMinute, Modifier.weight(1f)) { onPickTime(false) }
                }
                if (draft.startMinute == draft.endMinute) Text("Same start and end: on all day.", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
                else if (draft.endMinute < draft.startMinute) Text("Runs past midnight, into the next morning.", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DAY_NAMES.forEachIndexed { i, d ->
                        val on = draft.days and (1 shl i) != 0
                        FilterChip(
                            selected = on, onClick = { onChange(draft.copy(days = draft.days xor (1 shl i))) }, label = { Text(d) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AlterColors.Emerald.copy(alpha = 0.2f), selectedLabelColor = AlterColors.Emerald),
                        )
                    }
                }
                ToggleRow("Reply to missed calls", draft.missedCalls) { onChange(draft.copy(missedCalls = it)) }
                ToggleRow("Reply to texts", draft.texts) { onChange(draft.copy(texts = it)) }
                ToggleRow("Only people in my contacts", draft.contactsOnly) { onChange(draft.copy(contactsOnly = it)) }
                if (!draft.contactsOnly) Text("Unknown numbers will learn your number is active. Spam and blocked numbers never get a reply.",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.Amber)
                if (draft.id != 0L) TextButton(onClick = onDelete) { Text("Delete this auto-reply", color = AlterColors.Crimson) }
            }
        },
        confirmButton = { TextButton(onClick = onSave, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "From / 6:00 PM" on two lines, so the AM/PM never gets cut off on a narrow dialog or with large text. */
@Composable
private fun TimeButton(label: String, minute: Int, modifier: Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = AlterColors.TextSecondary)
            Text(AutoReplyPolicy.clock(minute), style = MaterialTheme.typography.titleSmall, maxLines = 1)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, colors = alterSwitchColors())
    }
}

private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** Draft ⇄ rule, kept here so the preview renderer can use it too. */
fun AutoReplyDraft.toRule() = AutoReplyRule(id, name.trim(), message.trim(), startMinute, endMinute, days, missedCalls, texts, contactsOnly, enabled)
fun AutoReplyRule.toDraft() = AutoReplyDraft(id, name, message, startMinute, endMinute, days, missedCalls, texts, contactsOnly, enabled)
