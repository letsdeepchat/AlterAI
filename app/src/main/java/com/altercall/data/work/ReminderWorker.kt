package com.altercall.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.altercall.data.prefs.SettingsRepository
import com.altercall.inbox.SmartInbox
import com.altercall.sms.SmsNotifications
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 1.1.0: once each morning (around 9 AM), one notification about bills, EMIs and recharges due in the next 3 days and
 * personal texts waiting for a reply. Computed from the encrypted store on the phone; nothing is sent anywhere.
 */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val smart: SmartInbox,
    private val notifications: SmsNotifications,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = runCatching {
        val st = settings.current()
        if (!st.reminders) return@runCatching Result.success()
        // Late runs (phone off or dozing at 9) still fire, but never in the middle of the night.
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour < 7 || hour >= 22) return@runCatching Result.success()
        val nudges = smart.nudgesNow().filter { it.key !in st.dismissedNudges }
        notifications.reminders(nudges)
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        private const val NAME = "morning_reminders"
        const val HOUR = 9

        /** Daily, first run at the next 9 AM. KEEP: the schedule survives app restarts without drifting. */
        fun schedule(context: Context, replace: Boolean = false) {
            val req = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayUntilNext(HOUR, System.currentTimeMillis()), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME, if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP, req,
            )
        }

        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NAME)

        fun delayUntilNext(hour: Int, now: Long): Long {
            val c = Calendar.getInstance().apply {
                timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
            return c.timeInMillis - now
        }
    }
}
