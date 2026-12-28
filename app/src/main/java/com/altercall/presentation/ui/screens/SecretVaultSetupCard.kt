package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.altercall.R
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.components.SectionCard
import com.altercall.presentation.ui.model.SecretVaultSetupUi
import com.altercall.presentation.ui.model.VaultSetupStep
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.security.vault.SecretDialCode
import com.altercall.presentation.ui.components.AppAlertDialog

class VaultSetupActions(
    val onSetup: () -> Unit = {},
    val onChange: () -> Unit = {},
    val onForgot: () -> Unit = {},
    val onTurnOff: () -> Unit = {},
    val onSave: (digits: String, confirm: String) -> Unit = { _, _ -> },
    val onCheckCurrent: (digits: String) -> Unit = {},
    val onConfirmOff: () -> Unit = {},
    val onDismiss: () -> Unit = {},
)

/**
 * Vault tab › Secret vault (1.4.0). Off: what it does and a Set up button. On: its state in plain words (never flags or
 * cipher names), with Change code, Forgot code? and Turn off. The vault itself opens only from the keypad.
 */
@Composable
fun SecretVaultSetupCard(state: SecretVaultSetupUi, actions: VaultSetupActions) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Lock, null, tint = AlterColors.Emerald, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.vault_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Pill(
                stringResource(if (state.codeSet) R.string.vault_setup_state_on else R.string.vault_setup_state_off),
                if (state.codeSet) AlterColors.Emerald else AlterColors.TextMuted,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (!state.codeSet) {
            Text(stringResource(R.string.vault_setup_body), style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = actions.onSetup, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AlterColors.Emerald, contentColor = AlterColors.Background),
            ) { Text(stringResource(R.string.vault_setup_button)) }
        } else {
            StatusLine(pluralStringResource(R.plurals.vault_items, state.itemCount, state.itemCount))
            if (state.setLabel.isNotBlank()) StatusLine(state.setLabel)
            if (state.verifiedLabel.isNotBlank()) StatusLine(state.verifiedLabel)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.Dialpad, null, tint = AlterColors.TextMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.vault_setup_how), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = actions.onChange) { Text(stringResource(R.string.vault_setup_change)) }
                TextButton(onClick = actions.onForgot) { Text(stringResource(R.string.vault_setup_forgot)) }
                TextButton(onClick = actions.onTurnOff) { Text(stringResource(R.string.vault_setup_off), color = AlterColors.Crimson) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Shield, null, tint = AlterColors.TextMuted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vault_setup_safety), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
        }
    }
    when (state.step) {
        VaultSetupStep.NONE -> Unit
        VaultSetupStep.NEW_CODE -> NewCodeDialog(first = !state.codeSet, onSave = actions.onSave, onDismiss = actions.onDismiss)
        VaultSetupStep.CURRENT_FOR_CHANGE, VaultSetupStep.CURRENT_FOR_OFF -> CurrentCodeDialog(state.wrongCurrent, actions.onCheckCurrent, actions.onDismiss)
        VaultSetupStep.CONFIRM_OFF -> AppAlertDialog(
            onDismissRequest = actions.onDismiss,
            title = { Text(stringResource(R.string.vault_off_title)) },
            text = { Text(stringResource(R.string.vault_off_body)) },
            confirmButton = { TextButton(onClick = actions.onConfirmOff) { Text(stringResource(R.string.vault_setup_off), color = AlterColors.Crimson) } },
            dismissButton = { TextButton(onClick = actions.onDismiss) { Text(stringResource(R.string.common_cancel)) } },
            containerColor = AlterColors.Card,
        )
    }
}

@Composable
private fun StatusLine(text: String) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(AlterColors.Emerald))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Digits only; shows the code as it will be dialled (#2580#) and why it can't be used, in words. */
@Composable
private fun NewCodeDialog(first: Boolean, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var digits by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val code = SecretDialCode.fromDigits(digits)
    val shapeProblem = if (digits.isEmpty()) null else SecretDialCode.validate(code)
    val problem = shapeProblem ?: if (confirm.isNotEmpty()) SecretDialCode.validate(code, SecretDialCode.fromDigits(confirm)) else null
    val ready = digits.isNotEmpty() && confirm.isNotEmpty() && problem == null
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (first) R.string.vault_code_dialog_title else R.string.vault_code_dialog_new_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    digits, { v -> digits = v.filter(Char::isDigit).take(SecretDialCode.MAX_DIGITS) },
                    label = { Text(stringResource(R.string.vault_code_digits)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = shapeProblem != null, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    confirm, { v -> confirm = v.filter(Char::isDigit).take(SecretDialCode.MAX_DIGITS) },
                    label = { Text(stringResource(R.string.vault_code_confirm)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = problem == SecretDialCode.Problem.MISMATCH, modifier = Modifier.fillMaxWidth(),
                )
                when {
                    problem != null -> Text(problemText(problem), style = MaterialTheme.typography.bodySmall, color = AlterColors.Crimson)
                    digits.length >= SecretDialCode.MIN_DIGITS -> Text(
                        stringResource(R.string.vault_code_preview, "#" + "•".repeat(digits.length) + "#"),
                        style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary,
                    )
                }
                Text(stringResource(R.string.vault_setup_safety), style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(digits, confirm) }, enabled = ready) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}

@Composable
private fun problemText(p: SecretDialCode.Problem): String = stringResource(
    when (p) {
        SecretDialCode.Problem.SHAPE -> R.string.vault_code_err_shape
        SecretDialCode.Problem.TOO_SHORT -> R.string.vault_code_err_short
        SecretDialCode.Problem.TOO_LONG -> R.string.vault_code_err_long
        SecretDialCode.Problem.EMERGENCY -> R.string.vault_code_err_emergency
        SecretDialCode.Problem.CARRIER_CODE -> R.string.vault_code_err_carrier
        SecretDialCode.Problem.MISMATCH -> R.string.vault_code_err_mismatch
    },
)

/** On a phone without a screen lock, changing or turning off the code needs the current code. */
@Composable
private fun CurrentCodeDialog(wrong: Boolean, onCheck: (String) -> Unit, onDismiss: () -> Unit) {
    var digits by remember { mutableStateOf("") }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.vault_verify_title)) },
        text = {
            OutlinedTextField(
                digits, { v -> digits = v.filter(Char::isDigit).take(SecretDialCode.MAX_DIGITS) },
                label = { Text(stringResource(R.string.vault_code_digits)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = wrong, supportingText = { if (wrong) Text(stringResource(R.string.vault_verify_failed)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onCheck(digits) }, enabled = digits.length >= SecretDialCode.MIN_DIGITS) { Text(stringResource(R.string.common_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
        containerColor = AlterColors.Card,
    )
}
