package com.altercall.domain

/** What actually happened after we launched RoleManager.createRequestRoleIntent(). */
enum class RoleRequestOutcome {
    /** Role is held now (some OEM skins return RESULT_CANCELED even after granting, so we re-check). */
    GRANTED,
    /** The user saw the system sheet and backed out / picked another app. → quiet snackbar. */
    DECLINED,
    /**
     * The system never showed a sheet: it returned RESULT_CANCELED within a few hundred ms. Seen with
     * sideloaded / closed-test builds on Android 14–16 OEM skins, after two prior denials
     * ("don't ask again" is implicit for roles), or under work profiles. → guide to Default apps.
     */
    IGNORED,
    /** Role does not exist on this device (e.g. some tablets / Android Go). → guide to Default apps. */
    UNAVAILABLE,
}

object RoleRequestClassifier {
    /**
     * Below this, a RESULT_CANCELED cannot have come from a human: the role sheet's enter animation
     * alone is ~300 ms. 700 ms leaves margin for slow devices without misreading a fast "back" tap.
     */
    const val IGNORED_THRESHOLD_MS = 700L

    fun classify(resultOk: Boolean, heldAfter: Boolean, available: Boolean, elapsedMs: Long): RoleRequestOutcome = when {
        heldAfter -> RoleRequestOutcome.GRANTED
        !available -> RoleRequestOutcome.UNAVAILABLE
        // RESULT_OK but still not holding the role: the platform dropped the request.
        resultOk -> RoleRequestOutcome.IGNORED
        elapsedMs in 0 until IGNORED_THRESHOLD_MS -> RoleRequestOutcome.IGNORED
        else -> RoleRequestOutcome.DECLINED
    }
}
