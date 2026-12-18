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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import com.altercall.security.vault.SecretDialCode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    private val vault: com.altercall.data.repository.VaultRepository,
    private val vaultCode: com.altercall.security.vault.VaultSecretStore,
    private val vaultSession: com.altercall.security.vault.VaultSession,
) : ViewModel() {

    private val _state = MutableStateFlow(DialerUiState())
    val state: StateFlow<DialerUiState> = _state.asStateFlow()

    /** One-shot request to the Activity to ask for CALL_PHONE. */
    val needsCallPermission = MutableStateFlow(false)

    /** The secret vault's code was dialled: open the vault (1.4.0). */
    private val _openVault = Channel<Unit>(Channel.CONFLATED)
    val openVault = _openVault.receiveAsFlow()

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
                    val private = vault.privateNumbers().first()
                    contacts.search(q).filterNot { private.hides(it.number) }
                }.map { ContactUi(it.id, it.name, it.number, photos[it.id]) }
                val input = _state.value.input
                val owner = if (input.count(Char::isDigit) >= 5) withContext(Dispatchers.IO) { contacts.match(input)?.displayName } else null
                _state.update { it.copy(contacts = found, contactsPermission = contacts.hasPermission(), inputContact = owner) }
            }
        }
    }

    fun prefill(number: String) = setInput(number.filter { it.isDigit() || it in "+*#" })
    fun digit(d: String) {
        feedback(d)
        setInput(_state.value.input + d)
        // The closing '#' of the secret code opens the vault at once, without pressing Call.
        if (d == "#") checkVaultCode(_state.value.input, onMiss = {})
    }
    fun longZero() = setInput(_state.value.input.removeSuffix("0") + "+")
    fun backspace() = setInput(_state.value.input.dropLast(1))
    fun clear() = setInput("")
    fun query(q: String) = _state.update { it.copy(query = q) }
    fun pick(c: ContactUi) = setInput(c.number)

    fun call() {
        val n = _state.value.input
        if (n.isBlank()) return
        // The exact vault code never becomes a call; anything else (every emergency number, every carrier code) is
        // placed exactly as before.
        if (checkVaultCode(n, onMiss = { place(n) })) return
        place(n)
    }

    private fun place(n: String) {
        if (!outgoing.canPlace()) { needsCallPermission.value = true; return }
        outgoing.place(n)
    }

    /**
     * Starts the vault-code check when [typed] has the code's shape and a code is set, and returns true if it started.
     * Emergency numbers and USSD/MMI codes are refused before anything is hashed. On a match the keypad is cleared
     * and the vault opens; otherwise [onMiss] runs (Call: dial it as usual).
     */
    private fun checkVaultCode(typed: String, onMiss: () -> Unit): Boolean {
        if (!vaultCode.isSet || !SecretDialCode.isCandidate(typed) || outgoing.isEmergency(typed)) return false
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { vaultCode.matches(typed) }
            when {
                // Typed on since the check started: only the exact string that was checked counts.
                ok && _state.value.input == typed -> {
                    setInput("")
                    vaultSession.unlock()
                    _openVault.trySend(Unit)
                }
                else -> onMiss()
            }
        }
        return true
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
