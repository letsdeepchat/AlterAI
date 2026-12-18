package com.altercall.presentation.viewmodel

import android.content.Context
import android.media.AudioAttributes
import android.net.Uri
import android.text.format.DateUtils
import android.util.Log
import com.altercall.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.TtsModelStore
import com.altercall.ai.tts.TtsTier
import com.altercall.ai.tts.VoiceCatalog
import com.altercall.ai.tts.VoiceStyle
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.domain.RuleType
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.RuleUi
import com.altercall.presentation.ui.model.RulesUiState
import com.altercall.presentation.ui.model.VoiceOptionUi
import com.altercall.presentation.ui.model.VoicePreviewUi
import com.altercall.presentation.ui.model.VoiceUi
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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
    @ApplicationContext private val context: Context,
    private val rules: RuleRepository,
    private val settings: SettingsRepository,
    private val cc: CountryCodeProvider,
    private val neural: NeuralTtsEngine,
    private val store: TtsModelStore,
) : ViewModel() {

    private val preview = MutableStateFlow(VoicePreviewUi())
    private val importing = MutableStateFlow(false)
    private var previewJob: Job? = null
    /**
     * The chip the user tapped last, before DataStore has confirmed the write. Preview always plays THIS voice, passed
     * explicitly: it never re-reads the saved preference, so a tap followed quickly by Preview can't play the old one.
     */
    private val tapped = MutableStateFlow<String?>(null)
    private val tappedSpeed = MutableStateFlow<Float?>(null)
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val options = VoiceCatalog.SELECTABLE.map { VoiceOptionUi(it.id, it.label, it.description, groupOf(it)) }

    private val voiceInputs = combine(preview, importing, tapped, tappedSpeed) { p, i, t, sp -> VoiceInputs(p, i, t, sp) }

    val state: StateFlow<RulesUiState> = combine(rules.rules, settings.settings, neural.status, voiceInputs) { r, s, n, v ->
        val nu = n.toUi()
        val id = VoiceCatalog.byId(v.tapped ?: s.voiceId).id
        val speed = v.speed ?: s.speechRate
        RulesUiState(
            rules = r.map { RuleUi(it.id, it.type, it.pattern, it.label) },
            sensitivity = s.sensitivity, userName = s.userName, greeting = s.greeting,
            retentionDays = s.retentionDays, biometricLock = s.biometricLock,
            voice = VoiceUi(
                options = options, selectedId = id, speed = speed,
                engineLabel = nu.title, engineDetail = nu.detail, engineCheck = nu.check,
                playsAs = neural.describe(VoiceCatalog.byId(id), speed)?.description,
                preview = v.preview, importing = v.importing,
                warning = warning(n),
            ),
            receptionist = s.receptionist,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RulesUiState(voice = VoiceUi(options = options)))

    private data class VoiceInputs(val preview: VoicePreviewUi, val importing: Boolean, val tapped: String?, val speed: Float?)

    /** Things the user should see without pressing Preview: a call that used the system voice, or chips that would sound alike. */
    private fun warning(n: NeuralTtsEngine.Status): String? {
        n.callFallbackAt?.let { at ->
            val ago = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
            return context.getString(R.string.voice_warn_call_fallback, ago)
        }
        val clash = neural.collisions().firstOrNull() ?: return null
        return context.getString(R.string.voice_warn_same_speaker, clash.joinToString { VoiceCatalog.byId(it).label })
    }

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

    /**
     * A chip tap: the selection shows at once, is saved in the background, and the engine for that voice family starts
     * loading. A preview that is loading or playing stops and restarts in the new voice.
     */
    fun setVoice(id: String) {
        val voice = VoiceCatalog.byId(id)
        tapped.value = voice.id
        val restart = preview.value.phase == VoicePreviewUi.Phase.LOADING || preview.value.phase == VoicePreviewUi.Phase.PLAYING
        viewModelScope.launch { settings.setVoice(voice.id) }
        if (!neural.inCall) neural.prewarm(voice.family) // Piper voice → load Piper; Kokoro voice → load Kokoro
        if (restart) startPreview(voice) else if (preview.value.phase == VoicePreviewUi.Phase.ERROR) preview.value = VoicePreviewUi()
    }

    fun setSpeed(v: Float) {
        tappedSpeed.value = VoiceCatalog.clampSpeed(v)
        viewModelScope.launch { settings.setSpeechRate(v) }
    }

    /** Preview button: Stop while loading or playing, otherwise play the selected voice. */
    fun togglePreview() {
        if (preview.value.phase == VoicePreviewUi.Phase.LOADING || preview.value.phase == VoicePreviewUi.Phase.PLAYING) stopPreview()
        else startPreview(VoiceCatalog.byId(state.value.voice.selectedId))
    }

    private fun stopPreview() {
        val job = previewJob
        neural.stop()
        job?.cancel()
        preview.value = VoicePreviewUi()
    }

    /**
     * Speaks the saved greeting in exactly [voice] through the neural engine, as USAGE_ASSISTANT. Waits for the model to
     * load (with a spinner) instead of falling back to the system voice, and shows why if it can't play this voice.
     * Any earlier preview is stopped and joined first, so two previews never overlap.
     */
    private fun startPreview(voice: VoiceStyle) {
        val previous = previewJob
        neural.stop()
        previewJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            preview.value = VoicePreviewUi(VoicePreviewUi.Phase.LOADING, voice.label)
            try {
                val s = settings.current()
                val speed = tappedSpeed.value ?: s.speechRate
                val text = ScreeningStateMachine.Script(userName = s.userName.ifBlank { "the person you're calling" }, greeting = s.greeting).renderedGreeting()
                when (val ready = neural.prepareVoice(voice, speed, PREVIEW_LOAD_TIMEOUT_MS)) {
                    is NeuralTtsEngine.VoiceReady.Failed -> { preview.value = error(voice, ready.reason); return@launch }
                    is NeuralTtsEngine.VoiceReady.Ready -> {
                        if (!ready.voice.exact) {
                            preview.value = error(voice, context.getString(
                                if (voice.family == TtsTier.PIPER) R.string.voice_err_piper_missing else R.string.voice_err_speaker_missing,
                                voice.label, ready.model,
                            ))
                            return@launch
                        }
                        preview.value = VoicePreviewUi(VoicePreviewUi.Phase.PLAYING, voice.label, ready.voice.description)
                    }
                }
                val played = neural.speak(text, voice, speed, AudioAttributes.USAGE_ASSISTANT, cache = true)
                preview.value = if (played || preview.value.phase != VoicePreviewUi.Phase.PLAYING) VoicePreviewUi()
                    else error(voice, context.getString(R.string.voice_err_playback))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "preview failed", e)
                preview.value = error(voice, context.getString(R.string.voice_err_engine, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun error(voice: VoiceStyle, message: String) = VoicePreviewUi(VoicePreviewUi.Phase.ERROR, voice.label, message)

    /** SAF-picked zip (Kokoro or Piper, with manifest.json). Verified with SHA-256 before it's used. */
    fun importModel(uri: Uri) = viewModelScope.launch {
        importing.value = true
        val r = withContext(Dispatchers.IO) { store.importZip(uri) }
        importing.value = false
        r.onSuccess { neural.reload(); _events.trySend("Imported ${it.manifest.name} (${it.manifest.totalBytes / 1_000_000} MB) · verified") }
            .onFailure { _events.trySend("Import failed: ${it.message}") }
    }

    override fun onCleared() { if (preview.value.phase != VoicePreviewUi.Phase.IDLE) neural.stop(); super.onCleared() }

    private companion object {
        const val TAG = "RulesViewModel"
        /** A cold Kokoro load plus its one-time speed benchmark takes a few seconds on most phones; never cut it at 2.5 s again. */
        const val PREVIEW_LOAD_TIMEOUT_MS = 45_000L
    }

    private fun groupOf(v: VoiceStyle) = when {
        v.family == TtsTier.PIPER -> "Fast voice · Piper"
        else -> "${v.accent.label} · Kokoro"
    }
}
