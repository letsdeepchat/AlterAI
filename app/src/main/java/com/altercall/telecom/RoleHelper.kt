package com.altercall.telecom

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.altercall.domain.RoleRequestClassifier
import com.altercall.domain.RoleRequestOutcome

enum class AppRole(val roleName: String) {
    CALL_SCREENING(RoleManager.ROLE_CALL_SCREENING),
    DIALER(RoleManager.ROLE_DIALER),
    SMS(RoleManager.ROLE_SMS),
}

/**
 * RoleManager wrapper. Role requests MUST be preceded by the prominent disclosure (MainActivity
 * gate) — the UI enforces that ordering; this class never launches anything on its own.
 *
 * Flow (see AppNavHost › Shield route):
 *   requestIntent() → ActivityResultLauncher (timed) → classify() →
 *     GRANTED   → nothing (ON_RESUME refresh flips the badge)
 *     DECLINED  → snackbar with "Settings" action
 *     IGNORED / UNAVAILABLE → dialog explaining Settings › Default apps › Phone app
 */
class RoleHelper(private val context: Context) {
    private val rm get() = context.getSystemService(RoleManager::class.java)

    fun isAvailable(role: AppRole) = rm?.isRoleAvailable(role.roleName) == true
    fun isHeld(role: AppRole) = rm?.isRoleHeld(role.roleName) == true

    /** Intent for ActivityResultContracts.StartActivityForResult; null if the role doesn't exist on this device. */
    fun requestIntent(role: AppRole): Intent? =
        if (isAvailable(role)) runCatching { rm?.createRequestRoleIntent(role.roleName) }.getOrNull() else null

    fun classify(role: AppRole, resultCode: Int, elapsedMs: Long): RoleRequestOutcome =
        RoleRequestClassifier.classify(resultCode == Activity.RESULT_OK, isHeld(role), isAvailable(role), elapsedMs)

    /**
     * Opens Settings › Apps › Default apps. Falls back to the app's details page, then to Settings
     * root, because some OEM skins don't export ACTION_MANAGE_DEFAULT_APPS_SETTINGS.
     * Returns false only if nothing could be opened.
     */
    fun openDefaultAppsSettings(activity: Activity): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (i in candidates) {
            try { activity.startActivity(i); return true } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
        return false
    }

    /** Mode B = full autonomous handler (InCallService). Mode A = screening-only. */
    val isModeB get() = isHeld(AppRole.DIALER)
    val isModeA get() = isHeld(AppRole.CALL_SCREENING)
}
