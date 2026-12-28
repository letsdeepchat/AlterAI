package com.altercall.presentation.viewmodel

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.R
import com.altercall.ai.voicenote.VoiceNotePlayer
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.SmsBox
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.SmsRepository
import com.altercall.data.repository.VaultRepository
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.PhoneKey
import com.altercall.presentation.ui.model.ContactSuggestionUi
import com.altercall.presentation.ui.model.SecretVaultUi
import com.altercall.presentation.ui.model.VaultAppUi
import com.altercall.presentation.ui.model.VaultCallStatus
import com.altercall.presentation.ui.model.VaultCallUi
import com.altercall.presentation.ui.model.VaultContactUi
import com.altercall.presentation.ui.model.VaultConversationUi
import com.altercall.presentation.ui.model.VaultMessageUi
import com.altercall.presentation.ui.model.VaultNoteUi
import com.altercall.presentation.ui.model.VaultSection
import com.altercall.presentation.ui.model.VaultThreadUi
import com.altercall.presentation.ui.model.VoiceNoteUi
import com.altercall.presentation.ui.model.VoicePlaybackUi
import com.altercall.security.vault.VaultSecretStore
import com.altercall.security.vault.VaultSession
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * The secret vault (1.4.0), open only after the exact dialer code. Shows the private contacts with their calls and
 * texts, vault notes and app shortcuts. Everything is read from the encrypted databases; app icons and contact
 * matches are kept in memory only.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SecretVaultViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: VaultRepository,
    private val calls: CallLogRepository,
    private val sms: SmsRepository,
    private val code: VaultSecretStore,
    private val session: VaultSession,
    private val contacts: ContactsLookup,
    private val cc: CountryCodeProvider,
) : ViewModel() {

    val unlocked: StateFlow<Boolean> = session.unlocked

    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val section = MutableStateFlow(VaultSection.CONTACTS)
    private val openKey = MutableStateFlow<String?>(null)
    private val launchable = MutableStateFlow<List<VaultAppUi>?>(null)
    private val suggestions = MutableStateFlow<List<ContactSuggestionUi>>(emptyList())
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val countryCode by lazy { cc.callingCode() }

    private val numbers = vault.observeNumbers()
    private val privateCalls = vault.observePrivateCalls(calls)
    private val privateThreads = combine(sms.observeThreads(), vault.privateNumbers()) { list, p -> list.filter { p.hides(it.threadKey) } }

    private val conversation: Flow<VaultConversationUi?> = openKey.flatMapLatest { key ->
        if (key == null) flowOf(null)
        else combine(sms.observeThread(key), numbers) { msgs, nums ->
            VaultConversationUi(
                key, nameFor(key, nums) ?: key,
                msgs.filter { it.box != SmsBox.SCHEDULED }.map {
                    VaultMessageUi(it.id, it.body, outgoing = it.box != SmsBox.INBOX, timeLabel = timeLabel(it.timestamp))
                },
            )
        }
    }

    private val apps: Flow<List<VaultAppUi>> = vault.observeApps().map { list ->
        withContext(Dispatchers.IO) { list.filter { installed(it.packageName) }.map { VaultAppUi(it.packageName, it.label, icon(it.packageName)) } }
    }

    private data class Lists(val calls: List<VaultCallUi>, val threads: List<VaultThreadUi>, val contacts: List<VaultContactUi>)

    private val lists = combine(numbers, privateCalls, privateThreads, calls.observeVoiceNotes()) { nums, callRows, threadRows, notes ->
        val byCall = notes.associateBy { it.callId }
        Lists(
            calls = callRows.map { r -> r.toVaultUi(nameFor(r.e164, nums), byCall[r.id]?.let { VoiceNoteUi(it.durationMs, isNew = it.heardAt == null) }) },
            threads = threadRows.map { t -> VaultThreadUi(t.threadKey, nameFor(t.threadKey, nums) ?: t.address, t.snippet, timeLabel(t.lastAt), t.unread) },
            contacts = nums.map { n ->
                VaultContactUi(
                    n.number, n.name,
                    calls = callRows.count { PhoneKey.same(it.e164, n.number, countryCode) },
                    texts = threadRows.count { PhoneKey.same(it.threadKey, n.number, countryCode) },
                )
            },
        )
    }.flowOn(Dispatchers.Default)

    private val player = VoiceNotePlayer(context, viewModelScope)

    private data class Extras(val launchable: List<VaultAppUi>?, val suggestions: List<ContactSuggestionUi>, val conversation: VaultConversationUi?, val voice: VoicePlaybackUi?)

    private val extras = combine(launchable, suggestions, conversation, player.state) { l, s, c, v -> Extras(l, s, c, player.toUi(v)) }

    val state: StateFlow<SecretVaultUi> = combine(section, lists, vault.observeNotes(), apps, extras) { sec, l, notes, appList, x ->
        SecretVaultUi(
            section = sec,
            itemCount = l.contacts.size + notes.size + appList.size,
            verifiedLabel = code.verifiedAt.takeIf { it > 0 }?.let { context.getString(R.string.vault_verified_at, timeLabel(it)) }.orEmpty(),
            contacts = l.contacts, calls = l.calls, threads = l.threads,
            notes = notes.map { VaultNoteUi(it.id, it.title, it.body, timeLabel(it.updatedAt)) },
            apps = appList,
            conversation = x.conversation,
            launchable = x.launchable,
            suggestions = x.suggestions,
            voicePlayback = x.voice,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SecretVaultUi())

    // Locking the vault (or leaving Callion, which locks it) silences a voice note that is playing.
    init { viewModelScope.launch { session.unlocked.collect { if (!it) player.stop() } } }

    fun setSection(s: VaultSection) { section.value = s; openKey.value = null; player.pause() }
    fun lock() = session.lock()

    fun toggleVoiceNote(callId: Long) {
        if (!session.unlocked.value) return
        player.toggle(callId, load = { calls.voiceNoteAudio(callId)?.also { calls.markVoiceNoteHeard(callId) } },
            onMissing = { viewModelScope.launch { _events.send(context.getString(R.string.voice_note_missing)) } })
    }
    fun seekVoiceNote(callId: Long, positionMs: Long) = player.seek(callId, positionMs)
    override fun onCleared() { player.stop(); super.onCleared() }

    fun openThread(key: String) {
        openKey.value = key
        viewModelScope.launch { runCatching { sms.markThreadRead(key) } }
    }
    fun closeThread() { openKey.value = null }

    // ── Private contacts ──
    fun searchContacts(q: String) = viewModelScope.launch {
        val query = q.trim()
        suggestions.value = if (query.length < 2) emptyList() else withContext(Dispatchers.IO) {
            val p = vault.privateNumbers().first()
            contacts.search(query, limit = 6).filterNot { p.hides(it.number) }
                .distinctBy { PhoneKey.tail(it.number) }.map { ContactSuggestionUi(it.name, it.number) }
        }
    }

    fun addContact(name: String, number: String) = viewModelScope.launch {
        if (vault.addNumber(name, number)) _events.send(context.getString(R.string.vault_contact_added, name.ifBlank { number }))
        else _events.send(context.getString(R.string.guardian_manual_invalid))
        suggestions.value = emptyList()
    }

    fun removeContact(number: String) = viewModelScope.launch {
        vault.removeNumber(number)
        _events.send(context.getString(R.string.vault_contact_removed))
    }

    // ── Notes ──
    fun saveNote(id: Long, title: String, body: String) = viewModelScope.launch {
        if (title.isBlank() && body.isBlank()) return@launch
        vault.saveNote(id, title, body)
    }
    fun deleteNote(id: Long) = viewModelScope.launch { vault.deleteNote(id) }

    // ── App shortcuts ──
    /** Apps with a launcher icon (visible through the manifest's MAIN/LAUNCHER <queries> entry), loaded off the main thread. */
    fun loadLaunchable() = viewModelScope.launch {
        if (launchable.value != null) return@launch
        launchable.value = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(main, PackageManager.ResolveInfoFlags.of(0L))
            } else @Suppress("DEPRECATION") pm.queryIntentActivities(main, 0)
            found
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .filter { (pkg, _) -> pkg != context.packageName }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
                .map { (pkg, label) -> VaultAppUi(pkg, label, icon(pkg)) }
        }
    }

    fun addApp(app: VaultAppUi) = viewModelScope.launch {
        vault.addApp(app.packageName, app.label)
        _events.send(context.getString(R.string.vault_app_added, app.label))
    }

    fun removeApp(packageName: String) = viewModelScope.launch { vault.removeApp(packageName) }

    /** Opens the app. Leaving Callion locks the vault, so coming back needs the code again. */
    fun launch(packageName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent == null) { viewModelScope.launch { _events.send(context.getString(R.string.vault_app_missing)) }; return }
        runCatching { context.startActivity(intent) }.onFailure { viewModelScope.launch { _events.send(context.getString(R.string.vault_app_missing)) } }
    }

    private fun installed(pkg: String) = context.packageManager.getLaunchIntentForPackage(pkg) != null

    private fun icon(pkg: String): ImageBitmap? = icons[pkg] ?: runCatching {
        val px = (48 * context.resources.displayMetrics.density).toInt()
        context.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap()
    }.getOrNull()?.also { icons[pkg] = it }

    private fun nameFor(number: String?, nums: List<com.altercall.data.local.VaultNumberEntity>): String? =
        number?.let { n -> nums.firstOrNull { PhoneKey.same(it.number, n, countryCode) }?.name }

    private fun CallRecordEntity.toVaultUi(vaultName: String?, voiceNote: VoiceNoteUi?): VaultCallUi {
        val name = displayName?.takeIf { it.isNotBlank() } ?: vaultName
        val number = e164 ?: context.getString(R.string.vault_unknown_number)
        return VaultCallUi(
            id = id,
            title = name ?: number,
            subtitle = if (name != null) number else null,
            direction = direction,
            status = status(this),
            timeLabel = timeLabel(startedAt),
            durationLabel = durationMs.takeIf { it >= 1_000 }?.let(::durationLabel),
            summary = (note?.takeIf { it.isNotBlank() } ?: summary?.takeIf { it.isNotBlank() }),
            voiceNote = voiceNote,
        )
    }

    private fun status(r: CallRecordEntity): VaultCallStatus = when (r.outcome) {
        CallOutcome.MISSED -> VaultCallStatus.MISSED
        CallOutcome.DECLINED -> VaultCallStatus.DECLINED
        CallOutcome.BLOCKED -> VaultCallStatus.BLOCKED
        CallOutcome.AI_REJECTED -> VaultCallStatus.SCREENED_OUT
        CallOutcome.MESSAGE_TAKEN -> VaultCallStatus.MESSAGE
        CallOutcome.AI_REPLIED -> VaultCallStatus.AI_REPLIED
        CallOutcome.FAILED_OPEN -> VaultCallStatus.RANG
        CallOutcome.ALLOWED, CallOutcome.AI_ESCALATED, CallOutcome.USER_TOOK_OVER ->
            if (r.direction == CallDirection.OUTGOING) VaultCallStatus.OUTGOING else VaultCallStatus.ANSWERED
    }

    /** "9:41 AM" today, "Yesterday, 6:05 PM", else "12 Mar, 6:05 PM", in the phone's locale and 12/24-hour setting. */
    private fun timeLabel(at: Long): String {
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = at }
        val time = DateFormat.getTimeFormat(context).format(then.time)
        val sameYear = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
        val dayDiff = if (sameYear) now.get(Calendar.DAY_OF_YEAR) - then.get(Calendar.DAY_OF_YEAR) else Int.MAX_VALUE
        return when (dayDiff) {
            0 -> time
            1 -> context.getString(R.string.vault_time_yesterday, time)
            else -> DateUtils.formatDateTime(
                context, at,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME or
                    (if (sameYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR),
            )
        }
    }

    private fun durationLabel(ms: Long): String {
        val s = ms / 1_000
        return when {
            s >= 3_600 -> context.getString(R.string.vault_duration_h_min, s / 3_600, (s % 3_600) / 60)
            s >= 60 -> context.getString(R.string.vault_duration_min_s, s / 60, s % 60)
            else -> context.getString(R.string.vault_duration_s, s)
        }
    }
}
