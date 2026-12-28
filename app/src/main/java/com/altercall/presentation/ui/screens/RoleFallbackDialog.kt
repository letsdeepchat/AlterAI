package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

/** Why we're showing the manual path instead of the system role sheet. */
enum class RoleFallbackReason { IGNORED, UNAVAILABLE }

/**
 * Shown when Android silently ignores RoleManager.createRequestRoleIntent() (sideloaded /
 * closed-test builds on some Android 14–16 OEM skins, or after two earlier denials) or the role
 * doesn't exist. Explains the manual path; never nags — one dialog per explicit tap on "Set up".
 */
@Composable
fun RoleFallbackDialog(
    role: RoleKind,
    reason: RoleFallbackReason,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AlterColors.Card,
        icon = { Icon(Icons.Filled.Settings, null, tint = AlterColors.Emerald) },
        title = { Text(roleFallbackTitle(role), style = MaterialTheme.typography.titleLarge) },
        text = { RoleFallbackBody(role, reason) },
        confirmButton = { Button(onClick = onOpenSettings) { Text("Open settings") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

private fun slotOf(role: RoleKind) = when (role) {
    RoleKind.DIALER -> "Phone app"
    RoleKind.SMS -> "SMS app"
    RoleKind.CALL_SCREENING -> "Caller ID & spam app"
}

fun roleFallbackTitle(role: RoleKind) = "Set Callion as ${slotOf(role)}"

@Composable
fun RoleFallbackBody(role: RoleKind, reason: RoleFallbackReason) {
    val slot = slotOf(role)
    val why = when (reason) {
        RoleFallbackReason.IGNORED ->
            "Android didn't show its usual prompt. This is normal for sideloaded or test builds on some " +
                "Android 14–16 phones, and after the prompt has been declined twice."
        RoleFallbackReason.UNAVAILABLE ->
            "This phone doesn't offer the request prompt for this role, but you can still choose Callion manually."
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(why, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
        Step(1, "Tap Open settings (Default apps)")
        Step(2, "Tap “$slot”")
        Step(3, "Choose Callion, then come back")
        Text(
            "The Shield tab updates automatically when you return.",
            style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted,
        )
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$n", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = AlterColors.Background,
            modifier = Modifier.clip(CircleShape).background(AlterColors.Emerald).size(22.dp).padding(top = 2.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
