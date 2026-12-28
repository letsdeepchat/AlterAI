package com.altercall.presentation.ui.screens

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.AppAlertDialog

/** Shown once after a crash. The report stays on the phone unless the user copies it somewhere. */
@Suppress("DEPRECATION") // LocalClipboardManager: the suspend Clipboard API adds nothing for plain text here
@Composable
fun CrashReportDialog(report: String, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AlterColors.Card,
        title = { Text("Callion closed unexpectedly") },
        text = {
            Text(
                "Details of what went wrong last time are below. They never leave this phone unless you copy them.\n\n$report",
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(report)); onDismiss() }) { Text("Copy details") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
