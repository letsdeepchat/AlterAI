package com.altercall.telecom

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.altercall.presentation.viewmodel.InCallViewModel
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The stuck Answer / Decline / End bug: a call notification or in-call screen that outlives its
 * call must clear itself the moment the user touches it, and the in-call screen must see "gone"
 * from CallManager's state alone (no transient DISCONNECTED needed).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StaleCallCleanupTest {

    private lateinit var context: Context
    private lateinit var nm: NotificationManager

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("t", "t", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun post(id: Int) = nm.notify(id, Notification.Builder(context, "t").setSmallIcon(android.R.drawable.sym_call_incoming)
        .setContentTitle("Incoming call").setOngoing(true).build())

    private fun shown() = shadowOf(nm).activeNotifications.map { it.id }.toSet()

    @Test fun `tapping Decline on a call that already ended clears the notification and resets state`() {
        val calls = CallManager()
        calls.publish(CallUi("Rahul", "+919812345678", CallUiState.RINGING)) // UI state left behind
        post(CallNotifications.ID_CALL)
        post(ScreeningForegroundService.NOTIFICATION_ID)
        assertThat(shown()).containsExactly(CallNotifications.ID_CALL, ScreeningForegroundService.NOTIFICATION_ID)

        val handled = CallActionReceiver.handle(context, calls, CallActionReceiver.ACTION_DECLINE, key = 7L)

        assertThat(handled).isFalse()
        assertThat(shown()).isEmpty()
        assertThat(calls.call.value).isNull()
        assertThat(calls.live.value).isNull()
    }

    @Test fun `every button on a dead notification clears it, with or without a call key`() {
        for (action in listOf(CallActionReceiver.ACTION_ANSWER, CallActionReceiver.ACTION_DECLINE,
                CallActionReceiver.ACTION_HANG_UP, CallActionReceiver.ACTION_TAKE_OVER)) {
            for (key in listOf(-1L, 3L)) {
                val calls = CallManager().apply { publish(CallUi("x", null, CallUiState.ACTIVE)) }
                post(CallNotifications.ID_CALL)
                CallActionReceiver.handle(context, calls, action, key)
                assertThat(shown()).isEmpty()
                assertThat(calls.call.value).isNull()
            }
        }
    }

    @Test fun `in-call screen sees the call as gone from state alone`() = runBlocking {
        val calls = CallManager()
        val store = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
            java.io.File(context.cacheDir, "incall-test-${System.nanoTime()}.preferences_pb")
        }
        val vm = InCallViewModel(calls, com.altercall.data.prefs.SettingsRepository(store)) { error("More menu isn't used here") }
        assertThat(vm.callGone.first()).isTrue()          // opened with no call at all
        assertThat(vm.noLiveCall()).isTrue()
        calls.publish(CallUi("Rahul", null, CallUiState.RINGING))
        assertThat(vm.callGone.first()).isFalse()
        calls.publish(CallUi("Rahul", null, CallUiState.DISCONNECTED))
        assertThat(vm.callGone.first()).isTrue()
        calls.publish(CallUi("Rahul", null, CallUiState.ACTIVE))
        calls.publish(null)                               // removed without a DISCONNECTED in between
        assertThat(vm.callGone.first()).isTrue()
    }
}
