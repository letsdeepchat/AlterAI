package com.altercall.presentation.viewmodel

import android.media.AudioAttributes
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.TtsModelStore
import com.altercall.ai.tts.TtsTier
import com.altercall.ai.tts.VoiceCatalog
import com.altercall.ai.tts.VoiceOutput
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.ai.tts.VoiceStyle
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.domain.RuleType
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.RuleUi
import com.altercall.presentation.ui.model.RulesUiState
import com.altercall.presentation.ui.model.VoiceOptionUi
import com.altercall.presentation.ui.model.VoiceUi
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class RulesViewModel @Inject constructor(
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val cc: CountryCodeProvider,
    private val neural: NeuralTtsEngine,
    private val voices: VoiceOutputFactory,
    private val store: TtsModelStore,
) : ViewModel() {

    private val previewing = MutableStateFlow(false)
    private val importing = MutableStateFlow(false)
    private var previewJob: Job? = null
    private var previewOut: VoiceOutput? = null
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val options = VoiceCatalog.SELECTABLE.map { VoiceOptionUi(it.id, it.label, it.description, groupOf(it)) }

    val state: StateFlow<RulesUiState> = combine(rules.rules, settings.settings, neural.status, previewing, importing) { r, s, n, p, i ->
        val nu = n.toUi()
        RulesUiState(
            rules = r.map { RuleUi(it.id, it.type, it.pattern, it.label) },
            sensitivity = s.sensitivity, userName = s.userName, greeting = s.greeting,
            retentionDays = s.retentionDays, biometricLock = s.biometricLock,
            voice = VoiceUi(
                options = options, selectedId = VoiceCatalog.byId(s.voiceId).id, speed = s.speechRate,
                engineLabel = nu.title, engineDetail = nu.detail, engineCheck = nu.check,
                playsAs = neural.describe(VoiceCatalog.byId(s.voiceId), s.speechRate)?.description,
                previewing = p, importing = i,
            ),
            receptionist = s.receptionist,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RulesUiState(voice = VoiceUi(options = options)))

    fun add(type: RuleType, raw: String, label: String?) = viewModelScope.launch {
        val pattern = when (type) {
            // Exact rules are normalised to E.164 so they match Call.Details handles.
            RuleType.ALLOW, RuleType.BLOCK -> cc.normalize(raw) ?: return@launch
            // Prefixes are kept as typed but forced into '+CC…' form.
            RuleType.PREFIX_ALLOW, RuleType.PREFIX_BLOCK -> raw.filter { it.isDigit() || it == '+' }.let {
                if (it.startsWith("+")) it else "+" + cc.callingCode() + it.trimStart('0')
            }.takeIf { it.length >= 3 } ?: return@launch
        }
        rules.add(type, pattern, label)
    }

    fun delete(r: RuleUi) = viewModelScope.launch { rules.remove(r.id) }
    fun setSensitivity(s: Sensitivity) = viewModelScope.launch { settings.setSensitivity(s) }
    /** One coroutine, one atomic write, and a failure is reported instead of taking the app down. */
    fun saveScript(name: String, greeting: String) {
        viewModelScope.launch {
            try {
                settings.saveScript(name, greeting)
                _events.trySend("Greeting script saved")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Saving the greeting script failed", e)
                _events.trySend("Couldn't save the script (${e.javaClass.simpleName}). Try again.")
            }
        }
    }
    fun setRetention(d: Int) = viewModelScope.launch { settings.setRetentionDays(d) }
    fun setBiometric(v: Boolean) = viewModelScope.launch { settings.setBiometricLock(v) }
    fun setReceptionist(r: com.altercall.ai.receptionist.ReceptionistRules) = viewModelScope.launch { settings.setReceptionist(r) }

    /** Selecting a chip while a preview plays restarts the preview in the new voice. */
    fun setVoice(id: String) = viewModelScope.launch {
        val wasPreviewing = previewing.value
        if (wasPreviewing) stopPreview()
        settings.setVoice(id)
        neural.prewarm(VoiceCatalog.byId(id).family) // Piper voice → load Piper; Kokoro voice → load Kokoro
        if (wasPreviewing) togglePreview()
    }

    private suspend fun stopPreview() {
        previewOut?.stop()
        previewJob?.let { it.cancel(); it.join() }
    }

    fun setSpeed(v: Float) = viewModelScope.launch { settings.setSpeechRate(v) }

    /** Speaks the saved greeting with the selected voice + speed, as USAGE_ASSISTANT on the speaker. */
    fun togglePreview() {
        if (previewing.value) { previewOut?.stop(); previewJob?.cancel(); return }
        previewJob = viewModelScope.launch {
            previewing.value = true
            val out = voices.create().also { previewOut = it }
            try {
                val s = settings.current()
                val text = ScreeningStateMachine.Script(userName = s.userName.ifBlank { "the person you're calling" }, greeting = s.greeting).renderedGreeting()
                if (!out.prepare(AudioAttributes.USAGE_ASSISTANT)) _events.send("No voice available on this device")
                else out.speak(text)
            } finally {
                out.release(); previewOut = null; previewing.value = false
            }
        }
    }

    /** SAF-picked zip (Kokoro or Piper, with manifest.json). Verified with SHA-256 before it's used. */
    fun importModel(uri: Uri) = viewModelScope.launch {
        importing.value = true
        val r = withContext(Dispatchers.IO) { store.importZip(uri) }
        importing.value = false
        r.onSuccess { neural.reload(); _events.trySend("Imported ${it.manifest.name} (${it.manifest.totalBytes / 1_000_000} MB) · verified") }
            .onFailure { _events.trySend("Import failed: ${it.message}") }
    }

    override fun onCleared() { previewOut?.stop(); super.onCleared() }

    private companion object { const val TAG = "RulesViewModel" }

    private fun groupOf(v: VoiceStyle) = when {
        v.family == TtsTier.PIPER -> "Fast voice · Piper"
        else -> "${v.accent.label} · Kokoro"
    }
}
