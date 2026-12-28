package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.altercall.backup.BackupCrypto
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.BackupUiState
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

class BackupActions(
    val onBack: () -> Unit = {},
    /** The password is set; open the system "save as" picker. */
    val onCreate: (CharArray) -> Unit = {},
    /** Open the system file picker; the password is asked for once a file is chosen. */
    val onPickRestore: () -> Unit = {},
    val onRestore: (CharArray) -> Unit = {},
    val onCancelRestore: () -> Unit = {},
)

/** Messages › Backup & restore. Sealed with the user's password on the phone; there is no Callion server. */
@Composable
fun BackupScreen(
    state: BackupUiState,
    actions: BackupActions,
    contentPadding: PaddingValues = PaddingValues(),
    /** A file was picked for restore and needs its password. */
    askRestorePassword: Boolean = false,
    restoreError: String? = null,
) {
    var creating by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        SubScreenTopBar("Backup & restore", actions.onBack, subtitle = "Encrypted with your password, on this phone")
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Lock, null, tint = AlterColors.Emerald)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Your texts live only on this phone", style = MaterialTheme.typography.titleMedium)
                        if (state.onPhone.isNotEmpty()) Text(state.onPhone, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Make a backup file before you change or reset your phone. It holds your texts, favourites, groups, " +
                        "family guardians, auto-replies and Callion settings, locked with a password you choose.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { creating = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
                ) {
                    Icon(Icons.Filled.CloudUpload, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Create backup file")
                }
                OutlinedButton(onClick = actions.onPickRestore, enabled = !state.busy, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Icon(Icons.Filled.Restore, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Restore from a backup file")
                }
                if (state.busy) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = AlterColors.Emerald)
                    Text(state.busyLabel, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary, modifier = Modifier.padding(top = 4.dp))
                }
            }
            state.result?.let { r ->
                SectionCard {
                    Text(r, style = MaterialTheme.typography.bodyMedium, color = if (state.resultOk) AlterColors.Emerald else AlterColors.Amber)
                }
            }
            SectionCard(title = "Good to know") {
                Note("Save the file anywhere: Google Drive, a pen drive, or email it to yourself. Without the password it's unreadable.")
                Note("Callion can't reset or recover the password. Write it down somewhere safe.")
                Note("Restoring adds what's missing. Texts already on the phone aren't doubled, and nothing is deleted.")
                Note("Call history stays in your phone's own call log, so it isn't part of this file.")
            }
        }
    }
    if (creating) PasswordDialog(
        title = "Choose a backup password", confirmLabel = "Choose where to save", needConfirm = true,
        onConfirm = { creating = false; actions.onCreate(it) }, onDismiss = { creating = false },
    )
    if (askRestorePassword) PasswordDialog(
        title = "Enter the backup password", confirmLabel = "Restore", needConfirm = false, error = restoreError, busy = state.busy,
        note = "Texts, guardians, auto-replies and settings from the file are added to this phone.",
        onConfirm = actions.onRestore, onDismiss = actions.onCancelRestore,
    )
}

@Composable
internal fun PasswordDialog(
    title: String,
    confirmLabel: String,
    needConfirm: Boolean,
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit,
    error: String? = null,
    busy: Boolean = false,
    note: String? = null,
) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val strength = BackupCrypto.strength(pass)
    val ok = if (needConfirm) strength > 0 && pass == again else pass.isNotEmpty()
    val vt = if (show) VisualTransformation.None else PasswordVisualTransformation()
    AppAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary) }
                OutlinedTextField(
                    pass, { pass = it }, label = { Text("Password") }, singleLine = true, visualTransformation = vt,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = { show = !show }) {
                            Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (show) "Hide password" else "Show password")
                        }
                    },
                    isError = error != null, supportingText = error?.let { e -> { Text(e) } },
                )
                if (needConfirm) {
                    StrengthMeter(strength)
                    OutlinedTextField(
                        again, { again = it }, label = { Text("Type it again") }, singleLine = true, visualTransformation = vt,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                        isError = again.isNotEmpty() && again != pass,
                        supportingText = { if (again.isNotEmpty() && again != pass) Text("Doesn't match") },
                    )
                }
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AlterColors.Emerald)
                    Spacer(Modifier.width(8.dp)); Text("Checking the password…", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(pass.toCharArray()) }, enabled = ok && !busy) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
private fun StrengthMeter(level: Int) {
    val (label, color) = when (level) {
        0 -> "At least ${BackupCrypto.MIN_PASSWORD} characters" to AlterColors.TextMuted
        1 -> "Weak: add words, numbers or symbols" to AlterColors.Amber
        2 -> "Fair" to AlterColors.Sky
        else -> "Strong" to AlterColors.Emerald
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { i ->
                Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i < level) color else AlterColors.Outline))
            }
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = if (level == 0) AlterColors.TextSecondary else color, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun Note(text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text("•", color = AlterColors.Emerald, modifier = Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
