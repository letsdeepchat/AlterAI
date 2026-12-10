package com.altercall.telecom

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.lifecycle.LifecycleService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Foreground service (type phoneCall|microphone) that exists only while the AI is on a call.
 * It raises process priority and makes mic access while-in-use compliant on Android 14+.
 * phoneCall FGS type requires being the default dialer (ROLE_DIALER) — exactly Mode B.
 *
 * Stopping: [stop] removes the notification with STOP_FOREGROUND_REMOVE right away, so Android 15
 * never keeps an "AI screening" notification pinned after the call. A service started with
 * startForegroundService must still call startForeground before it may stop (stopping it earlier
 * crashes the app), so a stop that arrives first is remembered and honoured right after
 * startForeground in [onStartCommand].
 */
@AndroidEntryPoint
class ScreeningForegroundService : LifecycleService() {

    @Inject lateinit var notifications: CallNotifications

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "unknown caller"
        val key = intent?.getLongExtra(EXTRA_CALL_KEY, -1L) ?: -1L
        val n = notifications.screening(label, "Callion is answering on your behalf", key)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
        foreground = true
        if (!wanted) { Log.i(TAG, "call ended before the service started: stopping now"); stopNow() }
        return START_NOT_STICKY
    }

    private fun stopNow() {
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    override fun onDestroy() {
        if (foreground) stopForeground(Service.STOP_FOREGROUND_REMOVE)
        foreground = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ScreeningFgs"
        const val NOTIFICATION_ID = 43
        const val EXTRA_LABEL = "label"
        const val EXTRA_CALL_KEY = "call_key"

        // Main-thread only (InCallService callbacks, receivers, service lifecycle).
        private var instance: ScreeningForegroundService? = null
        private var wanted = false
        private var foreground = false

        val isRunning: Boolean get() = wanted && instance != null

        fun start(context: Context, label: String, callKey: Long) {
            wanted = true
            val i = Intent(context, ScreeningForegroundService::class.java)
                .putExtra(EXTRA_LABEL, label).putExtra(EXTRA_CALL_KEY, callKey)
            runCatching { context.startForegroundService(i) }.onFailure { wanted = false; Log.w(TAG, "FGS start refused", it) }
        }

        /** Idempotent. Safe before the service has started: it then stops itself right after startForeground. */
        fun stop(context: Context) {
            wanted = false
            val svc = instance
            when {
                svc != null && foreground -> svc.stopNow()
                svc != null -> Unit // created, startForeground pending: onStartCommand stops it
                else -> Unit        // never started, or start pending: onStartCommand stops it
            }
        }
    }
}
