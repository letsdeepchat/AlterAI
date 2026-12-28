package com.altercall.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.ai.LiteRtSpamModel
import com.altercall.ai.OfflineReadiness
import com.altercall.ai.ReadinessReport
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.FamilyMember
import com.altercall.data.repository.FamilyRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.Check
import com.altercall.presentation.ui.model.ReadinessUi
import com.altercall.presentation.ui.model.ShieldUiState
import com.altercall.security.KeySecurityLevel
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

@HiltViewModel
class ShieldViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val roles: RoleHelper,
    private val readiness: OfflineReadiness,
    calls: CallLogRepository,
    neural: NeuralTtsEngine,
    private val voicePack: com.altercall.ai.tts.VoicePack,
    sms: SmsRepository,
    family: FamilyRepository,
) : ViewModel() {

    private data class Roles(
        val screening: Boolean, val dialer: Boolean, val screeningAvail: Boolean, val dialerAvail: Boolean,
        val sms: Boolean, val smsAvail: Boolean,
    )
    private data class Perms(val mic: Boolean, val contacts: Boolean)

    private val rolesState = MutableStateFlow(readRoles())
    private val permsState = MutableStateFlow(Perms(true, true))
    private val readinessState = MutableStateFlow(ReadinessUi())

    private val startOfDay = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val counts = combine(
        calls.blockedSince(startOfDay), calls.screenedSince(startOfDay), calls.totalSince(startOfDay), sms.observeSpamSince(startOfDay),
        sms.observeReportCount(),
    ) { b, s, t, x, r -> listOf(b, s, t, x, r) }
    private val familyCount = family.observeAll().map<List<FamilyMember>, Int?> { it.size }.onStart { emit(null) }

    /** Static checks (TTS voice, STT, LiteRT, DB) + the live neural-engine status. */
    private val packNote = MutableStateFlow<String?>(null)
    private val readinessLive = combine(readinessState, neural.status, packNote) { rd, n, pack ->
        val nu = n.toUi(pack)
        rd.copy(neural = nu.check, neuralDetail = nu.title + " · " + nu.detail)
    }

    val state: StateFlow<ShieldUiState> = combine(settings.settings, combine(rolesState, permsState, ::Pair), familyCount, readinessLive, counts) { st, (r, p), fam, rd, c ->
        ShieldUiState(
            aiEnabled = st.aiEnabled, screeningOn = st.screeningOn, screeningRoleHeld = r.screening, dialerRoleHeld = r.dialer,
            screeningRoleAvailable = r.screeningAvail, dialerRoleAvailable = r.dialerAvail,
            sensitivity = st.sensitivity, readiness = rd,
            blockedToday = c[0], screenedToday = c[1], totalToday = c[2],
            micGranted = p.mic, contactsGranted = p.contacts,
            smsRoleHeld = r.sms, smsRoleAvailable = r.smsAvail, spamTextsToday = c[3],
            otpGuard = st.otpGuard, reportsMade = c[4], familyCount = fam, callerAudioBlocked = st.callerAudioBlocked,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShieldUiState())

    init { refreshReadiness() }

    fun setAiEnabled(v: Boolean) = viewModelScope.launch { settings.setAiEnabled(v) }
    fun setScreeningOn(v: Boolean) = viewModelScope.launch { settings.setScreeningOn(v) }
    fun setSensitivity(s: Sensitivity) = viewModelScope.launch { settings.setSensitivity(s) }
    fun setOtpGuard(v: Boolean) = viewModelScope.launch { settings.setOtpGuard(v) }

    /** Called on ON_RESUME: role / permission changes happen in system UI (role sheet or Settings › Default apps). */
    fun refresh(micGranted: Boolean, contactsGranted: Boolean) {
        rolesState.value = readRoles()
        permsState.value = Perms(micGranted, contactsGranted)
    }

    fun roleIntent(role: AppRole) = roles.requestIntent(role)

    fun refreshReadiness() = viewModelScope.launch {
        readinessState.value = readiness.check().toUi()
        packNote.value = voicePack.describe()
    }

    private fun readRoles() = Roles(
        roles.isHeld(AppRole.CALL_SCREENING), roles.isHeld(AppRole.DIALER),
        roles.isAvailable(AppRole.CALL_SCREENING), roles.isAvailable(AppRole.DIALER),
        roles.isHeld(AppRole.SMS), roles.isAvailable(AppRole.SMS),
    )

    private fun ReadinessReport.toUi() = ReadinessUi(
        tts = if (offlineTtsVoice) Check.OK else Check.WARN,
        stt = if (onDeviceStt) Check.OK else Check.WARN,
        model = when (spamModel) {
            LiteRtSpamModel.Status.READY -> Check.OK
            LiteRtSpamModel.Status.NOT_LOADED -> Check.PENDING
            else -> Check.WARN
        },
        database = if (databaseEncryptedAndOpen) Check.OK else Check.FAIL,
        ttsDetail = if (offlineTtsVoice) "Offline Android voice available (used only if the neural voice can't run)"
            else "No offline Android voice; only matters if the neural voice is unavailable",
        sttDetail = if (onDeviceStt) "On-device recogniser available" else "No on-device pack — voice-activity fallback will be used",
        modelDetail = when (spamModel) {
            LiteRtSpamModel.Status.READY -> "LiteRT · 14 metadata features · loaded"
            LiteRtSpamModel.Status.MISSING -> "Model asset missing — rules-only scoring"
            LiteRtSpamModel.Status.CONTRACT_MISMATCH -> "Feature contract mismatch — rules-only scoring"
            LiteRtSpamModel.Status.FAILED -> "Model failed to load — rules-only scoring"
            LiteRtSpamModel.Status.NOT_LOADED -> "Loading…"
        },
        databaseDetail = if (databaseEncryptedAndOpen) "SQLCipher AES-256 · key in " + when (keySecurity) {
            KeySecurityLevel.STRONGBOX -> "StrongBox"
            KeySecurityLevel.TEE -> "TEE"
            KeySecurityLevel.SOFTWARE -> "software keystore"
            null -> "Keystore"
        } else "Encrypted database unavailable",
    )
}
