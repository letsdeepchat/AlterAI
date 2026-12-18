package com.altercall.presentation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.RoleRequestOutcome
import com.altercall.presentation.ui.screens.RoleDisclosureDialog
import com.altercall.presentation.ui.screens.RoleFallbackDialog
import com.altercall.presentation.ui.screens.RoleFallbackReason
import com.altercall.presentation.ui.screens.RoleKind
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Activity-scoped state shared by all tabs: role holdings (refreshed ON_RESUME) and the Messages badge. */
@HiltViewModel
class MainViewModel @Inject constructor(
    val roles: RoleHelper,
    sms: SmsRepository,
    private val outgoing: com.altercall.telecom.OutgoingCalls,
    private val vaultSession: com.altercall.security.vault.VaultSession,
) : ViewModel() {
    /** Leaving Callion (or the screen turning off) locks the secret vault. */
    fun lockVault() = vaultSession.lock()

    /** Call from anywhere (contacts, call history). False = CALL_PHONE is missing and must be asked for. */
    fun call(number: String): Boolean = if (!outgoing.canPlace()) false else { outgoing.place(number); true }

    private val _held = MutableStateFlow(snapshot())
    val held: StateFlow<Map<AppRole, Boolean>> = _held
    val unread: StateFlow<Int> = sms.observeUnread().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun refresh() { _held.value = snapshot() }
    private fun snapshot() = AppRole.entries.associateWith { roles.isHeld(it) }
}

fun AppRole.kind() = when (this) {
    AppRole.DIALER -> RoleKind.DIALER
    AppRole.SMS -> RoleKind.SMS
    AppRole.CALL_SCREENING -> RoleKind.CALL_SCREENING
}

fun RoleKind.role() = when (this) {
    RoleKind.DIALER -> AppRole.DIALER
    RoleKind.SMS -> AppRole.SMS
    RoleKind.CALL_SCREENING -> AppRole.CALL_SCREENING
}

private fun AppRole.slot() = when (this) {
    AppRole.DIALER -> "phone app"
    AppRole.SMS -> "SMS app"
    AppRole.CALL_SCREENING -> "caller ID & spam app"
}

/**
 * Role request flow, used by Shield and Messages:
 *   1. RoleDisclosureDialog with the exact prominent-disclosure text → "Continue"
 *   2. RoleManager.createRequestRoleIntent via ActivityResultLauncher, timed
 *   3. RoleHelper.classify(resultCode, elapsed):
 *        GRANTED   → snackbar "now your …"; ON_RESUME refresh flips every badge
 *        DECLINED  → snackbar with a "Settings" action (non-intrusive)
 *        IGNORED / UNAVAILABLE → RoleFallbackDialog → Settings › Default apps
 * Returns the function screens call to start a request.
 */
@Composable
fun rememberRoleFlow(activity: Activity, helper: RoleHelper, snackbar: SnackbarHostState, onChanged: () -> Unit): (AppRole) -> Unit {
    val scope = rememberCoroutineScope()
    var disclosureFor by rememberSaveable { mutableStateOf<AppRole?>(null) }
    var pending by rememberSaveable { mutableStateOf<AppRole?>(null) }
    var launchedAt by rememberSaveable { mutableLongStateOf(0L) }
    var fallbackFor by rememberSaveable { mutableStateOf<AppRole?>(null) }
    var fallbackReason by rememberSaveable { mutableStateOf(RoleFallbackReason.IGNORED) }

    fun showFallback(role: AppRole, reason: RoleFallbackReason) { fallbackFor = role; fallbackReason = reason }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val role = pending ?: return@rememberLauncherForActivityResult
        pending = null
        val outcome = helper.classify(role, res.resultCode, SystemClock.elapsedRealtime() - launchedAt)
        onChanged()
        when (outcome) {
            RoleRequestOutcome.GRANTED -> scope.launch { snackbar.showSnackbar("Callion is now your ${role.slot()}") }
            RoleRequestOutcome.DECLINED -> scope.launch {
                val r = snackbar.showSnackbar(
                    "Callion isn't your ${role.slot()} yet", actionLabel = "Settings",
                    withDismissAction = true, duration = SnackbarDuration.Long,
                )
                if (r == SnackbarResult.ActionPerformed) helper.openDefaultAppsSettings(activity)
            }
            RoleRequestOutcome.IGNORED -> showFallback(role, RoleFallbackReason.IGNORED)
            RoleRequestOutcome.UNAVAILABLE -> showFallback(role, RoleFallbackReason.UNAVAILABLE)
        }
    }

    fun launchSystemPrompt(role: AppRole) {
        val intent = helper.requestIntent(role) ?: return showFallback(role, RoleFallbackReason.UNAVAILABLE)
        pending = role
        launchedAt = SystemClock.elapsedRealtime()
        try { launcher.launch(intent) } catch (_: ActivityNotFoundException) { pending = null; showFallback(role, RoleFallbackReason.IGNORED) }
    }

    disclosureFor?.let { role ->
        RoleDisclosureDialog(role.kind(), onContinue = { disclosureFor = null; launchSystemPrompt(role) }, onCancel = { disclosureFor = null })
    }
    fallbackFor?.let { role ->
        RoleFallbackDialog(
            role.kind(), fallbackReason,
            onOpenSettings = {
                fallbackFor = null
                if (!helper.openDefaultAppsSettings(activity)) scope.launch { snackbar.showSnackbar("Open Settings › Apps › Default apps") }
            },
            onDismiss = { fallbackFor = null },
        )
    }

    return { role ->
        if (helper.isHeld(role)) scope.launch { snackbar.showSnackbar("Callion is already your ${role.slot()}") }
        else disclosureFor = role
    }
}
