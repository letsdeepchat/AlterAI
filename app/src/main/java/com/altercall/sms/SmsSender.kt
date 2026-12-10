package com.altercall.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.util.Log
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.SmsRepository

/**
 * Outgoing SMS through the platform SmsManager. As the default SMS app the system does NOT write
 * our sent messages to Telephony.Sms; we keep them only in the encrypted store.
 *
 * SEND_SMS is granted by ROLE_SMS — it is never requested at runtime. If the role is lost, sends
 * fail with SecurityException and the message is marked FAILED (tap to retry in the thread).
 */
class SmsSender(
    private val context: Context,
    private val repo: SmsRepository,
    private val contacts: ContactsLookup,
    private val notifications: SmsNotifications,
) {
    suspend fun send(address: String, body: String, subId: Int = -1): Long {
        val id = repo.insert(SmsMessageEntity(
            threadKey = repo.threadKey(address), address = address.trim(), body = body, box = SmsBox.OUTBOX,
            timestamp = System.currentTimeMillis(), read = true, subId = subId,
        ))
        dispatch(id)
        return id
    }

    suspend fun schedule(address: String, body: String, at: Long, subId: Int = -1): Long {
        val id = repo.insert(SmsMessageEntity(
            threadKey = repo.threadKey(address), address = address.trim(), body = body, box = SmsBox.SCHEDULED,
            timestamp = at, read = true, subId = subId,
        ))
        ScheduledSmsWorker.enqueue(context, id, at)
        return id
    }

    suspend fun cancelScheduled(id: Long) {
        ScheduledSmsWorker.cancel(context, id)
        repo.delete(id)
    }

    /** Scheduled → now, or retry of a FAILED message. */
    suspend fun sendNow(id: Long) {
        ScheduledSmsWorker.cancel(context, id)
        repo.setBox(id, SmsBox.OUTBOX)
        dispatch(id)
    }

    /** Called by ScheduledSmsWorker at the due time. False if the message no longer exists / isn't scheduled. */
    suspend fun fireScheduled(id: Long): Boolean {
        val m = repo.get(id) ?: return false
        if (m.box != SmsBox.SCHEDULED) return false
        repo.setBox(id, SmsBox.OUTBOX)
        dispatch(id)
        return true
    }

    private suspend fun dispatch(id: Long) {
        val m = repo.get(id) ?: return
        try {
            val sms = manager(m.subId)
            val parts = sms.divideMessage(m.body)
            val sent = ArrayList<PendingIntent>(parts.size)
            val delivered = ArrayList<PendingIntent>(parts.size)
            parts.indices.forEach { p ->
                sent += statusPI(SmsStatusReceiver.ACTION_SENT, id, p, parts.size)
                delivered += statusPI(SmsStatusReceiver.ACTION_DELIVERED, id, p, parts.size)
            }
            if (parts.size == 1) sms.sendTextMessage(m.address, null, parts[0], sent[0], delivered[0])
            else sms.sendMultipartTextMessage(m.address, null, parts, sent, delivered)
        } catch (t: Throwable) {
            Log.w(TAG, "send failed", t)
            repo.setBox(id, SmsBox.FAILED, error = if (t is SecurityException) ERROR_NOT_DEFAULT_APP else ERROR_GENERIC)
            notifications.sendFailed(m.threadKey, contacts.match(m.address)?.displayName ?: m.address)
        }
    }

    /** SENT/DELIVERED callbacks. Multipart: any failed part fails the message; the last part's OK marks it sent. */
    suspend fun onStatus(action: String, id: Long, part: Int, parts: Int, resultCode: Int, errorCode: Int, pdu: ByteArray?, format: String?) {
        val m = repo.get(id) ?: return
        when (action) {
            SmsStatusReceiver.ACTION_SENT -> when {
                resultCode != Activity.RESULT_OK -> {
                    repo.setBox(id, SmsBox.FAILED, at = m.timestamp, error = errorCode.takeIf { it != 0 } ?: resultCode)
                    notifications.sendFailed(m.threadKey, contacts.match(m.address)?.displayName ?: m.address)
                }
                part == parts - 1 && m.box != SmsBox.FAILED -> repo.setBox(id, SmsBox.SENT, at = System.currentTimeMillis())
            }
            SmsStatusReceiver.ACTION_DELIVERED -> {
                val status = pdu?.let { runCatching { SmsMessage.createFromPdu(it, format).status }.getOrNull() }
                // TP-Status 0x00..0x1F = delivered; 0x20.. = still trying; 0x40.. = permanent failure.
                if (part == parts - 1 && (status == null || status < 0x20)) repo.setDelivered(id)
            }
        }
    }

    private fun manager(subId: Int): SmsManager =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subId >= 0) base.createForSubscriptionId(subId) else base
        } else {
            // createForSubscriptionId is API 31+; on Android 10/11 use the (now deprecated) static factories.
            @Suppress("DEPRECATION")
            if (subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId) else SmsManager.getDefault()
        }

    private fun statusPI(action: String, id: Long, part: Int, parts: Int): PendingIntent {
        val i = Intent(context, SmsStatusReceiver::class.java).setAction(action)
            .setData(Uri.parse("altercall://sms/$action/$id/$part")) // unique per message+part
            .putExtra(SmsStatusReceiver.EXTRA_ID, id)
            .putExtra(SmsStatusReceiver.EXTRA_PART, part)
            .putExtra(SmsStatusReceiver.EXTRA_PARTS, parts)
        // Mutable: the platform fills in "errorCode" / "pdu" / "format" extras.
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    }

    companion object {
        private const val TAG = "SmsSender"
        const val ERROR_NOT_DEFAULT_APP = -100
        const val ERROR_GENERIC = -1
    }
}
