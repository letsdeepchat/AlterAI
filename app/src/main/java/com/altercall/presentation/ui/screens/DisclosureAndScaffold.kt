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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.TextAutoSize
import com.altercall.presentation.ui.model.Tab
import com.altercall.presentation.ui.theme.AlterColors

/** Exact prominent-disclosure sentence (Play User Data policy); shown before ROLE_DIALER / ROLE_SMS requests. */
const val DISCLOSURE_TEXT =
    "Callion processes calls and messages locally on-device for spam protection. " +
        "Contacts, call logs, and SMS remain encrypted locally and are never uploaded."

private val DISCLOSURE_POINTS = listOf(
    "Caller numbers and incoming texts are checked against your encrypted rules and on-device models.",
    "When screening, Callion answers callers with an on-device neural voice, uses the microphone to hear them and transcribes the reply offline.",
    "If the AI doesn't connect a caller, it asks them for a voice note and says it's recorded. The recording is encrypted on this phone.",
    "As your SMS app, Callion stores messages in an encrypted database on this phone. Bank and OTP texts are never sent anywhere.",
    "Contacts are read only to recognise known callers and senders; they're never copied or stored.",
    "The app has no internet permission and contains no ads or analytics.",
)

/**
 * Prominent Disclosure (Play User Data policy). Shown full-screen, in-app, BEFORE any runtime
 * permission prompt or RoleManager.createRequestRoleIntent; requires an affirmative tap.
 */
@Composable
fun ProminentDisclosure(onAccept: () -> Unit, onDecline: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = AlterColors.Background, contentColor = AlterColors.TextPrimary) {
    Column(Modifier.fillMaxSize().background(AlterColors.Background).verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(32.dp))
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(AlterColors.Emerald.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.VerifiedUser, null, tint = AlterColors.Emerald, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("How Callion uses your calls and messages", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(14.dp))
        Text(DISCLOSURE_TEXT, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(18.dp))
        DISCLOSURE_POINTS.forEach {
            Row(Modifier.padding(vertical = 6.dp)) {
                Icon(Icons.Filled.Lock, null, tint = AlterColors.Emerald, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                Spacer(Modifier.width(10.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Next, Android will ask you to allow the microphone, contacts and notifications. You can then choose Callion as your phone app and SMS app from the Shield and Messages tabs.",
            style = MaterialTheme.typography.bodySmall, color = AlterColors.TextMuted)
        Spacer(Modifier.height(28.dp))
        Button(onClick = onAccept, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("I understand, continue", fontWeight = FontWeight.SemiBold) }
        TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) { Text("Not now", color = AlterColors.TextSecondary) }
    }
    }
}

@Composable
fun MainScaffold(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    snackbarHostState: SnackbarHostState? = null,
    showBottomBar: Boolean = true,
    badges: Map<Tab, Int> = emptyMap(),
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        containerColor = AlterColors.Background,
        // System bars and the display cutout (left/right in landscape, or a corner cutout); the
        // keyboard is handled per screen with imePadding().
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        snackbarHost = {
            if (snackbarHostState != null) SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    data, containerColor = AlterColors.CardHigh, contentColor = AlterColors.TextPrimary,
                    actionColor = AlterColors.Emerald, shape = RoundedCornerShape(14.dp),
                )
            }
        },
        bottomBar = {
            if (showBottomBar) NavigationBar(containerColor = AlterColors.Card, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = selected == t, onClick = { onSelect(t) },
                        icon = {
                            val n = badges[t] ?: 0
                            BadgedBox(badge = { if (n > 0) Badge(containerColor = AlterColors.Crimson) { Text(if (n > 99) "99+" else "$n") } }) {
                                Icon(when (t) {
                                    Tab.DIALER -> Icons.Filled.Dialpad
                                    Tab.MESSAGES -> Icons.Filled.Sms
                                    Tab.SHIELD -> Icons.Filled.Shield
                                    Tab.RULES -> Icons.Filled.Tune
                                    Tab.VAULT -> Icons.Filled.Lock
                                }, t.label)
                            }
                        },
                        // One line that shrinks to fit: with a large system font or display size
                        // "Messages" was wider than its fifth of the bar and lost its first letter.
                        // The floor is divided by the font scale so the label can always shrink
                        // to fit rather than wrap, clip or ellipsize.
                        label = {
                            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                            Text(
                                t.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp),
                                autoSize = TextAutoSize.StepBased(minFontSize = (7f / scale).sp, maxFontSize = 12.sp, stepSize = 0.25.sp),
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AlterColors.Background, selectedTextColor = AlterColors.Emerald,
                            indicatorColor = AlterColors.Emerald,
                            unselectedIconColor = AlterColors.TextSecondary, unselectedTextColor = AlterColors.TextSecondary,
                        ),
                    )
                }
            }
        },
        content = content,
    )
}
