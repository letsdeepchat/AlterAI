package com.altercall.presentation.viewmodel

import android.app.Application
import android.media.AudioAttributes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.IntentClassifier
import com.altercall.ai.OfflineStt
import com.altercall.ai.OfflineVoiceScreener
import com.altercall.ai.ScreeningCallControl
import com.altercall.ai.ScreeningStateMachine
import com.altercall.ai.VoiceActivityDetector
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.VaultWiper
import com.altercall.domain.IntentResult
import com.altercall.presentation.ui.model.KeyStorageUi
import com.altercall.presentation.ui.model.PrivacyUi
import com.altercall.presentation.ui.model.SmsAccessUi
import com.altercall.presentation.ui.model.SimulatorUiState
import com.altercall.presentation.ui.model.VaultUiState
import com.altercall.security.KeySecurityLevel
import com.altercall.security.KeystoreManager
import com.altercall.security.PrivacyAuditor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Vault: live privacy audit + Offline AI Call Simulator.
 * The simulator runs the exact production OfflineVoiceScreener + state machine; only the
 * ScreeningCallControl is a mock (no telecom), and TTS plays as USAGE_ASSISTANT on the speaker.
 */
@HiltViewModel
class VaultViewModel @Inject constructor(
    app: Application,
    private val auditor: PrivacyAuditor,
    private val keystore: KeystoreManager,
    private val settings: SettingsRepository,
    private val wiper: VaultWiper,
    classifier: IntentClassifier,
    voices: VoiceOutputFactory,
) : AndroidViewModel(app) {

    // Same HybridVoiceOutput as live calls: the selected Kokoro/Piper voice + speed, silent system fallback.
    // 1.4.0: waits up to 10 s for the chosen voice (a mock call has no ringing deadline), then upgrades mid-call if it was slower.
    private val screener = OfflineVoiceScreener(voices.create(neuralWaitMs = 10_000), OfflineStt(app), VoiceActivityDetector(), classifier, viewModelScope)
    private val running = MutableStateFlow(false)
    private val mic = MutableStateFlow(true)
    private val wiping = MutableStateFlow(false)

    private val privacy = flow {
        val level = when (keystore.securityLevel()) {
            KeySecurityLevel.STRONGBOX -> KeyStorageUi.STRONGBOX
            KeySecurityLevel.TEE -> KeyStorageUi.SECURE_HARDWARE
            KeySecurityLevel.SOFTWARE -> KeyStorageUi.SOFTWARE
            null -> KeyStorageUi.UNKNOWN
        }
        while (true) {
            val r = auditor.report()
            val s = settings.current()
            emit(PrivacyUi(
                r.txBytes, r.rxBytes, r.internetPermissionDeclared,
                sms = when {
                    r.smsRoleHeld -> SmsAccessUi.ROLE_ONLY
                    r.smsGranted -> SmsAccessUi.OUTSIDE_ROLE
                    else -> SmsAccessUi.NONE
                },
                callLogDeclared = r.callLogPermissionDeclared,
                keyStorage = level, retentionDays = s.retentionDays,
            ))
            delay(2_000)
        }
    }

    val state: StateFlow<VaultUiState> = combine(privacy, running, screener.state, mic, wiping) { p, run, live, m, w ->
        VaultUiState(p, SimulatorUiState(run, live, m), w)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultUiState())

    fun setMicGranted(granted: Boolean) { mic.value = granted }

    fun startSimulator() = viewModelScope.launch {
        val s = settings.current()
        running.value = true
        screener.start(
            ScreeningStateMachine.Script(userName = s.userName, greeting = s.greeting),
            s.sensitivity,
            object : ScreeningCallControl {
                override fun disconnect() { running.value = false }
                override fun escalate(result: IntentResult, summary: String) { running.value = false }
                override fun failOpen(reason: String) { running.value = false }
                override fun onResolved(resolution: ScreeningStateMachine.Resolution, lastIntent: IntentResult?) {
                    if (resolution != ScreeningStateMachine.Resolution.ESCALATED) running.value = false
                }
            },
            audioUsage = AudioAttributes.USAGE_ASSISTANT,
            rules = s.receptionist,
        )
    }

    fun reply(text: String, endCall: Boolean) = screener.reply(text, endCall)

    fun stopSimulator() { screener.userTakeOver(); screener.stop(); running.value = false }

    fun wipe() = viewModelScope.launch {
        wiping.value = true
        runCatching { wiper.wipeEverything() }
        wiping.value = false
    }

    override fun onCleared() { screener.release(); super.onCleared() }

}
