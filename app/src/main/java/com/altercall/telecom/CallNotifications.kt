package com.altercall.telecom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.ChecksSdkIntAtLeast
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
            NotificationChannel(CH_COPILOT, context.getString(R.string.channel_copilot), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_copilot_desc)
                setSound(null, null); enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(CH_VOICE_NOTE, context.getString(R.string.channel_voice_note), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_voice_note_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            },
        ))
    }

    /**
     * "Voice note from Ravi · 0:18". Opens the call in the history with its player; Call back opens the keypad with the
     * number. Posted as soon as the note is saved, and once more, silently, with its [text]: not if the user has already
     * opened or dismissed it.
     */
    fun postVoiceNote(recordId: Long, caller: String?, length: String, text: String?, number: String?) {
        val id = VOICE_NOTE_ID_BASE + (recordId % 10_000).toInt()
        if (text != null && runCatching { nm.activeNotifications.none { it.id == id } }.getOrDefault(false)) return
        val body = text ?: context.getString(R.string.voice_note_tap)
        val b = Notification.Builder(context, CH_VOICE_NOTE)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(context.getString(R.string.voice_note_from, callerName(caller), length))
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(activityPI(10 + (recordId % 1000).toInt() * 16, Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_CALL).putExtra(MainActivity.EXTRA_CALL_ID, recordId)))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_MISSED_CALL)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (!number.isNullOrBlank()) b.addAction(Notification.Action.Builder(null, context.getString(R.string.voice_note_call_back),
            activityPI(11 + (recordId % 1000).toInt() * 16, Intent(Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", number, null))
                .setPackage(context.packageName))).build())
        runCatching { nm.notify(id, b.build()) }
    }

    /** Copilot: "Call summary · Ravi" after a call you took notes on or that the AI talked to. Opens that call in the history. */
    fun postCallSummary(recordId: Long, title: String, text: String, expanded: String) {
        val n = Notification.Builder(context, CH_COPILOT)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(expanded))
            .setContentIntent(activityPI(9 + (recordId % 1000).toInt() * 16, Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_CALL).putExtra(MainActivity.EXTRA_CALL_ID, recordId)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        runCatching { nm.notify(COPILOT_ID_BASE + (recordId % 10_000).toInt(), n) }
    }

    /** Silent "AI is talking to an unknown caller" notification shown while screening (Mode B). */
    fun screening(callerLabel: String, statusLine: String, callKey: Long): Notification {
        val name = callerName(callerLabel)
        val content = activityPI(0, Intent(context, InCallActivity::class.java))
        val takeOver = actionPI(CallActionReceiver.ACTION_TAKE_OVER, 1, callKey)
        val hangUp = actionPI(CallActionReceiver.ACTION_HANG_UP, 2, callKey)
        val b = Notification.Builder(context, CH_SCREENING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("AI screening $name")
            .setContentText(statusLine)
            .setContentIntent(content)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setOnlyAlertOnce(true)
        if (!callStyle(b) { Notification.CallStyle.forScreeningCall(person(name), hangUp, takeOver) }) {
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_take_over), takeOver).build())
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_hang_up), hangUp).build())
        }
        return b.build()
    }

    /** Full-screen incoming / escalated call. setFullScreenIntent launches InCallActivity over the lock screen. */
    fun incoming(callerLabel: String, subtitle: String, escalated: Boolean, callKey: Long): Notification {
        val name = callerName(callerLabel)
        val fullScreen = activityPI(3, Intent(context, InCallActivity::class.java))
        // Answer opens the in-call screen and answers from there (a broadcast can't open an activity
        // on Android 12+, so answering from the shade used to leave the user with no call screen).
        val answer = answerPI(if (escalated) CallActionReceiver.ACTION_TAKE_OVER else CallActionReceiver.ACTION_ANSWER, 4, callKey)
        val decline = actionPI(if (escalated) CallActionReceiver.ACTION_HANG_UP else CallActionReceiver.ACTION_DECLINE, 5, callKey)
        val b = Notification.Builder(context, CH_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(name)
            .setContentText(subtitle)
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(fullScreen, true)
            .setContentIntent(fullScreen)
            .setOngoing(true)
        if (!callStyle(b) { Notification.CallStyle.forIncomingCall(person(name), decline, answer) }) {
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_answer), answer).build())
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_decline), decline).build())
        }
        return b.build()
    }

    fun ongoing(callerLabel: String, callKey: Long): Notification {
        val name = callerName(callerLabel)
        val content = activityPI(6, Intent(context, InCallActivity::class.java))
        val hangUp = actionPI(CallActionReceiver.ACTION_HANG_UP, 7, callKey)
        val b = Notification.Builder(context, CH_SCREENING)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(name)
            .setContentIntent(content)
            // Android 12+ refuses a CallStyle notification that is neither a foreground service's nor
            // carries a full-screen intent, and the refusal is an exception thrown into the caller.
            // Before 1.0.4 that crashed Callion on every answered or outgoing call, leaving the
            // "Incoming call" notification with Answer / Decline behind. This channel is low
            // importance, so the full-screen intent never pops up; it only makes the post legal.
            .setFullScreenIntent(content, false)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
        if (!callStyle(b) { Notification.CallStyle.forOngoingCall(person(name), hangUp) }) {
            b.addAction(Notification.Action.Builder(null, context.getString(R.string.action_hang_up), hangUp).build())
        }
        return b.build()
    }

    /** Mode A only: we silenced the ringer; tell the user discreetly (they can still answer from the system UI). */
    fun postSilencedScreening(recordId: Long, e: ScreeningCoordinator.Evaluated) {
        val label = e.contactName ?: e.signals.e164 ?: "Hidden number"
        val n = Notification.Builder(context, CH_SUMMARY)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Silenced suspicious call: $label")
            .setContentText("${(e.verdict.score * 100).toInt()}% risk · ${e.verdict.topReason}")
            .setContentIntent(activityPI(8, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_CALL).putExtra(MainActivity.EXTRA_CALL_ID, recordId)))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .build()
        nm.notify(recordId.toInt() + 1000, n)
    }

    /**
     * Posts [n]; if the system refuses it (it throws instead of returning), posts the same content
     * without CallStyle, so a notification rule can never take the in-call service down again.
     */
    fun notify(id: Int, n: Notification) {
        try {
            nm.notify(id, n)
        } catch (e: RuntimeException) {
            Log.w(TAG, "notification $id refused, posting it without CallStyle: ${e.message}")
            runCatching { nm.notify(id, withoutCallStyle(n)) }.onFailure { nm.cancel(id) }
        }
    }

    fun cancel(id: Int) = nm.cancel(id)

    /** Same channel, text and intents with plain action buttons in place of the CallStyle ones. */
    @Suppress("DEPRECATION")
    internal fun withoutCallStyle(n: Notification): Notification {
        val x = n.extras
        val b = Notification.Builder(context, n.channelId)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(x.getCharSequence(Notification.EXTRA_TITLE))
            .setContentText(x.getCharSequence(Notification.EXTRA_TEXT))
            .setContentIntent(n.contentIntent)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_CALL)
            .setOnlyAlertOnce(true)
        n.fullScreenIntent?.let { b.setFullScreenIntent(it, true) }
        val added = mutableSetOf<PendingIntent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (x.getCharSequence(Notification.EXTRA_TITLE) == null) {
                b.setContentTitle(x.getParcelable<Person>(Notification.EXTRA_CALL_PERSON)?.name)
            }
            listOf(
                Notification.EXTRA_DECLINE_INTENT to R.string.action_decline,
                Notification.EXTRA_HANG_UP_INTENT to R.string.action_hang_up,
                Notification.EXTRA_ANSWER_INTENT to R.string.action_answer,
            ).forEach { (key, label) ->
                x.getParcelable<PendingIntent>(key)?.takeIf { added.add(it) }
                    ?.let { b.addAction(Notification.Action.Builder(null, context.getString(label), it).build()) }
            }
        }
        // CallStyle also lists its buttons in actions; keep any other action once.
        n.actions?.forEach { a -> if (a.actionIntent == null || added.add(a.actionIntent)) b.addAction(a) }
        return b.build()
    }

    private fun person(name: String) = Person.Builder().setName(name).setImportant(true).build()

    /**
     * Applies a CallStyle on Android 12+. Building one throws when Android dislikes an argument (1.0.6 crashed on an
     * empty caller name), so a refusal falls back to plain buttons instead of taking the in-call service down.
     * Returns false when the caller should add plain buttons. [style] only runs on API 31+, which the annotation tells lint.
     */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S, lambda = 1)
    private inline fun callStyle(b: Notification.Builder, style: () -> Notification.Style): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return try {
            b.setStyle(style()); true
        } catch (e: RuntimeException) {
            Log.w(TAG, "CallStyle refused, using plain buttons: ${e.message}"); false
        }
    }

    private fun activityPI(rc: Int, intent: Intent) = PendingIntent.getActivity(
        context, rc, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Answer / Take over: opens InCallActivity, which acts on the call [callKey] and shows it. */
    private fun answerPI(action: String, rc: Int, callKey: Long) = PendingIntent.getActivity(
        context, rc,
        Intent(context, InCallActivity::class.java).setAction(action)
            .setData(android.net.Uri.parse("callion://call/$callKey"))
            .putExtra(CallActionReceiver.EXTRA_CALL_KEY, callKey)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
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
        const val CH_COPILOT = "copilot"
        const val COPILOT_ID_BASE = 20_000
        const val CH_VOICE_NOTE = "voice_notes"
        const val VOICE_NOTE_ID_BASE = 40_000
        const val ID_CALL = 42
        private const val TAG = "CallNotifications"
        const val UNKNOWN_CALLER = "Unknown caller"

        /** What a call notification calls the other party: never blank, because CallStyle refuses a nameless Person. */
        fun callerName(label: String?): String = label?.trim().orEmpty().ifEmpty { UNKNOWN_CALLER }
    }
}
