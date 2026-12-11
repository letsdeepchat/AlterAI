package com.altercall.presentation.viewmodel

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.ContactsDirectory
import com.altercall.data.repository.ContactsLookup
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.telecom.OutgoingCalls
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class DialerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contacts: ContactsLookup,
    private val directory: ContactsDirectory,
    private val outgoing: OutgoingCalls,
    settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(DialerUiState())
    val state: StateFlow<DialerUiState> = _state.asStateFlow()

    /** One-shot request to the Activity to ask for CALL_PHONE. */
    val needsCallPermission = MutableStateFlow(false)

    @Volatile private var tones = true
    @Volatile private var haptics = true
    private var toneGen: ToneGenerator? = null
    /** Contact photos by contact id, so keypad suggestions show avatars (memory only). */
    private var photos: Map<Long, String?> = emptyMap()

    init {
        viewModelScope.launch { settings.settings.collect { tones = it.dialpadTones; haptics = it.dialpadVibration } }
        viewModelScope.launch {
            _state.map { it.query.ifBlank { it.input } }.distinctUntilChanged().debounce(150).collect { q ->
                // Results exist only in this ViewModel's memory; never persisted.
                val found = withContext(Dispatchers.IO) {
                    if (photos.isEmpty() && contacts.hasPermission()) photos = directory.all().associate { it.id to it.photoThumbUri }
                    contacts.search(q)
                }.map { ContactUi(it.id, it.name, it.number, photos[it.id]) }
                val input = _state.value.input
                val owner = if (input.count(Char::isDigit) >= 5) withContext(Dispatchers.IO) { contacts.match(input)?.displayName } else null
                _state.update { it.copy(contacts = found, contactsPermission = contacts.hasPermission(), inputContact = owner) }
            }
        }
    }

    fun prefill(number: String) = setInput(number.filter { it.isDigit() || it in "+*#" })
    fun digit(d: String) { feedback(d); setInput(_state.value.input + d) }
    fun longZero() = setInput(_state.value.input.removeSuffix("0") + "+")
    fun backspace() = setInput(_state.value.input.dropLast(1))
    fun clear() = setInput("")
    fun query(q: String) = _state.update { it.copy(query = q) }
    fun pick(c: ContactUi) = setInput(c.number)

    fun call() {
        val n = _state.value.input
        if (n.isBlank()) return
        if (!outgoing.canPlace()) { needsCallPermission.value = true; return }
        outgoing.place(n)
    }

    /** Call history › call back, without touching what's typed on the keypad. */
    fun callNumber(number: String) {
        if (!outgoing.canPlace()) { setInput(number.filter { it.isDigit() || it in "+*#" }); needsCallPermission.value = true; return }
        outgoing.place(number)
    }

    /** Touch and hold 1. */
    fun voicemail() {
        if (!outgoing.canPlace()) { needsCallPermission.value = true; return }
        outgoing.placeVoicemail()
    }

    private fun setInput(v: String) = _state.update {
        it.copy(input = v.take(32), isEmergency = v.length in 3..6 && outgoing.isEmergency(v), inputContact = if (v.isEmpty()) null else it.inputContact)
    }

    /** Settings › Sounds and vibration › Dialpad tones / Dialpad vibration. */
    private fun feedback(d: String) {
        if (tones) runCatching {
            val gen = toneGen ?: ToneGenerator(AudioManager.STREAM_DTMF, 70).also { toneGen = it }
            gen.startTone(TONES[d] ?: return@runCatching, 120)
        }
        if (haptics) runCatching {
            val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
            v?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        }
    }

    override fun onCleared() { toneGen?.release(); toneGen = null; super.onCleared() }

    private companion object {
        val TONES = mapOf(
            "0" to ToneGenerator.TONE_DTMF_0, "1" to ToneGenerator.TONE_DTMF_1, "2" to ToneGenerator.TONE_DTMF_2,
            "3" to ToneGenerator.TONE_DTMF_3, "4" to ToneGenerator.TONE_DTMF_4, "5" to ToneGenerator.TONE_DTMF_5,
            "6" to ToneGenerator.TONE_DTMF_6, "7" to ToneGenerator.TONE_DTMF_7, "8" to ToneGenerator.TONE_DTMF_8,
            "9" to ToneGenerator.TONE_DTMF_9, "*" to ToneGenerator.TONE_DTMF_S, "#" to ToneGenerator.TONE_DTMF_P,
        )
    }
}
