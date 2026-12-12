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
import com.altercall.ai.sms.SmsSpamClassifier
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
    @Inject lateinit var smsIngest: com.altercall.sms.SmsIngest
    @Inject lateinit var smsNotifications: SmsNotifications

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        CrashLog.install(this) // first, so a crash during Hilt/DB start-up is captured too (local file only)
        super.onCreate()
        CrashLog.breadcrumb("Application.onCreate: injected")
        runCatching { notifications.createChannels() }
        runCatching { smsNotifications.createChannels() }
        // A call notification left by a process that died mid-call would otherwise stay in the shade.
        runCatching { com.altercall.telecom.CallCleanup.sweepIfNoCall(this, callManager) }
        runCatching { TranscriptPurgeWorker.schedule(this) }
        runCatching { com.altercall.data.work.ReminderWorker.schedule(this) } // 1.1.0; the worker itself honours the Reminders switch
        CrashLog.breadcrumb("Application.onCreate: done")
        // Warm the encrypted DB + model off the main thread so the first screened call
        // doesn't pay the Keystore unwrap / mmap cost inside Telecom's 5 s window.
        // Each step is independent: a failure in one is logged and the next still runs.
        appScope.launch {
            runCatching { db.db() }.onFailure { CrashLog.breadcrumb("warm-up: database failed: ${it.javaClass.simpleName}") }
            runCatching { model.load() }
            // Load the neural voice off the main thread (Dispatchers.Default/IO via appScope).
            // Native failures are handled inside: NativeGuard skips a tier that crashed before.
            runCatching { neuralTts.prewarm(VoiceCatalog.byId(settings.current().voiceId).family) }
                .onFailure { CrashLog.breadcrumb("warm-up: voice failed: ${it.javaClass.simpleName}") }
            // New spam rules: re-sort messages stored before this version (once).
            runCatching {
                val prefs = getSharedPreferences("sms_classifier", MODE_PRIVATE)
                if (prefs.getInt("version", 0) < SmsSpamClassifier.VERSION) {
                    val n = smsIngest.reclassifyAll()
                    prefs.edit().putInt("version", SmsSpamClassifier.VERSION).apply()
                    CrashLog.breadcrumb("warm-up: re-sorted SMS with spam rules v${SmsSpamClassifier.VERSION} ($n moved)")
                }
            }.onFailure { CrashLog.breadcrumb("warm-up: SMS re-sort failed: ${it.javaClass.simpleName}") }
        }
    }

    /** Kokoro holds ~150–250 MB native memory: give it back when backgrounded and no call is active. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND && callManager.call.value == null) neuralTts.release()
    }
}
