package com.altercall

import android.app.Application
import com.altercall.diagnostics.CrashLog
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.altercall.ai.LiteRtSpamModel
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.work.TranscriptPurgeWorker
import com.altercall.di.ApplicationScope
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.VoiceCatalog
import com.altercall.data.prefs.SettingsRepository
import com.altercall.sms.SmsNotifications
import com.altercall.telecom.CallManager
import com.altercall.telecom.CallNotifications
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class AlterCallApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var notifications: CallNotifications
    @Inject lateinit var db: DatabaseHolder
    @Inject lateinit var model: LiteRtSpamModel
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope
    @Inject lateinit var neuralTts: NeuralTtsEngine
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var callManager: CallManager
    @Inject lateinit var smsNotifications: SmsNotifications

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        CrashLog.install(this) // first, so a crash during Hilt/DB start-up is captured too (local file only)
        super.onCreate()
        notifications.createChannels()
        smsNotifications.createChannels()
        TranscriptPurgeWorker.schedule(this)
        // Warm the encrypted DB + model off the main thread so the first screened call
        // doesn't pay the Keystore unwrap / mmap cost inside Telecom's 5 s window.
        appScope.launch {
            runCatching { db.db() }
            model.load()
            // Load the neural voice off the main thread (Dispatchers.Default/IO via appScope).
            neuralTts.prewarm(VoiceCatalog.byId(settings.current().voiceId).family)
        }
    }

    /** Kokoro holds ~150–250 MB native memory: give it back when backgrounded and no call is active. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND && callManager.call.value == null) neuralTts.release()
    }
}
