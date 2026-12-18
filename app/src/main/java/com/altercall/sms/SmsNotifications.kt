package com.altercall.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.altercall.R
import com.altercall.ai.sms.SmsLabel
import com.altercall.data.local.SmsBox
import com.altercall.data.local.SmsMessageEntity
import com.altercall.presentation.MainActivity

/**
 * Message notifications. Content is VISIBILITY_PRIVATE on every channel (lock screen shows
 * "New message" only), and bank/OTP ("transactional") texts never show their body publicly.
 * Spam is filed silently: one low-priority summary, no sound, no heads-up.
 */
class SmsNotifications(private val context: Context) {
    private val nm = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_MESSAGES, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_messages_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(CH_SPAM, context.getString(R.string.channel_spam_messages), NotificationManager.IMPORTANCE_MIN).apply {
                description = context.getString(R.string.channel_spam_messages_desc)
                setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            },
            NotificationChannel(CH_SEND_STATUS, context.getString(R.string.channel_send_status), NotificationManager.IMPORTANCE_DEFAULT).apply {
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(CH_REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_reminders_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        ))
    }

    /**
     * 1.1.0 morning reminder: one notification listing bills due soon and texts waiting for a reply. Private on the lock
     * screen ("Reminders" only). Tapping opens Messages, where the same items sit in "Needs you".
     */
    fun reminders(nudges: List<com.altercall.ai.inbox.Nudge>) {
        if (!nm.areNotificationsEnabled()) return
        if (nudges.isEmpty()) { nm.cancel(TAG_REMINDERS, 1); return }
        val title = if (nudges.size == 1) nudges[0].title else "${nudges.size} things need you today"
        // One item: its detail ("From HDFC Bank") under the title. Several: one line each.
        val style: Notification.Style = if (nudges.size == 1) Notification.BigTextStyle().bigText(nudges[0].detail)
        else Notification.InboxStyle().setBigContentTitle(title).also { st -> nudges.take(5).forEach { st.addLine(it.title) } }
        val publicVersion = Notification.Builder(context, CH_REMINDERS).setSmallIcon(R.drawable.ic_stat_message).setContentTitle("Reminders").build()
        val n = Notification.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(if (nudges.size == 1) nudges[0].detail else nudges.joinToString(" · ") { it.title })
            .setStyle(style)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openThreadPI(if (nudges.size == 1) nudges[0].threadKey else null))
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setColor(0xFFF59E0B.toInt())
            .build()
        runCatching { nm.notify(TAG_REMINDERS, 1, n) }
    }

    /** Conversation notification with inline reply + mark-read. [recent] is newest-first. */
    fun showThread(threadKey: String, title: String, recent: List<SmsMessageEntity>) {
        if (!nm.areNotificationsEnabled()) return
        val me = Person.Builder().setName("You").build()
        val them = Person.Builder().setName(title).setKey(threadKey).build()
        val style = Notification.MessagingStyle(me).setConversationTitle(null)
        recent.asReversed().forEach { m ->
            // A code that arrived during a call with an unknown number stays hidden here too (1.0.9 Scam Guard).
            val text = if (m.guarded) com.altercall.ai.guard.OtpGuard.mask(m.body) + "  🛡 hidden by Scam Guard" else m.body
            style.addMessage(text, m.timestamp, if (m.box == SmsBox.SENT || m.box == SmsBox.OUTBOX) null else them)
        }
        val newest = recent.firstOrNull()
        val sensitive = newest?.label == SmsLabel.TRANSACTIONAL
        val publicVersion = Notification.Builder(context, CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(if (sensitive) "New secure message" else "New message")
            .build()

        val reply = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_stat_message), "Reply",
            actionPI(SmsActionReceiver.ACTION_REPLY, threadKey, mutable = true),
        ).addRemoteInput(RemoteInput.Builder(SmsActionReceiver.KEY_REPLY).setLabel("Reply").build())
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .setAllowGeneratedReplies(false) // smart replies would need on-device models we don't ship
            .build()
        val markRead = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_stat_message), "Mark read",
            actionPI(SmsActionReceiver.ACTION_MARK_READ, threadKey, mutable = false),
        ).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build()

        val n = Notification.Builder(context, CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setStyle(style)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setShortcutId(null)
            .setContentIntent(openThreadPI(threadKey))
            .setDeleteIntent(null)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setColor(0xFF10B981.toInt())
            .addAction(reply)
            .addAction(markRead)
            .build()
        runCatching { nm.notify(TAG_THREAD, threadKey.hashCode(), n) }
    }

    /**
     * A text from one of the secret vault's private contacts (1.4.0): no sender, no text, no reply action, and it
     * opens Callion's start screen, not the conversation. The message itself is readable only inside the vault.
     */
    fun privateMessage() {
        if (!nm.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(context, CH_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(context.getString(R.string.sms_private_title))
            .setContentText(context.getString(R.string.sms_private_body))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setColor(0xFF10B981.toInt())
            .build()
        runCatching { nm.notify(TAG_PRIVATE, 1, n) }
    }

    /** One silent summary for everything the shield filed as spam. */
    fun spamFiled(countToday: Int, lastSender: String) {
        if (!nm.areNotificationsEnabled()) return
        val n = Notification.Builder(context, CH_SPAM)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Spam text filtered")
            .setContentText(if (countToday <= 1) "From $lastSender · moved to Messages › Spam" else "$countToday spam texts filtered today")
            .setContentIntent(openThreadPI(null))
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .build()
        runCatching { nm.notify(TAG_SPAM, 1, n) }
    }

    fun sendFailed(threadKey: String, title: String) {
        val n = Notification.Builder(context, CH_SEND_STATUS)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle("Message not sent")
            .setContentText("To $title · tap to retry")
            .setContentIntent(openThreadPI(threadKey))
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        runCatching { nm.notify(TAG_FAILED, threadKey.hashCode(), n) }
    }

    fun cancelThread(threadKey: String) = nm.cancel(TAG_THREAD, threadKey.hashCode())
    fun cancelAllThreads() = nm.activeNotifications.filter { it.tag == TAG_THREAD }.forEach { nm.cancel(it.tag, it.id) }

    private fun openThreadPI(threadKey: String?): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_MESSAGES)
            .setData(Uri.parse("altercall://thread/" + Uri.encode(threadKey ?: "")))
            .putExtra(MainActivity.EXTRA_THREAD_KEY, threadKey)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionPI(action: String, threadKey: String, mutable: Boolean): PendingIntent {
        val i = Intent(context, SmsActionReceiver::class.java).setAction(action)
            .setData(Uri.parse("altercall://thread/" + Uri.encode(threadKey)))
            .putExtra(SmsActionReceiver.EXTRA_THREAD_KEY, threadKey)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, 0, i, flags)
    }

    companion object {
        const val CH_MESSAGES = "messages"
        const val CH_SPAM = "spam_messages"
        const val CH_SEND_STATUS = "send_status"
        const val CH_REMINDERS = "reminders"
        private const val TAG_THREAD = "sms_thread"
        private const val TAG_SPAM = "sms_spam"
        private const val TAG_PRIVATE = "sms_private"
        private const val TAG_FAILED = "sms_failed"
        private const val TAG_REMINDERS = "sms_reminders"
    }
}
