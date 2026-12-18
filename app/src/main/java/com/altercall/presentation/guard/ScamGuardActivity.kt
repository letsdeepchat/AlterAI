package com.altercall.presentation.guard

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.altercall.data.repository.SmsRepository
import com.altercall.guard.ScamGuard
import com.altercall.presentation.ui.screens.ScamGuardActions
import com.altercall.presentation.ui.screens.ScamGuardScreen
import com.altercall.presentation.ui.screens.ScamGuardUi
import com.altercall.presentation.ui.theme.AlterTheme
import com.altercall.security.SecureScreen
import com.altercall.telecom.CallManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen OTP-on-call warning. Opens over the call screen and the lock screen, with the code hidden, a big
 * "Hang up now" while the call is still on, and 1930. Closes itself when there is no warning to show.
 */
@AndroidEntryPoint
class ScamGuardActivity : ComponentActivity() {

    @Inject lateinit var guard: ScamGuard
    @Inject lateinit var calls: CallManager
    @Inject lateinit var sms: SmsRepository
    @Inject lateinit var guardianNotifier: com.altercall.guard.GuardianNotifier
    @Inject lateinit var settings: com.altercall.data.prefs.SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        if (guard.alert.value == null) { finish(); return }
        setContent {
            val text by remember { settings.settings.map { it.fontSize to it.elderMode } }
                .collectAsStateWithLifecycle(com.altercall.domain.FontSizePreset.DEFAULT to false)
            AlterTheme { com.altercall.presentation.ui.components.AppTextScale(text.first, text.second) {
                SecureScreen() // the code must never land in a screenshot or the recents thumbnail
                val alert by guard.alert.collectAsStateWithLifecycle()
                val call by calls.call.collectAsStateWithLifecycle()
                var revealed by remember { mutableStateOf(false) }
                val guardians by remember { sms.observeGuardians() }.collectAsStateWithLifecycle(emptyList())
                val texted by guardianNotifier.lastTexted.collectAsStateWithLifecycle()
                val a = alert ?: run { finish(); return@AppTextScale }
                val d = a.decision
                ScamGuardScreen(
                    ScamGuardUi(
                        kind = d.kind, title = d.title, advice = d.advice, maskedBody = d.maskedBody,
                        revealedBody = a.originalBody.takeIf { revealed }, sender = a.sender, callerLabel = d.callerLabel,
                        live = d.live && call != null,
                        guardianName = guardians.firstOrNull()?.name,
                        // Only a text sent for this warning (it goes out within seconds of the code arriving).
                        guardiansTexted = texted?.takeIf { (t, _) -> t >= a.atMs - 60_000L }?.second,
                    ),
                    ScamGuardActions(
                        onHangUp = { calls.hangUp() },
                        onCall1930 = {
                            if (call != null) calls.hangUp()
                            runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:1930")).setPackage(packageName)) }
                        },
                        onReveal = {
                            revealed = true
                            lifecycleScope.launch { runCatching { sms.unguard(a.messageId) } }
                        },
                        onDismiss = { guard.dismiss(); finish() },
                        onCallGuardian = {
                            guardians.firstOrNull()?.let { g ->
                                if (call != null) calls.hangUp() // never keep the suspected scammer on the line
                                runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(g.number))).setPackage(packageName)) }
                            }
                        },
                    ),
                )
            } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (guard.alert.value == null) finish()
    }
}
