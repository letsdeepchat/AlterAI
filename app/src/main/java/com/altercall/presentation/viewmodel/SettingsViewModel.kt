package com.altercall.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.domain.AnnounceMode
import com.altercall.domain.AnswerGesture
import com.altercall.domain.ContactSort
import com.altercall.domain.NameFormat
import com.altercall.domain.RuleType
import com.altercall.domain.Sensitivity
import com.altercall.presentation.ui.model.CallSettingsUi
import com.altercall.presentation.ui.model.RETENTION_CHOICES
import com.altercall.presentation.ui.model.SettingId
import com.altercall.presentation.ui.model.TrashItemUi
import com.altercall.presentation.ui.screens.BlockedNumberUi
import com.altercall.sms.SmsProviderBridge
import com.altercall.telecom.AppRole
import com.altercall.telecom.OutgoingCalls
import com.altercall.telecom.RoleHelper
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Phone settings hub, Messages settings, Block & filter and Recently deleted.
 * Rows that open Android's own settings are handled by AppNavHost (they need the Activity).
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val rules: RuleRepository,
    private val calls: CallLogRepository,
    private val sms: SmsRepository,
    private val roles: RoleHelper,
    private val cc: CountryCodeProvider,
    private val outgoing: OutgoingCalls,
    private val bridge: SmsProviderBridge,
    private val contacts: com.altercall.data.repository.ContactsLookup,
) : ViewModel() {

    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private val smsRole = MutableStateFlow(roles.isHeld(AppRole.SMS))
    private val voicemail = MutableStateFlow<String?>(null)
    private val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private val blockRules = rules.rules.map { list -> list.filter { it.type == RuleType.BLOCK || it.type == RuleType.PREFIX_BLOCK } }

    val state: StateFlow<CallSettingsUi> = combine(
        settings.settings, blockRules, calls.observeCount(), sms.observeSpamSince(0L),
        combine(smsRole, voicemail) { a, b -> a to b },
    ) { s, blocked, callCount, spam, (held, vm) ->
        CallSettingsUi(
            filterSpam = s.aiEnabled, screenCalls = s.screeningOn, showSpamId = s.showSpamId, sensitivity = s.sensitivity,
            assistedDialing = s.assistedDialing, homeCountry = cc.callingCode(),
            keepTranscripts = s.keepTranscripts, retentionDays = s.retentionDays,
            announce = s.announce, flipToSilence = s.flipToSilence, gesture = s.gesture,
            dialpadTones = s.dialpadTones, dialpadVibration = s.dialpadVibration, vibrateForCalls = s.vibrateForCalls,
            quickResponses = s.quickResponses, contactSort = s.contactSort, nameFormat = s.nameFormat,
            blockedCount = blocked.size, callCount = callCount, voicemailNumber = vm, appVersion = version,
            smsRoleHeld = held, spamTexts = spam, fontSize = s.fontSize, elderMode = s.elderMode,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CallSettingsUi(appVersion = version))

    val blocked: StateFlow<List<BlockedNumberUi>> = blockRules.map { list ->
        list.sortedByDescending { it.createdAt }.map { BlockedNumberUi(it.id, it.pattern, it.label, it.type == RuleType.PREFIX_BLOCK) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trash: StateFlow<List<TrashItemUi>> = sms.observeTrash().map { rows ->
        val now = System.currentTimeMillis()
        val names = withContext(Dispatchers.IO) { rows.associate { it.threadKey to (contacts.match(it.address)?.displayName ?: it.address) } }
        rows.map { r ->
            val left = (SmsRepository.TRASH_DAYS - ((now - r.deletedAt) / 86_400_000L).toInt()).coerceAtLeast(0)
            TrashItemUi(r.threadKey, names[r.threadKey] ?: r.address, r.snippet, r.count, MessagesViewModel.timeLabel(r.deletedAt), left)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun refresh() {
        smsRole.value = roles.isHeld(AppRole.SMS)
        viewModelScope.launch { voicemail.value = withContext(Dispatchers.IO) { outgoing.voicemailNumber() } }
        viewModelScope.launch { runCatching { sms.purgeTrash() } }
    }

    /** Settings › Font size: saved at once; every screen rescales without a restart (AppTextScale). */
    fun setFontSize(p: com.altercall.domain.FontSizePreset) = viewModelScope.launch { settings.setFontSize(p) }

    fun toggle(id: String, on: Boolean) = viewModelScope.launch {
        when (id) {
            SettingId.SHOW_SPAM_ID -> settings.setShowSpamId(on)
            SettingId.FILTER_SPAM -> settings.setAiEnabled(on)
            SettingId.SCREEN_CALLS -> settings.setScreeningOn(on)
            SettingId.ASSISTED -> settings.setAssistedDialing(on)
            SettingId.KEEP_TRANSCRIPTS -> settings.setKeepTranscripts(on)
            SettingId.FLIP -> settings.setFlipToSilence(on)
            SettingId.VIBRATE_CALLS -> settings.setVibrateForCalls(on)
            SettingId.DTMF_TONES -> settings.setDialpadTones(on)
            SettingId.DTMF_VIBRATE -> settings.setDialpadVibration(on)
        }
    }

    fun choose(id: String, index: Int) = viewModelScope.launch {
        when (id) {
            SettingId.SENSITIVITY -> Sensitivity.entries.getOrNull(index)?.let { settings.setSensitivity(it) }
            SettingId.RETENTION -> RETENTION_CHOICES.getOrNull(index)?.let { settings.setRetentionDays(it) }
            SettingId.SORT -> ContactSort.entries.getOrNull(index)?.let { settings.setContactSort(it) }
            SettingId.NAME_FORMAT -> NameFormat.entries.getOrNull(index)?.let { settings.setNameFormat(it) }
            SettingId.GESTURE -> AnswerGesture.entries.getOrNull(index)?.let { settings.setGesture(it) }
            SettingId.ANNOUNCE -> AnnounceMode.entries.getOrNull(index)?.let { settings.setAnnounce(it) }
        }
    }

    fun setQuickResponses(list: List<String>) = viewModelScope.launch { settings.setQuickResponses(list); _events.send("Quick responses saved") }

    /** In-app actions. Returns false when the id needs the Activity (AppNavHost handles it). */
    fun action(id: String): Boolean {
        when (id) {
            SettingId.CLEAR_HISTORY -> viewModelScope.launch {
                withContext(Dispatchers.IO) { calls.clearAll() }
                _events.send("Call history cleared")
            }
            SettingId.DELETE_SPAM -> viewModelScope.launch { val n = sms.deleteSpamThreads(); _events.send("Deleted $n spam messages") }
            SettingId.IMPORT -> viewModelScope.launch {
                if (!roles.isHeld(AppRole.SMS)) { _events.send("Set Callion as your SMS app first"); return@launch }
                _events.send("Importing from Android's SMS store…")
                val r = runCatching { withContext(Dispatchers.IO) { bridge.importAll() } }
                _events.send(r.fold({ "Imported $it messages into the encrypted store" }, { "Import failed: ${it.message}" }))
            }
            SettingId.EXPORT -> viewModelScope.launch {
                if (!roles.isHeld(AppRole.SMS)) { _events.send("Only the default SMS app can write to Android's SMS store"); return@launch }
                val r = runCatching { withContext(Dispatchers.IO) { bridge.exportAll() } }
                _events.send(r.fold({ "Copied $it messages (those copies aren't encrypted by Callion)" }, { "Export failed: ${it.message}" }))
            }
            else -> return false
        }
        return true
    }

    fun canCall() = outgoing.canPlace()
    fun callVoicemail() { if (!outgoing.placeVoicemail()) viewModelScope.launch { _events.send("Couldn't call voicemail") } }

    // ── Block & filter ──
    fun block(raw: String) = viewModelScope.launch {
        val pattern = cc.normalize(raw)
        if (pattern == null) { _events.send("That doesn't look like a phone number"); return@launch }
        rules.add(RuleType.BLOCK, pattern, null)
        _events.send("Blocked $pattern for calls and texts")
    }

    fun unblock(b: BlockedNumberUi) = viewModelScope.launch { rules.remove(b.id); _events.send("Unblocked ${b.pattern}") }

    // ── Recently deleted ──
    fun restore(t: TrashItemUi) = viewModelScope.launch { sms.restoreThread(t.key); _events.send("Restored ${t.title}") }
    fun deleteForever(t: TrashItemUi) = viewModelScope.launch { sms.deleteForever(t.key); _events.send("Deleted for good") }
    fun emptyTrash() = viewModelScope.launch { sms.emptyTrash(); _events.send("Recently deleted is empty") }
}
