package com.altercall.sms

import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import com.altercall.ai.sms.MmsNotificationInd
import com.altercall.data.repository.SmsRepository
import com.altercall.di.ApplicationScope
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Field injection doesn't work on BroadcastReceivers from Kotlin (abstract onReceive); use an EntryPoint. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface SmsEntryPoint {
    fun ingest(): SmsIngest
    fun sender(): SmsSender
    fun repo(): SmsRepository
    fun notifications(): SmsNotifications
    fun autoReplier(): com.altercall.inbox.AutoReplier
    @ApplicationScope fun scope(): CoroutineScope
}

internal fun Context.smsDeps() = EntryPointAccessors.fromApplication(applicationContext, SmsEntryPoint::class.java)

/**
 * Runs [block] on the app scope while keeping the receiver alive (goAsync, ≤ 9 s budget).
 * The budget only bounds how long the broadcast is held: the work itself is never cancelled, so a
 * slow first database open (cold start on a busy phone) can't drop an incoming text. Before 1.0.4
 * the work was cancelled at 9 s, and as the default SMS app nothing else would have stored it.
 */
internal fun BroadcastReceiver.goAsyncWork(context: Context, block: suspend () -> Unit) {
    val pending = goAsync()
    val scope = context.smsDeps().scope()
    val work = scope.launch {
        try { block() } catch (t: Throwable) { Log.e("SmsReceivers", "receiver work failed", t) }
    }
    scope.launch {
        if (withTimeoutOrNull(9_000) { work.join() } == null) Log.w("SmsReceivers", "receiver work still running after 9 s; letting it finish")
        pending.finish()
    }
}

/**
 * SMS_DELIVER — delivered ONLY to the default SMS app (guarded by BROADCAST_SMS in the manifest).
 * Multipart messages arrive as several PDUs in one intent; they're concatenated per sender.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val subId = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1)
        val grouped = msgs.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }
        goAsyncWork(context) {
            val ingest = context.smsDeps().ingest()
            grouped.forEach { (address, parts) ->
                val body = parts.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
                val ts = parts.first().timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()
                val id = ingest.onSms(address, body, ts, subId)
                // 1.1.0: "Driving" etc. Only while a rule is on; never for spam, blocked numbers or businesses.
                context.smsDeps().autoReplier().onText(id)
            }
        }
    }
}

/** WAP_PUSH_DELIVER (MMS notification). Required for ROLE_SMS; we record a placeholder (see SmsIngest). */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val ind = MmsNotificationInd.parse(intent.getByteArrayExtra("data")) ?: return
        val subId = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1)
        goAsyncWork(context) { context.smsDeps().ingest().onMmsNotification(ind, subId) }
    }
}

/** Sent / delivered status for messages we send. */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val id = intent.getLongExtra(EXTRA_ID, -1).takeIf { it > 0 } ?: return
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val parts = intent.getIntExtra(EXTRA_PARTS, 1)
        val code = resultCode
        val error = intent.getIntExtra("errorCode", 0)
        val pdu = intent.getByteArrayExtra("pdu")
        val format = intent.getStringExtra("format")
        goAsyncWork(context) { context.smsDeps().sender().onStatus(action, id, part, parts, code, error, pdu, format) }
    }

    companion object {
        const val ACTION_SENT = "com.altercall.sms.SENT"
        const val ACTION_DELIVERED = "com.altercall.sms.DELIVERED"
        const val EXTRA_ID = "id"
        const val EXTRA_PART = "part"
        const val EXTRA_PARTS = "parts"
    }
}

/** Notification actions: inline reply and mark-as-read. */
class SmsActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(EXTRA_THREAD_KEY) ?: return
        val deps = context.smsDeps()
        when (intent.action) {
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                goAsyncWork(context) {
                    val address = deps.repo().latestInbound(key)?.address ?: key
                    deps.sender().send(address, text)
                    deps.repo().markThreadRead(key)
                    deps.notifications().cancelThread(key)
                }
            }
            ACTION_MARK_READ -> goAsyncWork(context) {
                deps.repo().markThreadRead(key)
                deps.notifications().cancelThread(key)
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.altercall.sms.REPLY"
        const val ACTION_MARK_READ = "com.altercall.sms.MARK_READ"
        const val EXTRA_THREAD_KEY = "thread_key"
        const val KEY_REPLY = "reply_text"
    }
}
