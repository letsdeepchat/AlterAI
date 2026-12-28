package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GppBad
import androidx.compose.material.icons.filled.LocalPhone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.ai.guard.SensitiveKind
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.theme.MonoStyle
import com.altercall.presentation.ui.components.AppAlertDialog

/** What the full-screen OTP-on-call warning shows. Pure, so it renders in tools/ui-preview. */
data class ScamGuardUi(
    val kind: SensitiveKind,
    val title: String,
    val advice: String,
    val maskedBody: String,
    /** Set once the user chose to see the code. */
    val revealedBody: String? = null,
    val sender: String,
    val callerLabel: String,
    val live: Boolean,
    /** 1.3.0: the first family guardian, for "Call Rahul". */
    val guardianName: String? = null,
    /** 1.3.0: "Rahul and Priya" when Callion has just texted them. */
    val guardiansTexted: String? = null,
)

class ScamGuardActions(
    val onHangUp: () -> Unit = {},
    val onCall1930: () -> Unit = {},
    val onReveal: () -> Unit = {},
    val onDismiss: () -> Unit = {},
    val onCallGuardian: () -> Unit = {},
)

/** Red, full-screen, over the call screen and the lock screen. The safe choice is always the big button. */
@Composable
fun ScamGuardScreen(state: ScamGuardUi, actions: ScamGuardActions) {
    var confirmReveal by remember { mutableStateOf(false) }
    val red = AlterColors.Crimson
    Surface(Modifier.fillMaxSize(), color = AlterColors.Background, contentColor = AlterColors.TextPrimary) {
        Column(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(red.copy(alpha = 0.42f), red.copy(alpha = 0.12f), AlterColors.Background)))
                .windowInsetsPadding(WindowInsets.systemBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SCAM GUARD", color = red, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 13.sp)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.size(104.dp).clip(CircleShape).background(red.copy(alpha = 0.22f)).border(2.dp, red.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.GppBad, null, tint = red, modifier = Modifier.size(58.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(state.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(state.advice, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = AlterColors.TextPrimary.copy(alpha = 0.92f))
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(AlterColors.Card)
                    .border(1.dp, red.copy(alpha = 0.35f), RoundedCornerShape(18.dp)).padding(14.dp),
            ) {
                Text("From ${state.sender}", style = MaterialTheme.typography.labelLarge, color = AlterColors.TextSecondary)
                Spacer(Modifier.height(6.dp))
                Text(state.revealedBody ?: state.maskedBody, style = MonoStyle.copy(fontSize = 15.sp))
                if (state.revealedBody == null && state.kind == SensitiveKind.OTP) {
                    Spacer(Modifier.height(6.dp))
                    Text("Code hidden by Scam Guard", fontSize = 12.sp, color = AlterColors.Amber)
                }
            }
            Spacer(Modifier.height(22.dp))
            if (state.live) {
                Button(
                    onClick = actions.onHangUp, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(29.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = AlterColors.TextPrimary),
                ) { Icon(Icons.Filled.CallEnd, null); Spacer(Modifier.width(10.dp)); Text("Hang up now", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                Spacer(Modifier.height(10.dp))
            }
            OutlinedButton(onClick = actions.onCall1930, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp)) {
                Icon(Icons.Filled.LocalPhone, null, tint = AlterColors.Amber); Spacer(Modifier.width(10.dp))
                Text(if (state.kind == SensitiveKind.MONEY_SENT) "Lost money? Call 1930 now" else "Call 1930 (Cyber Crime Helpline)", color = AlterColors.Amber)
            }
            if (state.guardianName != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = actions.onCallGuardian, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(26.dp)) {
                    Icon(Icons.Filled.LocalPhone, null, tint = AlterColors.Emerald); Spacer(Modifier.width(10.dp))
                    Text("Call ${state.guardianName} (family)", color = AlterColors.Emerald, maxLines = 1)
                }
            }
            if (state.guardiansTexted != null) {
                Spacer(Modifier.height(10.dp))
                Text("We've texted ${state.guardiansTexted} to call you. The code wasn't shared.", style = MaterialTheme.typography.bodyMedium,
                    color = AlterColors.Emerald, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (state.revealedBody == null && state.kind == SensitiveKind.OTP) {
                    TextButton(onClick = { confirmReveal = true }) {
                        Icon(Icons.Filled.Visibility, null, tint = AlterColors.TextSecondary, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("I asked for this code", color = AlterColors.TextSecondary)
                    }
                } else Spacer(Modifier.width(1.dp))
                TextButton(onClick = actions.onDismiss) { Text("Close", color = AlterColors.TextSecondary) }
            }
        }
    }
    if (confirmReveal) AppAlertDialog(
        onDismissRequest = { confirmReveal = false },
        title = { Text("Show the code?") },
        text = { Text("Only if you asked for it yourself, on a website or an app you opened. Never read a code to anyone on a call, whoever they say they are.") },
        confirmButton = { TextButton(onClick = { confirmReveal = false; actions.onReveal() }) { Text("Show code") } },
        dismissButton = { TextButton(onClick = { confirmReveal = false }) { Text("Keep hidden") } },
    )
}
