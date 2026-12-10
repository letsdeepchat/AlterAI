package com.altercall.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import kotlinx.coroutines.launch

/**
 * "Respond via message" (quick SMS reply from the incoming-call screen). Required for ROLE_SMS.
 * Guarded by SEND_RESPOND_VIA_MESSAGE, so only the system phone/Telecom can start it.
 */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) { stopSelf(startId); return START_NOT_STICKY }
        val recipients = intent.data?.schemeSpecificPart?.substringBefore('?')
            ?.split(';', ',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val text = (intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra("sms_body"))?.trim()
        if (recipients.isEmpty() || text.isNullOrEmpty()) { stopSelf(startId); return START_NOT_STICKY }
        val deps = smsDeps()
        deps.scope().launch {
            try { recipients.forEach { deps.sender().send(it, text) } } finally { stopSelf(startId) }
        }
        return START_NOT_STICKY
    }
}
