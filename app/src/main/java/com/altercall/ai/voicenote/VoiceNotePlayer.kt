package com.altercall.ai.voicenote

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a voice note is in playback. Paused keeps its place. */
data class VoicePlayback(val callId: Long, val playing: Boolean, val positionMs: Long, val durationMs: Long)

/**
 * Plays one voice note at a time, straight from memory: the decrypted audio is never written to a file. Everything is
 * called from the main thread; the audio itself is written on another one.
 */
class VoiceNotePlayer(context: Context, private val scope: CoroutineScope) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private val _state = MutableStateFlow<VoicePlayback?>(null)
    val state: StateFlow<VoicePlayback?> = _state.asStateFlow()

    private var job: Job? = null
    private var loaded: Pair<Long, RecordedNote>? = null

    fun toUi(s: VoicePlayback?) = s?.let { com.altercall.presentation.ui.model.VoicePlaybackUi(it.callId, it.playing, it.positionMs, it.durationMs) }

    /** Play, or pause what is playing. [load] runs once per note; null means it is gone. */
    fun toggle(callId: Long, load: suspend () -> RecordedNote?, onMissing: () -> Unit = {}) {
        val now = _state.value?.takeIf { it.callId == callId }
        if (now?.playing == true) { pause(); return }
        val from = now?.positionMs?.takeIf { it < now.durationMs - 200 } ?: 0
        start(callId, from, load, onMissing)
    }

    /** Move to [positionMs]; keeps playing if it was. */
    fun seek(callId: Long, positionMs: Long) {
        val now = _state.value?.takeIf { it.callId == callId } ?: return
        val to = positionMs.coerceIn(0, now.durationMs)
        val note = loaded?.takeIf { it.first == callId }?.second
        if (now.playing && note != null) start(callId, to, { note }) else _state.value = now.copy(positionMs = to)
    }

    fun pause() {
        job?.cancel(); job = null
        _state.value = _state.value?.copy(playing = false)
    }

    /** Stops and forgets the audio. */
    fun stop() {
        job?.cancel(); job = null
        loaded = null; _state.value = null
    }

    private fun start(callId: Long, fromMs: Long, load: suspend () -> RecordedNote?, onMissing: () -> Unit = {}) {
        job?.cancel()
        job = scope.launch {
            val note = loaded?.takeIf { it.first == callId }?.second ?: runCatching { load() }.getOrNull()
            if (note == null || note.pcm.isEmpty()) { stop(); onMissing(); return@launch }
            loaded = callId to note
            _state.value = VoicePlayback(callId, true, fromMs, note.durationMs)
            val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SPEECH).build()
            audio?.requestAudioFocus(focus)
            try {
                play(callId, note, fromMs)
                _state.value = VoicePlayback(callId, false, 0, note.durationMs)
            } finally {
                audio?.abandonAudioFocusRequest(focus)
            }
        }
    }

    private suspend fun play(callId: Long, note: RecordedNote, fromMs: Long) = withContext(Dispatchers.IO) {
        val rate = note.sampleRate
        val first = (fromMs * rate / 1000).toInt().coerceIn(0, note.pcm.size)
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(SPEECH)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, rate / 2)) // a quarter of a second, so pausing is prompt
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        fun report() {
            val at = (first + track.playbackHeadPosition) * 1000L / rate
            _state.value = _state.value?.takeIf { it.callId == callId && it.playing }?.copy(positionMs = at.coerceAtMost(note.durationMs)) ?: _state.value
        }
        try {
            track.play()
            var at = first
            while (at < note.pcm.size) {
                ensureActive()
                val n = track.write(note.pcm, at, minOf(rate / 10, note.pcm.size - at), AudioTrack.WRITE_BLOCKING)
                if (n < 0) { Log.w(TAG, "playback failed: $n"); break }
                at += n
                report()
            }
            track.stop() // plays out what is buffered
            val left = note.pcm.size - first
            var waited = 0
            while (track.playbackHeadPosition < left && waited < 1_000) { delay(50); waited += 50; report() }
        } finally {
            runCatching { track.pause(); track.flush() }
            track.release()
        }
    }

    private companion object {
        const val TAG = "VoiceNotePlayer"
        val SPEECH: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
