package com.altercall.presentation.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

/**
 * Prominent disclosure shown immediately before Android's role prompt for ROLE_DIALER / ROLE_SMS
 * (and call screening). Contains the exact required sentence; the role intent is only launched
 * from "Continue".
 */
@Composable
fun RoleDisclosureDialog(role: RoleKind, onContinue: () -> Unit, onCancel: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onCancel,
        containerColor = AlterColors.Card,
        icon = { Icon(Icons.Filled.VerifiedUser, null, tint = AlterColors.Emerald) },
        title = { Text(roleDisclosureTitle(role), style = MaterialTheme.typography.titleLarge) },
        text = { RoleDisclosureBody(role) },
        confirmButton = { Button(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Not now") } },
    )
}

fun roleDisclosureTitle(role: RoleKind) = when (role) {
    RoleKind.DIALER -> "Use Callion as your phone app"
    RoleKind.SMS -> "Use Callion as your SMS app"
    RoleKind.CALL_SCREENING -> "Use Callion for caller ID & spam"
}

@Composable
fun RoleDisclosureBody(role: RoleKind) {
    val what = when (role) {
        RoleKind.DIALER -> "Android will ask you to make Callion the default phone app so the AI can answer and screen unknown callers."
        RoleKind.SMS -> "Android will ask you to make Callion the default SMS app. SMS access comes only from this role; the app never asks for SMS permissions separately."
        RoleKind.CALL_SCREENING -> "Android will ask you to let Callion screen calls before they ring."
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(DISCLOSURE_TEXT, style = MaterialTheme.typography.bodyLarge, color = AlterColors.TextPrimary)
        Text(what, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
    }
}
