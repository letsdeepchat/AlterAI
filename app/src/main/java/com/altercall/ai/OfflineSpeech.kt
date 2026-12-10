package com.altercall.ai

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/**
 * Local-only TTS. Picks a voice that does not require the network and passes
 * KEY_FEATURE_NETWORK_SYNTHESIS=false on every utterance so engines with hybrid voices
 * (e.g. Google TTS) cannot silently fall back to cloud synthesis.
 *
 * PLATFORM LIMIT: USAGE_VOICE_COMMUNICATION routes playback to the *local* voice-call output
 * device (earpiece/speaker). Android does not expose the modem uplink to third-party apps, so
 * the remote caller hears the voice only acoustically via speakerphone (see CallAudioRouter).
 */
class OfflineTts(private val context: Context) : com.altercall.ai.tts.VoiceOutput {
    private var tts: TextToSpeech? = null
    var offlineVoiceAvailable = false
        private set

    suspend fun init(locale: Locale = Locale.getDefault(), usage: Int = AudioAttributes.USAGE_VOICE_COMMUNICATION): Boolean =
        withContext(Dispatchers.Main) {
            val ready = CompletableDeferred<Boolean>()
            val engine = TextToSpeech(context) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
            if (withTimeoutOrNull(3_000) { ready.await() } != true) { engine.shutdown(); return@withContext false }
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            val voice = pickOfflineVoice(engine, locale)
            if (voice != null) engine.voice = voice else engine.language = locale
            offlineVoiceAvailable = voice != null
            engine.setSpeechRate(0.95f)
            tts = engine
            true
        }

    private fun pickOfflineVoice(engine: TextToSpeech, locale: Locale): Voice? = runCatching {
        engine.voices.orEmpty()
            .filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(compareByDescending<Voice> { it.locale == locale }
                .thenByDescending { it.locale.language == locale.language }
                .thenByDescending { it.quality })
            .firstOrNull { it.locale.language == locale.language }
    }.getOrNull()

    override suspend fun prepare(usage: Int): Boolean = init(usage = usage)
    override fun release() = shutdown()
    override fun label() = "System voice"

    /** Suspends until the utterance finishes (or errors). Returns false on failure. */
    override suspend fun speak(text: String): Boolean = withContext(Dispatchers.Main) {
        val engine = tts ?: return@withContext false
        val id = UUID.randomUUID().toString()
        suspendCancellableCoroutine { cont ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(true) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(false) }
                override fun onError(utteranceId: String?, errorCode: Int) { if (utteranceId == id && cont.isActive) cont.resume(false) }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId == id && cont.isActive) cont.resume(false) }
            })
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false")
            }
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
            cont.invokeOnCancellation { engine.stop() }
        }
    }

    override fun stop() { tts?.stop() }
    fun shutdown() { tts?.shutdown(); tts = null }
}

/**
 * On-device speech recognition.
 *  - API 31+: SpeechRecognizer.createOnDeviceSpeechRecognizer when available (guaranteed local)
 *  - otherwise: default recogniser + EXTRA_PREFER_OFFLINE (local if the language pack is present)
 * Returns null transcript when recognition is unavailable so the caller can fall back to VAD.
 *
 * PLATFORM LIMIT: SpeechRecognizer captures from the device microphone; it cannot consume
 * the call downlink. During a real call it hears the caller only via speakerphone acoustics.
 */
class OfflineStt(private val context: Context) {

    data class Result(val transcript: String?, val speechDetected: Boolean, val error: Int? = null) {
        val unavailable get() = error in UNAVAILABLE_ERRORS
    }

    fun isOnDeviceAvailable(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        else SpeechRecognizer.isRecognitionAvailable(context)

    suspend fun listen(maxMs: Long, deadAirMs: Long, onPartial: (String) -> Unit = {}, onLevel: (Float) -> Unit = {}): Result =
        withContext(Dispatchers.Main) {
            val recognizer = createRecognizer() ?: return@withContext Result(null, false, SpeechRecognizer.ERROR_CLIENT)
            val done = CompletableDeferred<Result>()
            var heardSpeech = false
            var lastPartial = ""
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() { heardSpeech = true }
                override fun onRmsChanged(rmsdB: Float) { onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) {
                    val noMatch = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    done.complete(Result(lastPartial.ifBlank { null }, heardSpeech, if (noMatch) null else error))
                }
                override fun onResults(results: Bundle?) {
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    done.complete(Result(text ?: lastPartial, heardSpeech || !text.isNullOrBlank()))
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let {
                        lastPartial = it; heardSpeech = true; onPartial(it)
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_200L)
            }
            try {
                recognizer.startListening(intent)
                // Dead-air guard: if nothing at all is heard within deadAirMs, stop early.
                val early = withTimeoutOrNull(deadAirMs) { done.await() }
                early ?: if (!heardSpeech) {
                    recognizer.cancel(); Result("", false)
                } else {
                    withTimeoutOrNull(maxMs - deadAirMs) { done.await() } ?: run {
                        recognizer.stopListening()
                        withTimeoutOrNull(1_500) { done.await() } ?: Result(lastPartial, heardSpeech)
                    }
                }
            } finally {
                recognizer.destroy()
            }
        }

    private fun createRecognizer(): SpeechRecognizer? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else null
    }.getOrNull()

    private companion object {
        val UNAVAILABLE_ERRORS = setOf(
            SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        )
    }
}
