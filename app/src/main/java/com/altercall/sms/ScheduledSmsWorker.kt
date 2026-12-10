package com.altercall.sms

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Scheduled sending via WorkManager (survives reboots, no extra permission). Timing is "inexact":
 * in Doze it can run a few minutes late. Exact timing would need SCHEDULE_EXACT_ALARM, which
 * Play restricts to alarm/calendar apps, so we don't request it. The message body stays in
 * the encrypted DB; the work request only carries the row id.
 */
@HiltWorker
class ScheduledSmsWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val sender: SmsSender,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_ID, -1).takeIf { it > 0 } ?: return Result.failure()
        return runCatching { sender.fireScheduled(id); Result.success() }.getOrElse { Result.retry() }
    }

    companion object {
        private const val KEY_ID = "id"
        private fun name(id: Long) = "sms_scheduled_$id"

        fun enqueue(context: Context, id: Long, at: Long) {
            val delay = (at - System.currentTimeMillis()).coerceAtLeast(0)
            val req = OneTimeWorkRequestBuilder<ScheduledSmsWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_ID to id))
                .addTag("sms_scheduled")
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(id), ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(context: Context, id: Long) { WorkManager.getInstance(context).cancelUniqueWork(name(id)) }
    }
}
