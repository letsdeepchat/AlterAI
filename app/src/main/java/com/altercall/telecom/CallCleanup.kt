package com.altercall.telecom

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.telecom.TelecomManager
import android.util.Log

/**
 * Last line of defence against a call UI that outlives its call: used when a notification button
 * or the in-call screen finds no live call, and once at app start (a notification posted by a
 * process that has since died stays in the shade otherwise).
 */
object CallCleanup {
    private const val TAG = "CallCleanup"

    /** Removes every call notification, stops the screening service and resets the call state to idle. */
    fun clearAll(context: Context, callManager: CallManager?) {
        val nm = context.getSystemService(NotificationManager::class.java)
        ScreeningForegroundService.stop(context)
        nm?.cancel(CallNotifications.ID_CALL)
        nm?.cancel(ScreeningForegroundService.NOTIFICATION_ID)
        callManager?.publishLive(null)
        callManager?.publish(null)
    }

    /**
     * At app start: if Android says no call is in progress and no InCallService is bound, any call
     * notification still showing is left over from a previous process. Only the default dialer may
     * ask (the app has no READ_PHONE_STATE), and only the default dialer posts call notifications.
     */
    @SuppressLint("MissingPermission") // guarded: ROLE_DIALER holders may call isInCall without READ_PHONE_STATE
    fun sweepIfNoCall(context: Context, callManager: CallManager) {
        if (callManager.hasLiveCall()) return
        if (context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) != true) return
        val inCall = try {
            context.getSystemService(TelecomManager::class.java)?.isInCall ?: return
        } catch (e: SecurityException) {
            Log.d(TAG, "isInCall not permitted: ${e.message}"); return
        }
        if (!inCall) clearAll(context, callManager)
    }
}
