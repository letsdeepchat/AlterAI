package com.altercall.security.vault

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the secret vault is open (1.4.0). Only the exact dialer code unlocks it. It locks again when Callion goes
 * to the background (MainActivity's ON_STOP), when the screen turns off, when the user taps Lock, and when the process
 * dies (the state is in memory only).
 */
class VaultSession(context: Context) {
    private val app = context.applicationContext
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked.asStateFlow()
    @Volatile private var registered = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) lock() }
    }

    fun unlock() {
        _unlocked.value = true
        if (!registered) synchronized(this) {
            if (!registered) {
                // SCREEN_OFF can only be received by a receiver registered at runtime.
                ContextCompat.registerReceiver(app, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
                registered = true
            }
        }
    }

    fun lock() {
        _unlocked.value = false
        if (registered) synchronized(this) {
            if (registered) { runCatching { app.unregisterReceiver(screenOff) }; registered = false }
        }
    }
}
