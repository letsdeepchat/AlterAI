package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalPolice
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.guard.CheckFact
import com.altercall.ai.guard.CheckResult
import com.altercall.ai.guard.Helpline
import com.altercall.ai.guard.HelplineCategory
import com.altercall.ai.guard.ReportTarget
import com.altercall.ai.guard.RiskExplanation
import com.altercall.ai.guard.RiskLevel
import com.altercall.ai.guard.VerifiedDirectory
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppBottomSheet

fun levelColor(level: RiskLevel): Color = when (level) {
    RiskLevel.SAFE -> AlterColors.Emerald
    RiskLevel.LOW -> AlterColors.Sky
    RiskLevel.MEDIUM -> AlterColors.Amber
    RiskLevel.HIGH, RiskLevel.CRITICAL -> AlterColors.Crimson
}

/**
 * The Explainable Risk Index: score, what was detected, why, and the one thing to do.
 * Used in conversations, the call history, the live screening screen and Check anything.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RiskCard(
    risk: RiskExplanation,
    modifier: Modifier = Modifier,
    title: String? = null,
    compact: Boolean = false,
    onReport: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** One short block for the in-call screen, where the transcript needs the room. */
    slim: Boolean = false,
) {
    val c = levelColor(risk.level)
    if (slim) {
        Row(
            modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.12f))
                .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Text(risk.score.toString(), color = c, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (risk.tactics.isEmpty()) risk.level.label else risk.tactics.joinToString(" + ") { it.tactic.label },
                    color = c, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                Text(risk.recommendation, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextPrimary, maxLines = 3)
            }
        }
        return
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.copy(alpha = 0.10f))
            .border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                Text(risk.score.toString(), color = c, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title ?: risk.level.label, fontWeight = FontWeight.SemiBold, color = c)
                Text("Risk ${risk.score}/100 · " + if (risk.tactics.isEmpty()) "on-device" else "on-device, from the words used", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            trailing?.invoke()
        }
        if (risk.tactics.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Detected", style = MaterialTheme.typography.labelSmall, color = AlterColors.TextSecondary)
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                risk.tactics.forEach { Pill(it.label, c) }
            }
        }
        if (!compact) {
            val why = risk.signals.take(3)
            if (why.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                why.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary) }
            }
            risk.reassurances.take(2).forEach {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, null, tint = AlterColors.Emerald, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald)
                }
            }
        }
        if (risk.recommendation != "No action needed" || onReport != null) {
            Spacer(Modifier.height(8.dp))
            Text("Recommended: ${risk.recommendation}.", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        if (onReport != null) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onReport, contentPadding = PaddingValues(horizontal = 0.dp)) {
                Icon(Icons.Filled.Flag, null, tint = AlterColors.Crimson, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text("Report to 1909 · Chakshu · 1930", color = AlterColors.Crimson, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** One-tap reporting. Callion sends nothing itself: each option opens a text, a call or the government app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportSheet(subject: String, reportsMade: Int, onPick: (ReportTarget) -> Unit, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    AppBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = AlterColors.Card) {
        ReportOptions(subject, reportsMade, onPick)
    }
}

@Composable
fun ReportOptions(subject: String, reportsMade: Int, onPick: (ReportTarget) -> Unit) {
    Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
        Text("Report $subject", style = MaterialTheme.typography.titleLarge)
        Text("Pick where it should go. Callion prepares the details; you send them.", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        Spacer(Modifier.height(14.dp))
        ReportRow(Icons.Filled.Sms, AlterColors.Sky, "Spam or telemarketing · TRAI 1909",
            "Opens a text to 1909 in TRAI's format. Your operator replies with a complaint number.") { onPick(ReportTarget.TRAI_1909) }
        ReportRow(Icons.Filled.GppMaybe, AlterColors.Amber, "Fraud attempt, no money lost · Chakshu",
            "Copies the details and opens Sanchar Saathi (app or website) so you can paste them.") { onPick(ReportTarget.CHAKSHU) }
        ReportRow(Icons.Filled.LocalPolice, AlterColors.Crimson, "Lost money · Cyber Crime 1930",
            "Dials 1930 and copies the details to read out. Call within the first hour.") { onPick(ReportTarget.CYBER_1930) }
        if (reportsMade > 0) {
            Spacer(Modifier.height(8.dp))
            Text("You've made $reportsMade report${if (reportsMade == 1) "" else "s"} from Callion. Each one helps get these numbers shut down.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald)
        }
    }
}

@Composable
private fun ReportRow(icon: ImageVector, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(AlterColors.CardHigh)
            .clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}

// ───────────────────────────── Check anything ─────────────────────────────

data class CheckUiState(
    val input: String = "",
    val result: CheckResult? = null,
    /** What only this phone knows: your rules, your history with this number or sender. */
    val localFacts: List<CheckFact> = emptyList(),
)

class CheckActions(
    val onBack: () -> Unit = {},
    val onInput: (String) -> Unit = {},
    val onPaste: () -> Unit = {},
    val onCheck: () -> Unit = {},
    val onReport: () -> Unit = {},
    val onBlock: () -> Unit = {},
)

@Composable
fun CheckScreen(state: CheckUiState, actions: CheckActions, contentPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxSize().padding(contentPadding).imePadding()) {
        SubTopBar("Check anything", "Number, link or message · checked on your phone", actions.onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                OutlinedTextField(
                    value = state.input, onValueChange = actions.onInput, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
                    label = { Text("Paste a number, a link or a whole message") }, shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = actions.onPaste) { Icon(Icons.Filled.ContentPaste, null); Spacer(Modifier.width(6.dp)); Text("Paste") }
                    Button(onClick = actions.onCheck, enabled = state.input.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Check") }
                }
                Spacer(Modifier.height(6.dp))
                Text("Tip: in any app, share a text or link to Callion to check it. Callion never opens links and has no internet access.",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
            }
            state.result?.let { r ->
                item {
                    RiskCard(r.risk, compact = true, title = "${r.kind.label}: ${r.risk.level.label}", onReport = actions.onReport.takeIf { r.risk.level >= RiskLevel.MEDIUM })
                }
                val facts = state.localFacts + r.facts
                if (facts.isNotEmpty()) item {
                    SectionCard(title = "What Callion found") { facts.forEach { FactRow(it) } }
                }
                if (r.kind == com.altercall.ai.guard.CheckKind.NUMBER && r.risk.level >= RiskLevel.MEDIUM) item {
                    OutlinedButton(onClick = actions.onBlock, modifier = Modifier.fillMaxWidth()) { Text("Block this number for calls and texts", color = AlterColors.Crimson) }
                }
            }
        }
    }
}

@Composable
private fun FactRow(f: CheckFact) {
    val (icon, tint) = when (f.good) {
        true -> Icons.Filled.CheckCircle to AlterColors.Emerald
        false -> Icons.Filled.Warning to AlterColors.Amber
        null -> Icons.Filled.Info to AlterColors.TextSecondary
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
        Spacer(Modifier.width(10.dp))
        Text(f.text, style = MaterialTheme.typography.bodyMedium)
    }
}

// ───────────────────────────── Helplines ─────────────────────────────

@Composable
fun HelplinesScreen(onBack: () -> Unit, onCall: (Helpline) -> Unit, contentPadding: PaddingValues = PaddingValues()) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubTopBar("Real helplines", "Offline list · tap to call", onBack)
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AlterColors.Sky.copy(alpha = 0.10f)).padding(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Filled.GppGood, null, tint = AlterColors.Sky)
                    Spacer(Modifier.width(10.dp))
                    Text("Scammers post fake \"customer care\" numbers online. These come from each organisation's own website. " +
                        VerifiedDirectory.SOURCE_NOTE.substringAfter(". "), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                }
            }
            HelplineCategory.entries.forEach { cat ->
                val rows = VerifiedDirectory.helplines.filter { it.category == cat }
                item {
                    SectionCard(title = cat.label) {
                        rows.forEachIndexed { i, h ->
                            if (i > 0) Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onCall(h) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(h.org, fontWeight = FontWeight.SemiBold)
                                    Text("${h.number} · ${h.purpose}", style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                                }
                                Icon(Icons.Filled.Call, "Call ${h.org} on ${h.number}", tint = AlterColors.Emerald)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SubTopBar(title: String, subtitle: String?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(AlterColors.Card).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, maxLines = 1) }
        }
    }
}

/** Shield › Scam Guard card. */
@Composable
fun ScamGuardCard(
    otpGuard: Boolean,
    reportsMade: Int,
    onToggleOtpGuard: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onHelplines: () -> Unit,
    onFamily: () -> Unit = {},
) {
    SectionCard(title = "Scam Guard") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("OTP-on-call guard", style = MaterialTheme.typography.titleMedium)
                Text("Hides the code and warns full-screen if an OTP or payment request arrives while you're on a call with an unknown number",
                    style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
            androidx.compose.material3.Switch(checked = otpGuard, onCheckedChange = onToggleOtpGuard, colors = com.altercall.presentation.ui.theme.alterSwitchColors())
        }
        Spacer(Modifier.height(12.dp))
        GuardLink(Icons.Filled.Visibility, "Check anything", "Paste or share a number, link or message", onCheck)
        GuardLink(Icons.Filled.Call, "Real helplines", "1930, 1909 and bank numbers from their own sites", onHelplines)
        GuardLink(Icons.Filled.FamilyRestroom, "Family safety", "Elder mode, and a text to family if a scam call goes wrong", onFamily)
        if (reportsMade > 0) {
            Spacer(Modifier.height(6.dp))
            Text("You've reported $reportsMade scam${if (reportsMade == 1) "" else "s"} to TRAI, Chakshu or 1930 from Callion.",
                style = MaterialTheme.typography.bodySmall, color = AlterColors.Emerald)
        }
    }
}

@Composable
private fun GuardLink(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(AlterColors.Emerald.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = AlterColors.Emerald)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}
