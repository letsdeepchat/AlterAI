package com.altercall.ai.voicenote

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Turns a recorded voice note into text with Android's on-device recogniser, after the call. Needs Android 13 (the first
 * that can recognise audio an app hands it) and an installed offline language pack. Without them the note simply has no
 * text; the recording is what counts. Never uses a recogniser that could send audio off the phone.
 */
class VoiceNoteTranscriber(private val context: Context) {

    suspend fun transcribe(note: RecordedNote): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return runCatching {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) null
            else withTimeoutOrNull(note.durationMs + 20_000) { recognise(note) }
        }.onFailure { Log.w(TAG, "couldn't transcribe the voice note", it) }.getOrNull()?.trim()?.ifBlank { null }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun recognise(note: RecordedNote): String? = coroutineScope {
        val (read, write) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
        val feed = launch(Dispatchers.IO) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                    val bytes = ByteBuffer.allocate(note.pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(note.pcm) }.array()
                    out.write(bytes)
                }
            }
        }
        try {
            withContext(Dispatchers.Main) {
                val done = CompletableDeferred<String?>()
                val parts = StringBuilder()
                val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                fun best(b: Bundle?) = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    override fun onError(error: Int) { Log.i(TAG, "recogniser error $error"); done.complete(parts.toString()) }
                    override fun onResults(results: Bundle?) { done.complete((parts.toString() + " " + best(results)).trim()) }
                    // A pause splits the note into segments; without this only the first sentence would come back.
                    override fun onSegmentResults(segmentResults: Bundle) { parts.append(' ').append(best(segmentResults)) }
                    override fun onEndOfSegmentedSession() { done.complete(parts.toString()) }
                })
                try {
                    recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                        putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, note.sampleRate)
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                    })
                    done.await()
                } finally {
                    recognizer.destroy()
                }
            }
        } finally {
            runCatching { read.close() } // also unblocks the writer when the recogniser never read the pipe
            feed.cancel()
        }
    }

    private companion object { const val TAG = "VoiceNoteTranscriber" }
}
