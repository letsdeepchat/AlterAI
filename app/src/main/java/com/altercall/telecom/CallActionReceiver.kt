package com.altercall.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Notification action buttons -> CallManager. Not exported; PendingIntents are immutable.
 * Uses an EntryPoint instead of @AndroidEntryPoint (Kotlin can't call the abstract super.onReceive).
 *
 * Each button carries the key of the call it was posted for. If that call is gone (already
 * disconnected, or the process was restarted and no call is bound), the tap clears the dead
 * notification and resets the call state instead of doing nothing, so a stale Answer / Decline /
 * End notification can never stay stuck in the shade.
 */
class CallActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun callManager(): CallManager }

    override fun onReceive(context: Context, intent: Intent) {
        val callManager = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).callManager()
        handle(context, callManager, intent.action ?: return, intent.getLongExtra(EXTRA_CALL_KEY, NO_KEY))
    }

    companion object {
        /** @return true if a live call took the action; false if the tap was stale and the call UI was cleared. */
        fun handle(context: Context, callManager: CallManager, action: String, key: Long): Boolean {
            val handled = if (key != NO_KEY) callManager.notificationAction(action, key) else when (action) {
                ACTION_ANSWER -> callManager.answer()
                ACTION_DECLINE -> callManager.decline()
                ACTION_HANG_UP -> callManager.hangUp()
                ACTION_TAKE_OVER -> callManager.takeOver()
                else -> false
            }
            if (!handled && !callManager.hasLiveCall()) {
                Log.i(TAG, "$action tapped for a call that no longer exists: clearing call notifications")
                CallCleanup.clearAll(context, callManager)
            }
            return handled
        }

        private const val TAG = "CallActionReceiver"
        const val ACTION_ANSWER = "com.altercall.action.ANSWER"
        const val ACTION_DECLINE = "com.altercall.action.DECLINE"
        const val ACTION_HANG_UP = "com.altercall.action.HANG_UP"
        const val ACTION_TAKE_OVER = "com.altercall.action.TAKE_OVER"
        const val EXTRA_CALL_KEY = "call_key"
        private const val NO_KEY = -1L
    }
}
