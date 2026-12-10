package com.altercall.telecom

import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.lifecycle.LifecycleService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Foreground service (type phoneCall|microphone) that exists only while the AI is on a call.
 * It raises process priority and makes mic access while-in-use compliant on Android 14+.
 * phoneCall FGS type requires being the default dialer (ROLE_DIALER) — exactly Mode B.
 */
@AndroidEntryPoint
class ScreeningForegroundService : LifecycleService() {

    @Inject lateinit var notifications: CallNotifications

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "unknown caller"
        val n = notifications.screening(label, "CallionAI is answering on your behalf")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIFICATION_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
        return START_NOT_STICKY
    }

    companion object {
        const val NOTIFICATION_ID = 43
        const val EXTRA_LABEL = "label"
    }
}
