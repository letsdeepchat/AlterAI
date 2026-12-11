package com.altercall.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.SmsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/** Daily auto-purge of call records + transcripts (FK cascade) older than the retention window. */
@HiltWorker
class TranscriptPurgeWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: SettingsRepository,
    private val calls: CallLogRepository,
    private val sms: SmsRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = runCatching {
        val days = settings.current().retentionDays
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days.toLong())
        calls.purgeOlderThan(cutoff)
        sms.purgeSpamOlderThan(cutoff) // filtered spam texts follow the same retention; real conversations are kept
        sms.purgeTrash() // Messages › Recently deleted: gone for good after ${SmsRepository.TRASH_DAYS} days
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        private const val NAME = "transcript_purge"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<TranscriptPurgeWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
