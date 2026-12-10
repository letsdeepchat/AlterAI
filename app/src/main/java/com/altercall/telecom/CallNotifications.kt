package com.altercall.telecom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Build
import com.altercall.R
import com.altercall.presentation.MainActivity
import com.altercall.presentation.call.InCallActivity

/** Notification channels + Notification.CallStyle builders (API 31+, graceful fallback below). */
class CallNotifications(private val context: Context) {

    private val nm = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_SCREENING, context.getString(R.string.channel_screening), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_screening_desc)
                setSound(null, null); enableVibration(false); setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(CH_INCOMING, context.getString(R.string.channel_incoming), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.channel_incoming_desc)
                setSound(null, null)          // Ringer plays the ringtone itself
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
            NotificationChannel(CH_SUMMARY, context.getString(R.string.channel_blocked), NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
            },
        ))
    }

    /** Silent "AI is talking to an unknown caller" notification shown while screening (Mode B). */
    fun screening(callerLabel: String, statusLine: String, callKey: Long): Notification {
        val content = activityPI(0, Intent(context, InCallActivity::class.java))
        val takeOver = actionPI(CallActionReceiver.ACTION_TAKE_OVER, 1, callKey)
        val hangUp = actionPI(CallActionReceiver.ACTION_HANG_UP, 2, callKey)
        val b = Notification.Builder(context, CH_SCREENING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("AI screening $callerLabel")
            .setContentText(statusLine)
            .setContentIntent(content)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setOnlyAlertOnce(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setStyle(Notification.CallStyle.forScreeningCall(person(callerLabel), hangUp, takeOver))
        } else {
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_take_over), takeOver).build())
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_hang_up), hangUp).build())
        }
        return b.build()
    }

    /** Full-screen incoming / escalated call. setFullScreenIntent launches InCallActivity over the lock screen. */
    fun incoming(callerLabel: String, subtitle: String, escalated: Boolean, callKey: Long): Notification {
        val fullScreen = activityPI(3, Intent(context, InCallActivity::class.java))
        val answer = actionPI(if (escalated) CallActionReceiver.ACTION_TAKE_OVER else CallActionReceiver.ACTION_ANSWER, 4, callKey)
        val decline = actionPI(if (escalated) CallActionReceiver.ACTION_HANG_UP else CallActionReceiver.ACTION_DECLINE, 5, callKey)
        val b = Notification.Builder(context, CH_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(callerLabel)
            .setContentText(subtitle)
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setOngoing(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            b.setStyle(Notification.CallStyle.forIncomingCall(person(callerLabel), decline, answer))
        } else {
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_answer), answer).build())
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_decline), decline).build())
        }
        return b.build()
    }

    fun ongoing(callerLabel: String, callKey: Long): Notification {
        val content = activityPI(6, Intent(context, InCallActivity::class.java))
        val hangUp = actionPI(CallActionReceiver.ACTION_HANG_UP, 7, callKey)
        val b = Notification.Builder(context, CH_SCREENING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(callerLabel)
            .setContentIntent(content)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setStyle(Notification.CallStyle.forOngoingCall(person(callerLabel), hangUp))
        return b.build()
    }

    /** Mode A only: we silenced the ringer; tell the user discreetly (they can still answer from the system UI). */
    fun postSilencedScreening(recordId: Long, e: ScreeningCoordinator.Evaluated) {
        val label = e.contactName ?: e.signals.e164 ?: "Hidden number"
        val n = Notification.Builder(context, CH_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Silenced suspicious call: $label")
            .setContentText("${(e.verdict.score * 100).toInt()}% risk · ${e.verdict.topReason}")
            .setContentIntent(activityPI(8, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_CALL_ID, recordId)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        nm.notify(recordId.toInt() + 1000, n)
    }

    fun notify(id: Int, n: Notification) = nm.notify(id, n)
    fun cancel(id: Int) = nm.cancel(id)

    private fun person(name: String) = Person.Builder().setName(name).setImportant(true).build()

    private fun activityPI(rc: Int, intent: Intent) = PendingIntent.getActivity(
        context, rc, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The call key is in the data URI too, so each call's buttons are distinct PendingIntents. */
    private fun actionPI(action: String, rc: Int, callKey: Long) = PendingIntent.getBroadcast(
        context, rc,
        Intent(context, CallActionReceiver::class.java).setAction(action)
            .setData(android.net.Uri.parse("callion://call/$callKey"))
            .putExtra(CallActionReceiver.EXTRA_CALL_KEY, callKey),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val CH_SCREENING = "screening"
        const val CH_INCOMING = "incoming"
        const val CH_SUMMARY = "summary"
        const val ID_CALL = 42
    }
}
