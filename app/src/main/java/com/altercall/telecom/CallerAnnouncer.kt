package com.altercall.telecom

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.altercall.domain.AnnounceMode

/**
 * Settings › Advanced › Caller ID announcement: reads "Call from …" aloud while a call rings.
 * Uses Android's own offline text-to-speech in a separate instance, so the neural (Kokoro/Piper)
 * voice the AI screener uses is never touched. Off by default.
 */
class CallerAnnouncer(private val context: Context, private val ringer: Ringer) {
    private var tts: TextToSpeech? = null
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun shouldAnnounce(mode: AnnounceMode): Boolean {
        val am = context.getSystemService(AudioManager::class.java) ?: return false
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return false
        return when (mode) {
            AnnounceMode.NEVER -> false
            AnnounceMode.ALWAYS -> true
            AnnounceMode.HEADSET -> am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADSETS }
        }
    }

    /** Speaks once, about a second after ringing starts, with the ringtone lowered meanwhile. */
    fun announce(label: String) {
        stop()
        val text = if (label.any(Char::isLetter)) "Call from $label" else "Call from " + label.filter(Char::isDigit).toList().joinToString(" ")
        val r = Runnable {
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                val e = engine ?: return@TextToSpeech
                if (status != TextToSpeech.SUCCESS || tts !== e) { if (tts !== e) e.shutdown(); return@TextToSpeech }
                e.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { main.post { ringer.duck(true) } }
                    override fun onDone(id: String?) { main.post { ringer.duck(false) } }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { ringer.duck(false) } }
                })
                if (ringer.isRinging) e.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "announce")
            }
            tts = engine
        }
        pending = r
        main.postDelayed(r, 1_000)
    }

    fun stop() {
        pending?.let(main::removeCallbacks); pending = null
        tts?.let { runCatching { it.stop(); it.shutdown() } }
        tts = null
        ringer.duck(false)
    }

    private companion object {
        val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }
}
