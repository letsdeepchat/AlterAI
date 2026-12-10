package com.altercall.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Notification action buttons -> CallManager. Not exported; PendingIntents are immutable.
 * Uses an EntryPoint instead of @AndroidEntryPoint (Kotlin can't call the abstract super.onReceive).
 */
class CallActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps { fun callManager(): CallManager }

    override fun onReceive(context: Context, intent: Intent) {
        val callManager = EntryPointAccessors.fromApplication(context.applicationContext, Deps::class.java).callManager()
        when (intent.action) {
            ACTION_ANSWER -> callManager.answer()
            ACTION_DECLINE -> callManager.decline()
            ACTION_HANG_UP -> callManager.hangUp()
            ACTION_TAKE_OVER -> callManager.takeOver()
        }
    }

    companion object {
        const val ACTION_ANSWER = "com.altercall.action.ANSWER"
        const val ACTION_DECLINE = "com.altercall.action.DECLINE"
        const val ACTION_HANG_UP = "com.altercall.action.HANG_UP"
        const val ACTION_TAKE_OVER = "com.altercall.action.TAKE_OVER"
    }
}
