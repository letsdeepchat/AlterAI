package com.altercall.telecom

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * As the ROLE_DIALER InCallService with IN_CALL_SERVICE_RINGING=true, ringing is our job.
 * Settings › Sounds and vibration › Vibrate for calls and Advanced › Flip to silence apply here.
 */
class Ringer(private val context: Context) {
    private var ringtone: Ringtone? = null
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
    private val sensors: SensorManager? = context.getSystemService(SensorManager::class.java)
    private var flip: FlipDetector? = null

    /** True while a ringtone or vibration is running (flip and the announcement check it). */
    val isRinging get() = ringtone?.isPlaying == true || vibrating || waitingTone != null
    private var vibrating = false
    private var waitingTone: ToneGenerator? = null

    /**
     * Call waiting: you're already on a call, so a soft repeating beep plays in the call audio instead of the
     * ringtone and vibration (which would blast over the person you're talking to).
     */
    fun startCallWaiting() {
        stop()
        waitingTone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()
            ?.apply { startTone(ToneGenerator.TONE_SUP_CALL_WAITING) }
    }

    fun start(vibrate: Boolean = true, flipToSilence: Boolean = false) {
        stop()
        val am = context.getSystemService(AudioManager::class.java)
        val mode = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            ringtone = RingtoneManager.getRingtone(context, RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE))
                ?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    isLooping = true
                    play()
                }
        }
        // Vibrate mode always vibrates (that is what the user chose for the whole phone); in normal
        // mode "Vibrate for calls" decides.
        if (mode == AudioManager.RINGER_MODE_VIBRATE || (mode == AudioManager.RINGER_MODE_NORMAL && vibrate)) {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            vibrating = true
        }
        if (flipToSilence && (ringtone != null || vibrating)) startFlip()
    }

    /** Short "AI escalated" alert used when the call is already active (screened then handed over). */
    fun startEscalationAlert(vibrate: Boolean = true) = start(vibrate, flipToSilence = false)

    /** Lowers the ringtone while the caller's name is announced. */
    fun duck(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { ringtone?.volume = if (on) 0.2f else 1f }
    }

    /** Silences this ring without rejecting the call (flip to silence, volume key). */
    fun silence() {
        ringtone?.stop(); ringtone = null
        vibrator?.cancel(); vibrating = false
        waitingTone?.let { runCatching { it.stopTone(); it.release() } }; waitingTone = null
        stopFlip()
    }

    fun stop() = silence()

    private fun startFlip() {
        val sm = sensors ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val d = FlipDetector { Log.i(TAG, "flipped face down: silencing the ringer"); silence() }
        flip = d
        sm.registerListener(d, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    private fun stopFlip() {
        flip?.let { sensors?.unregisterListener(it) }
        flip = null
    }

    /**
     * Face down = gravity mostly along -Z. The phone must be seen face up (or on its side) first, so
     * a phone that was already lying face down doesn't silence every call, then stay face down 400 ms.
     */
    private class FlipDetector(private val onFlip: () -> Unit) : SensorEventListener {
        private var sawUp = false
        private var downSince = 0L
        private var fired = false
        override fun onSensorChanged(e: SensorEvent) {
            if (fired) return
            val z = e.values[2]
            val now = SystemClock.elapsedRealtime()
            if (z > -FACE_DOWN) { sawUp = true; downSince = 0L; return }
            if (!sawUp) return
            if (downSince == 0L) downSince = now
            if (now - downSince >= HOLD_MS) { fired = true; onFlip() }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        private companion object { const val FACE_DOWN = 8.5f; const val HOLD_MS = 400L }
    }

    private companion object { const val TAG = "Ringer" }
}
