package com.altercall.telecom

import android.util.Log
import com.altercall.ai.voicenote.MuLaw
import com.altercall.ai.voicenote.RecordedNote
import com.altercall.ai.voicenote.VoiceNoteTranscriber
import com.altercall.ai.voicenote.levelled
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.data.local.VoiceNoteEntity
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.VaultRepository
import com.altercall.domain.Speaker
import com.altercall.presentation.ui.model.VoiceNoteUi
import kotlinx.coroutines.flow.first

/**
 * What happens to a caller's voice note once it is recorded (1.5.0): it is stored with its call in the encrypted
 * database first, then the user is told about it, then it is turned into text if the phone can do that offline.
 */
class VoiceNoteKeeper(
    private val calls: CallLogRepository,
    private val settings: SettingsRepository,
    private val vault: VaultRepository,
    private val notifications: CallNotifications,
    private val transcriber: VoiceNoteTranscriber,
) {
    /** False when the recording couldn't be stored, so nobody is told about a voice note that isn't there. */
    suspend fun keep(callId: Long, note: RecordedNote): Boolean {
        val saved = runCatching {
            calls.saveVoiceNote(VoiceNoteEntity(callId, MuLaw.encode(note.pcm.levelled()), note.sampleRate, note.durationMs, System.currentTimeMillis()))
        }.onFailure { Log.e(TAG, "couldn't store the voice note", it) }.getOrDefault(false)
        if (!saved) return false
        // The lock and the secret vault hide what a caller said, and who a private contact is, from the notification too.
        val record = calls.get(callId) ?: return true
        val hidden = runCatching { vault.privateNumbers().first().hides(record.e164) }.getOrDefault(true)
        fun notify(text: String?) {
            if (!hidden) notifications.postVoiceNote(
                recordId = callId,
                caller = record.displayName ?: record.callerStatedName ?: record.networkName ?: record.e164,
                length = VoiceNoteUi.clock(note.durationMs), text = text, number = record.e164,
            )
        }
        notify(null) // it may be urgent, and turning it into text can take as long as the note itself
        // Settings › Call recording › Keep screening transcripts also covers the note's text.
        val text = (if (settings.current().keepTranscripts) transcriber.transcribe(note) else null) ?: return true
        runCatching { calls.appendTurn(TranscriptTurnEntity(callId = callId, speaker = Speaker.CALLER, text = text, atMs = System.currentTimeMillis())) }
        if (!settings.current().biometricLock) notify(text)
        return true
    }

    private companion object { const val TAG = "VoiceNoteKeeper" }
}
