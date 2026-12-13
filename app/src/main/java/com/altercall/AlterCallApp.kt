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
    @Inject lateinit var ttsStore: com.altercall.ai.tts.TtsModelStore
    @Inject lateinit var voicePack: com.altercall.ai.tts.VoicePack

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
            // 1.2.0: the neural voice (≈150–250 MB) is no longer loaded here. The call pipeline loads it only for a
            // caller the AI answers and frees it afterwards (see NeuralTtsEngine.loadForCall).
            // Play installs get the voices as a fast-follow pack; if that download failed or was cleared, ask Play again.
            runCatching {
                if (ttsStore.locate(com.altercall.ai.tts.TtsTier.KOKORO) == null && ttsStore.locate(com.altercall.ai.tts.TtsTier.PIPER) == null) {
                    voicePack.requestIfMissing()
                }
            }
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

    /** Kokoro holds ~150–250 MB native memory: if a preview left it loaded, give it back when backgrounded and no call is active. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND && callManager.call.value == null) neuralTts.release()
    }
}
