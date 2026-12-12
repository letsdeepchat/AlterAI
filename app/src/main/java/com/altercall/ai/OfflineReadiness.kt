package com.altercall.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.data.local.DatabaseHolder
import com.altercall.security.KeySecurityLevel
import com.altercall.security.KeystoreManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

data class ReadinessReport(
    val neural: NeuralTtsEngine.Status,
    val offlineTtsVoice: Boolean,
    val onDeviceStt: Boolean,
    val spamModel: LiteRtSpamModel.Status,
    val databaseEncryptedAndOpen: Boolean,
    val keySecurity: KeySecurityLevel?,
) {
    /** Screening can run (STT is optional thanks to the VAD fallback; neural voice falls back to system). */
    val screeningReady get() = (neural.ready || neural.standby || offlineTtsVoice) && databaseEncryptedAndOpen
}

/** Verifies every offline dependency the screener needs, for the Shield dashboard indicator. */
class OfflineReadiness(
    private val context: Context,
    private val stt: OfflineStt,
    private val model: LiteRtSpamModel,
    private val db: DatabaseHolder,
    private val keystore: KeystoreManager,
    private val neural: NeuralTtsEngine,
) {
    suspend fun check(): ReadinessReport {
        val tts = withContext(Dispatchers.Main) { hasOfflineVoice() }
        val sttOk = withContext(Dispatchers.Main) { runCatching { stt.isOnDeviceAvailable() }.getOrDefault(false) }
        val modelStatus = withContext(Dispatchers.Default) { model.load() }
        val dbOk = runCatching { db.db(); db.isOpen }.getOrDefault(false)
        neural.inspect() // non-blocking, and loads nothing: the Shield row follows neural.status live
        return ReadinessReport(neural.status.value, tts, sttOk, modelStatus, dbOk, keystore.securityLevel())
    }

    private suspend fun hasOfflineVoice(): Boolean {
        val ready = CompletableDeferred<Boolean>()
        val engine = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        return try {
            withTimeoutOrNull(3_000) { ready.await() } == true &&
                engine.voices.orEmpty().any {
                    !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features &&
                        it.locale.language == Locale.getDefault().language
                }
        } catch (_: Throwable) { false } finally { engine.shutdown() }
    }
}
