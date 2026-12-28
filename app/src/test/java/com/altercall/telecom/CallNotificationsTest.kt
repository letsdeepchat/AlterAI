package com.altercall.telecom

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.altercall.presentation.call.InCallActivity
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Android 12+ throws IllegalArgumentException for a CallStyle notification that is neither a
 * foreground service's nor carries a full-screen intent. Before 1.0.4 the "ongoing call"
 * notification had neither, so answering or placing a call crashed Callion and left the
 * "Incoming call" notification with Answer / Decline stuck in the shade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CallNotificationsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val notifications = CallNotifications(context).also { it.createChannels() }

    private fun Notification.isCallStyle() = extras.getString(Notification.EXTRA_TEMPLATE) == Notification.CallStyle::class.java.name

    @Suppress("DEPRECATION")
    private fun Notification.pi(key: String) = extras.getParcelable<PendingIntent>(key)

    @Test fun `every CallStyle notification posted with notify() carries a full-screen intent`() {
        val posted = mapOf(
            "ongoing" to notifications.ongoing("Rahul", 1L),
            "incoming" to notifications.incoming("Rahul", "Incoming call", escalated = false, callKey = 1L),
            "escalated" to notifications.incoming("Rahul", "AI: wants to talk", escalated = true, callKey = 1L),
        )
        for ((name, n) in posted) {
            assertWithMessage(name).that(n.isCallStyle()).isTrue()
            assertWithMessage(name).that(n.fullScreenIntent).isNotNull()
        }
    }

    /**
     * 1.0.6 crashed on an OPPO CPH2495 (Android 15) with "person must have a non-empty a name": calling voicemail
     * places a call whose number is empty, and CallStyle refuses a Person without a name. A blank label must never
     * reach CallStyle, and a refused style must not take the in-call service down.
     */
    @Test fun `a blank caller label still builds every call notification`() {
        for (label in listOf("", "   ")) {
            val built = listOf(
                notifications.ongoing(label, 1L),
                notifications.incoming(label, "Incoming call", escalated = false, callKey = 1L),
                notifications.incoming(label, "AI: wants to talk", escalated = true, callKey = 1L),
                notifications.screening(label, "Callion is talking to this caller", 1L),
            )
            for (n in built) {
                // CallStyle shows the Person's name as the title.
                assertThat(n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()).isEqualTo("Unknown caller")
                assertThat(n.isCallStyle()).isTrue()
            }
        }
    }

    @Test fun `the ongoing call notification is on a low-importance channel, so its full-screen intent never pops up`() {
        val ch = nm.getNotificationChannel(notifications.ongoing("Rahul", 1L).channelId)
        assertThat(ch.importance).isLessThan(NotificationManager.IMPORTANCE_HIGH)
    }

    @Test fun `Answer opens the in-call screen for that call, Decline stays a broadcast`() {
        val n = notifications.incoming("Rahul", "Incoming call", escalated = false, callKey = 7L)
        val answer = shadowOf(n.pi(Notification.EXTRA_ANSWER_INTENT))
        assertThat(answer.isActivityIntent).isTrue()
        assertThat(answer.savedIntent.component?.className).isEqualTo(InCallActivity::class.java.name)
        assertThat(answer.savedIntent.action).isEqualTo(CallActionReceiver.ACTION_ANSWER)
        assertThat(answer.savedIntent.getLongExtra(CallActionReceiver.EXTRA_CALL_KEY, -1)).isEqualTo(7L)

        val decline = shadowOf(n.pi(Notification.EXTRA_DECLINE_INTENT))
        assertThat(decline.isBroadcastIntent).isTrue()
        assertThat(decline.savedIntent.action).isEqualTo(CallActionReceiver.ACTION_DECLINE)

        val takeOver = shadowOf(notifications.incoming("Rahul", "AI", escalated = true, callKey = 7L).pi(Notification.EXTRA_ANSWER_INTENT))
        assertThat(takeOver.isActivityIntent).isTrue()
        assertThat(takeOver.savedIntent.action).isEqualTo(CallActionReceiver.ACTION_TAKE_OVER)
    }

    @Test fun `the fallback without CallStyle keeps the title, intents and buttons`() {
        val n = notifications.incoming("Rahul", "Incoming call", escalated = false, callKey = 7L)
        val plain = notifications.withoutCallStyle(n)
        assertThat(plain.isCallStyle()).isFalse()
        assertThat(plain.extras.getCharSequence(Notification.EXTRA_TITLE).toString()).isEqualTo("Rahul")
        assertThat(plain.actions.map { it.title.toString() }).containsExactly("Decline", "Answer").inOrder()
        assertThat(plain.fullScreenIntent).isNotNull()

        val ongoing = notifications.withoutCallStyle(notifications.ongoing("Rahul", 7L))
        assertThat(ongoing.actions.map { it.title.toString() }).containsExactly("Hang up")
    }

    @Test fun `a voice note notification opens the call and offers to call back`() {
        notifications.postVoiceNote(recordId = 12, caller = "+919811100004", length = "0:18", text = null, number = "+919811100004")
        val n = shadowOf(nm).allNotifications.single()
        assertThat(n.channelId).isEqualTo(CallNotifications.CH_VOICE_NOTE)
        assertThat(n.extras.getString(Notification.EXTRA_TITLE)).contains("0:18")
        assertThat(n.extras.getString(Notification.EXTRA_TEXT)).isEqualTo("Tap to listen and decide how urgent it is.")
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        val open = shadowOf(n.contentIntent).savedIntent
        assertThat(open.action).isEqualTo(com.altercall.presentation.MainActivity.ACTION_OPEN_CALL)
        assertThat(open.getLongExtra(com.altercall.presentation.MainActivity.EXTRA_CALL_ID, -1)).isEqualTo(12)
        // Call back only fills in the keypad: it never places the call by itself.
        val back = shadowOf(n.actions.single().actionIntent).savedIntent
        assertThat(back.action).isEqualTo(android.content.Intent.ACTION_DIAL)
        assertThat(back.data.toString()).isEqualTo("tel:%2B919811100004")
        assertThat(back.`package`).isEqualTo(context.packageName)

        // Its text comes a little later and replaces the line, without another sound.
        notifications.postVoiceNote(recordId = 12, caller = "+919811100004", length = "0:18", text = "Please call, it's urgent", number = "+919811100004")
        val updated = shadowOf(nm).allNotifications.single()
        assertThat(updated.extras.getString(Notification.EXTRA_TEXT)).isEqualTo("Please call, it's urgent")
        assertThat(updated.flags and Notification.FLAG_ONLY_ALERT_ONCE).isNotEqualTo(0)
        // Already opened or swiped away: it doesn't come back.
        nm.cancelAll()
        notifications.postVoiceNote(recordId = 12, caller = "+919811100004", length = "0:18", text = "Please call, it's urgent", number = "+919811100004")
        assertThat(shadowOf(nm).allNotifications).isEmpty()

        notifications.postVoiceNote(recordId = 13, caller = null, length = "0:05", text = null, number = null) // hidden number: nobody to call back
        assertThat(shadowOf(nm).allNotifications.single().actions.orEmpty()).isEmpty()
    }
}
