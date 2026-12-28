package com.altercall.presentation.ui.model

import com.altercall.ai.LiveScreeningState
import com.altercall.ai.sms.SmsLabel
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.domain.Speaker
import com.altercall.search.SearchIndex
import com.altercall.search.SearchQuery

/** UI state models. Pure Kotlin so screens are previewable/renderable without Android. */

/** Bottom-bar order, left to right. Dialer sits in the centre and is the start destination (AppNavHost). */
enum class Tab(val label: String) { MESSAGES("Messages"), SHIELD("Shield"), DIALER("Dialer"), RULES("Rules"), VAULT("Vault") }

/** One entry of a header's three-dot menu. */
data class HeaderAction(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

enum class Check { OK, WARN, FAIL, PENDING }

data class ReadinessUi(
    val tts: Check = Check.PENDING,
    val stt: Check = Check.PENDING,
    val model: Check = Check.PENDING,
    val database: Check = Check.PENDING,
    val ttsDetail: String = "Checking…",
    val sttDetail: String = "Checking…",
    val modelDetail: String = "Checking…",
    val databaseDetail: String = "Checking…",
    val neural: Check = Check.PENDING,
    val neuralDetail: String = "Verifying model integrity…",
)

data class ShieldUiState(
    val aiEnabled: Boolean = true,
    /** The global call-screening switch (aiEnabled and the call toggle): unknown callers talk to the AI first. */
    val screeningOn: Boolean = true,
    val screeningRoleHeld: Boolean = false,
    val dialerRoleHeld: Boolean = false,
    val screeningRoleAvailable: Boolean = true,
    val dialerRoleAvailable: Boolean = true,
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val readiness: ReadinessUi = ReadinessUi(),
    val blockedToday: Int = 0,
    val screenedToday: Int = 0,
    val totalToday: Int = 0,
    val micGranted: Boolean = true,
    val contactsGranted: Boolean = true,
    val smsRoleHeld: Boolean = false,
    val smsRoleAvailable: Boolean = true,
    val spamTextsToday: Int = 0,
    val otpGuard: Boolean = true,
    val reportsMade: Int = 0,
    /** Who rings straight through in Strict: family and guardians together. Null while loading. */
    val familyCount: Int? = null,
    /** Android gave the AI no sound from the last caller it tried to record. */
    val callerAudioBlocked: Boolean = false,
) {
    val protectionLevel: String get() = when {
        !aiEnabled -> "Paused"
        dialerRoleHeld -> "Full AI handler"
        screeningRoleHeld -> "Screening only"
        else -> "Setup needed"
    }
}

data class CallItemUi(
    val id: Long,
    val title: String,
    val number: String?,
    val timeLabel: String,
    val decision: ScreeningDecision,
    val outcome: CallOutcome,
    val riskScore: Double,
    val intent: CallerIntent?,
    val reason: String,
    val summary: String?,
    val durationLabel: String? = null,
    val direction: CallDirection = CallDirection.INCOMING,
    /** The number was a saved contact when the call happened. */
    val isContact: Boolean = false,
    /** Short time for the compact row ("2:41 PM", "Yesterday"). */
    val shortTime: String = timeLabel,
    /** The duration to the minute, for the compact row. */
    val shortDuration: String? = durationLabel,
    /** What the user typed in the call screen's Note during this call. */
    val note: String? = null,
    val startedAt: Long = 0L,
    /** The recording this caller left with the AI. */
    val voiceNote: VoiceNoteUi? = null,
)

/** A voice note on a call: how long it is, and whether it hasn't been played yet. */
data class VoiceNoteUi(val durationMs: Long, val isNew: Boolean = false) {
    val length: String get() = clock(durationMs)
    companion object {
        fun clock(ms: Long): String = ((ms + 500) / 1000).let { "%d:%02d".format(it / 60, it % 60) }
    }
}

/** The voice note being played or paused, for the player's button, bar and time. */
data class VoicePlaybackUi(val callId: Long, val playing: Boolean, val positionMs: Long, val durationMs: Long)

data class TurnUi(val speaker: Speaker, val text: String, val timeLabel: String, val intent: CallerIntent? = null)

/**
 * Call-history pills. "Voice notes" = callers who left the AI a recording. "Recordings" = every call the AI screened,
 * with its on-device transcript, which can be replayed aloud (the conversation itself is never recorded).
 */
enum class ActivityFilterUi(val label: String) {
    ALL("All"), MISSED("Missed"), VOICE_NOTES("Voice notes"), CONTACTS("Contacts"), NON_SPAM("Non-spam"), SPAM("Spam"), RECORDINGS("Recordings"),
}

fun isSpamOutcome(o: CallOutcome) = o == CallOutcome.BLOCKED || o == CallOutcome.AI_REJECTED

/** The Dialer's call-log filter. Pure, so it is unit-tested. */
fun matchesCallFilter(item: CallItemUi, filter: ActivityFilterUi): Boolean = when (filter) {
    ActivityFilterUi.ALL -> true
    ActivityFilterUi.MISSED -> item.direction != CallDirection.OUTGOING && item.outcome == CallOutcome.MISSED
    ActivityFilterUi.VOICE_NOTES -> item.voiceNote != null
    ActivityFilterUi.CONTACTS -> item.isContact
    ActivityFilterUi.NON_SPAM -> !isSpamOutcome(item.outcome)
    ActivityFilterUi.SPAM -> isSpamOutcome(item.outcome)
    ActivityFilterUi.RECORDINGS -> item.decision == ScreeningDecision.SCREEN_WITH_AI
}

data class ActivityUiState(
    val filter: ActivityFilterUi = ActivityFilterUi.ALL,
    val items: List<CallItemUi> = emptyList(),
    val expandedId: Long? = null,
    val transcript: List<TurnUi> = emptyList(),
    val vaultLocked: Boolean = false,
    /** Call whose screened conversation is being replayed aloud. */
    val playingId: Long? = null,
    /** The voice note being played or paused. */
    val voicePlayback: VoicePlaybackUi? = null,
    /** Voice notes nobody has played yet, for the filter pill's count. */
    val newVoiceNotes: Int = 0,
    /** Settings › Caller ID & spam › See caller and spam ID. */
    val showSpamId: Boolean = true,
    val missedCount: Int = 0,
    /** Explainable risk for the expanded call (Scam Guard). Null for outgoing calls. */
    val risk: com.altercall.ai.guard.RiskExplanation? = null,
    /** Copilot: summary and action items for the expanded call, from its note and screened transcript. */
    val copilot: com.altercall.ai.copilot.CallSummary? = null,
)

data class ContactUi(val id: Long, val name: String, val number: String, val photoUri: String? = null)

/** What the Dialer's search looks through. Contacts and past calls are always listed apart, never mixed. */
enum class SearchScope(val label: String) { ALL("All"), CONTACTS("Contacts"), CALLS("Call history") }

/** The Dialer's search results. Every match is kept; the screen draws only the rows in view. */
data class DialerSearchUi(
    /** The query these results are for (the search field may already be a letter further). */
    val query: String = "",
    val scope: SearchScope = SearchScope.ALL,
    /** Best match first. With nothing typed yet, the whole address book. */
    val contacts: List<ContactUi> = emptyList(),
    /** Newest first. */
    val calls: List<CallItemUi> = emptyList(),
    val contactsPermission: Boolean = true,
) {
    fun count(s: SearchScope): Int? = if (query.isBlank()) null else when (s) {
        SearchScope.ALL -> null
        SearchScope.CONTACTS -> contacts.size
        SearchScope.CALLS -> calls.size
    }
}

/** One search over both lists. Pure and fast enough to run on every keystroke (see SearchIndex). */
fun searchDialer(typed: String, scope: SearchScope, contacts: SearchIndex<ContactUi>, calls: SearchIndex<CallItemUi>, contactsPermission: Boolean = true): DialerSearchUi {
    val q = SearchQuery.of(typed)
    return DialerSearchUi(typed.trim(), scope, contacts.ranked(q), calls.matches(q), contactsPermission)
}

enum class PickerTab(val label: String) { CONTACTS("Contacts"), GROUPS("Groups") }

/** A group for bulk messaging: one created in Callion, or one of the phone's contact labels (read-only). */
data class ContactGroupUi(val id: String, val name: String, val members: List<ContactUi>, val deviceLabel: Boolean = false)

/** New message › + › contact picker sheet (Contacts and Groups tabs, multi-select). */
data class ContactPickerUi(
    val query: String = "",
    val contacts: List<ContactUi> = emptyList(),
    val total: Int = 0,
    val loading: Boolean = true,
    /** READ_CONTACTS isn't granted: the sheet offers to ask for it. */
    val needsPermission: Boolean = false,
    val tab: PickerTab = PickerTab.CONTACTS,
    /** Numbers ticked in the sheet (not yet added to the To: field). */
    val selected: Set<String> = emptySet(),
    val groups: List<ContactGroupUi> = emptyList(),
    /** False when one contact is picked (share a contact, add a number to a contact). */
    val multi: Boolean = true,
    val title: String = "Add recipients",
)

/**
 * Picker search: by any part of the name (case-insensitive), or by digits anywhere in the number
 * ignoring spaces, dashes, "+91" or a leading 0, so "98765", "+91 98765" and "098765" all match.
 */
fun filterContacts(all: List<ContactUi>, query: String): List<ContactUi> {
    val q = query.trim()
    if (q.isEmpty()) return all
    val digits = q.filter(Char::isDigit)
    val numeric = digits.isNotEmpty() && q.all { it.isDigit() || it in "+-() " }
    return if (numeric) {
        val needle = digits.removePrefix("91").takeIf { q.startsWith("+") && it.isNotEmpty() } ?: digits.trimStart('0').ifEmpty { digits }
        all.filter { c -> c.number.filter(Char::isDigit).contains(needle) }
    } else {
        all.filter { c -> c.name.contains(q, ignoreCase = true) }
    }
}

data class DialerUiState(
    val input: String = "",
    val contacts: List<ContactUi> = emptyList(),
    val contactsPermission: Boolean = true,
    val isEmergency: Boolean = false,
    /** The typed number already belongs to this contact ("Add to a contact" is then hidden). */
    val inputContact: String? = null,
)

data class RuleUi(val id: Long, val type: RuleType, val pattern: String, val label: String?)

data class RulesUiState(
    val rules: List<RuleUi> = emptyList(),
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val userName: String = "",
    val greeting: String = "",
    val retentionDays: Int = 30,
    val biometricLock: Boolean = false,
    val voice: VoiceUi = VoiceUi(),
    /** 1.3.0 AI receptionist rules. */
    val receptionist: com.altercall.ai.receptionist.ReceptionistRules = com.altercall.ai.receptionist.ReceptionistRules.DEFAULT,
)

data class VoiceOptionUi(val id: String, val label: String, val description: String, val group: String)

data class VoiceUi(
    val options: List<VoiceOptionUi> = emptyList(),
    val selectedId: String = "kokoro:af_heart",
    val speed: Float = 1.0f,
    /** e.g. "Kokoro-82M · ready" / "Piper VITS · fast fallback" / "System voice (fallback)". */
    val engineLabel: String = "Checking voice engine…",
    val engineDetail: String = "",
    val engineCheck: Check = Check.PENDING,
    /** What the selected chip plays as on this phone, e.g. "Piper · VCTK p300 · American female". */
    val playsAs: String? = null,
    val preview: VoicePreviewUi = VoicePreviewUi(),
    val importing: Boolean = false,
    /** A problem the user should know about even when not previewing (e.g. the last call used the system voice). */
    val warning: String? = null,
) {
    val previewing: Boolean get() = preview.phase == VoicePreviewUi.Phase.LOADING || preview.phase == VoicePreviewUi.Phase.PLAYING
}

/** Rules › Voice style › Preview (1.4.0): loading, playing (Stop) or a readable error. Never a silent default voice. */
data class VoicePreviewUi(
    val phase: Phase = Phase.IDLE,
    /** The chip being previewed, e.g. "Bella". */
    val voiceLabel: String = "",
    /** ERROR: why it can't play. PLAYING: what it plays as. */
    val message: String? = null,
) {
    enum class Phase { IDLE, LOADING, PLAYING, ERROR }
}

/** How Callion can reach text messages, in words the Vault tab can show. */
enum class SmsAccessUi { ROLE_ONLY, OUTSIDE_ROLE, NONE }

/** Where the master key lives, from the most to the least protected. */
enum class KeyStorageUi { STRONGBOX, SECURE_HARDWARE, SOFTWARE, UNKNOWN }

/**
 * The Vault tab's privacy check, measured live. Semantic values only: the screen words them (1.4.0), so no raw flag,
 * cipher name or byte dump reaches the user.
 */
data class PrivacyUi(
    val txBytes: Long? = 0,
    val rxBytes: Long? = 0,
    val internetDeclared: Boolean = false,
    val sms: SmsAccessUi = SmsAccessUi.NONE,
    val callLogDeclared: Boolean = false,
    val keyStorage: KeyStorageUi = KeyStorageUi.SECURE_HARDWARE,
    val retentionDays: Int = 30,
) {
    /** SMS access is fine unless it exists without the SMS role. */
    val smsOk: Boolean get() = sms != SmsAccessUi.OUTSIDE_ROLE
}

data class SimulatorUiState(
    val running: Boolean = false,
    val live: LiveScreeningState = LiveScreeningState(),
    val micGranted: Boolean = true,
    /** The voice note you left while playing the caller. Kept in memory for playing back, never stored. */
    val voiceNote: VoiceNoteUi? = null,
    val voicePlayback: VoicePlaybackUi? = null,
)

data class VaultUiState(
    val privacy: PrivacyUi = PrivacyUi(),
    val simulator: SimulatorUiState = SimulatorUiState(),
    val wiping: Boolean = false,
)

enum class InCallPhase { RINGING, DIALING, ACTIVE, HOLDING, AI_SCREENING, AI_ESCALATED, ENDED }

data class InCallUiState(
    val label: String = "",
    val number: String? = null,
    val phase: InCallPhase = InCallPhase.ENDED,
    val elapsedLabel: String = "",
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val riskScore: Double? = null,
    val reason: String? = null,
    val summary: String? = null,
    val live: LiveScreeningState? = null,
    /** Settings › Incoming call gesture. */
    val gesture: com.altercall.domain.AnswerGesture = com.altercall.domain.AnswerGesture.TAP,
    /** Settings › Quick responses, offered under "Message" while ringing. */
    val quickResponses: List<String> = emptyList(),
    /** Settings › Caller ID & spam › See caller and spam ID. */
    val showSpamId: Boolean = true,
    /** Offline caller ID for non-contacts: "Name from your network", "1600 series", "Introduced as Ravi · Delivery…". */
    val callerInfo: List<String> = emptyList(),
    /** Other calls (usually the one on hold), shown as a bar above this one. */
    val otherCalls: List<OtherCallUi> = emptyList(),
    /** People in this conference call. */
    val participants: List<ConferenceMemberUi> = emptyList(),
    val canSwap: Boolean = false,
    val canMerge: Boolean = false,
    val canAddCall: Boolean = false,
    /** This call is ringing while you're on a call with [waitingBehind]: Hold & answer / End & answer. */
    val waitingBehind: String? = null,
    /** Dual-SIM "Ask every time": pick the SIM to place this call from. */
    val sims: List<SimOptionUi> = emptyList(),
    /** Scam Guard: live explainable risk while the AI screens this caller. */
    val risk: com.altercall.ai.guard.RiskExplanation? = null,
    /** Scam Guard is watching for OTP / UPI texts during this call with an unknown number. */
    val guardWatching: Boolean = false,
    // ── 1.2.0 call screen ──
    /** A Bluetooth headset or car kit can take the call, and whether it has it now. */
    val bluetoothAvailable: Boolean = false,
    val bluetoothOn: Boolean = false,
    /** The headset's name where Android shares it (API 34+); the button says "Bluetooth" otherwise. */
    val bluetoothName: String? = null,
    /** The other party is a saved contact (⋮ offers View contact instead of Add to contacts and Block). */
    val known: Boolean = false,
    /** Copilot: "Likely delivery" before anyone speaks, and the clue behind it. */
    val predicted: String? = null,
    val predictedWhy: String? = null,
    /** ⋮ › Note: what the user has typed during this call, which call that is, and whether it's saved yet. */
    val note: String? = null,
    val noteKey: Long = 0,
    val noteSave: NoteSaveUi = NoteSaveUi.IDLE,
)

enum class NoteSaveUi { IDLE, SAVING, SAVED, FAILED }

/** A note from an earlier call, listed under the one being typed (1.5.0). */
data class RecentNoteUi(
    val callId: Long,
    val who: String,
    val timeLabel: String,
    val text: String,
    /** From a call with the person on the line now, so it comes first. */
    val thisCaller: Boolean = false,
)

/** Recent notes in the call screen. [locked]: the phone is locked, so they stay hidden until it's unlocked. */
data class RecentNotesUi(val notes: List<RecentNoteUi> = emptyList(), val locked: Boolean = false, val loading: Boolean = false)

data class OtherCallUi(val label: String, val status: String)
data class ConferenceMemberUi(val key: Long, val label: String, val canSeparate: Boolean, val canEnd: Boolean)
data class SimOptionUi(val id: String, val label: String)

// ───────────────────────────── Messages ─────────────────────────────

/** Messages filters; the middle ones are the 1.1.0 smart folders (see InboxCategorizer). */
enum class MessagesFilterUi(val label: String, val category: com.altercall.ai.inbox.InboxCategory? = null) {
    ALL("All"),
    PERSONAL("Personal", com.altercall.ai.inbox.InboxCategory.PERSONAL),
    TRANSACTIONS("Transactions", com.altercall.ai.inbox.InboxCategory.TRANSACTIONS),
    OTP("OTPs", com.altercall.ai.inbox.InboxCategory.OTP),
    UPDATES("Updates", com.altercall.ai.inbox.InboxCategory.UPDATES),
    PROMOTIONS("Offers", com.altercall.ai.inbox.InboxCategory.PROMOTIONS),
    SPAM("Spam", com.altercall.ai.inbox.InboxCategory.SPAM),
    SCHEDULED("Scheduled"),
    FAVOURITES("Favourites"),
}

/** A "Needs you" card at the top of Messages: a bill due soon, or a text waiting for a reply. */
data class NudgeUi(val key: String, val bill: Boolean, val title: String, val detail: String, val threadKey: String)

data class ThreadItemUi(
    val key: String,
    val title: String,
    val subtitle: String?,
    val snippet: String,
    val timeLabel: String,
    val unread: Int,
    val label: SmsLabel?,
    val scheduled: Int,
    val isBusiness: Boolean,
    val outgoingLast: Boolean,
    val favourite: Boolean = false,
    /** Smart folder (1.1.0). */
    val category: com.altercall.ai.inbox.InboxCategory = com.altercall.ai.inbox.InboxCategory.PERSONAL,
)

data class MessagesUiState(
    val filter: MessagesFilterUi = MessagesFilterUi.ALL,
    val query: String = "",
    val searching: Boolean = false,
    val threads: List<ThreadItemUi> = emptyList(),
    val roleHeld: Boolean = false,
    val roleAvailable: Boolean = true,
    val totalUnread: Int = 0,
    val spamCount: Int = 0,
    val scheduledCount: Int = 0,
    val busy: String? = null,
    val favouriteCount: Int = 0,
    /** Edit / Manage mode: threads ticked for bulk delete / read / unread / favourite. */
    val selecting: Boolean = false,
    val selected: Set<String> = emptySet(),
    // ── Smart inbox (1.1.0) ──
    val nudges: List<NudgeUi> = emptyList(),
    /** Conversations per smart folder; empty folders are hidden from the filter row. */
    val folderCounts: Map<MessagesFilterUi, Int> = emptyMap(),
    /** Unread per smart folder, shown on its pill. */
    val folderUnread: Map<MessagesFilterUi, Int> = emptyMap(),
    /** "Driving auto-reply is on until 7:00 PM" while a rule is active. */
    val autoReplyNow: String? = null,
)

/** Messages › Money: one debit or credit read from a bank, card, UPI or wallet text. */
data class MoneyTxnUi(
    val id: Long,
    val threadKey: String,
    val title: String,
    val subtitle: String,
    val amount: String,
    val credit: Boolean,
    val dateLabel: String,
)

/** Where the money went: one payee and its share of the month's spending. */
data class PayeeUi(val name: String, val amount: String, val fraction: Float, val count: Int)

data class MoneyUiState(
    val loading: Boolean = true,
    /** "Dec 2026", newest first; only months that have transactions. */
    val months: List<String> = emptyList(),
    val month: Int = 0,
    val spent: String = "₹0",
    val received: String = "₹0",
    val spentCount: Int = 0,
    val receivedCount: Int = 0,
    val payees: List<PayeeUi> = emptyList(),
    val txns: List<MoneyTxnUi> = emptyList(),
    /** Texts scanned (inbound, not spam, last 3 months), to explain an empty screen. */
    val scanned: Int = 0,
)

/** Messages › Auto-replies & reminders. */
data class AutoReplyUi(
    val id: Long,
    val name: String,
    val message: String,
    val schedule: String,
    val triggers: String,
    val enabled: Boolean,
    val activeNow: Boolean,
)

data class AutoRepliesUiState(
    val rules: List<AutoReplyUi> = emptyList(),
    /** Presets not yet added (by name). */
    val presets: List<String> = emptyList(),
    val reminders: Boolean = true,
    val repliesToday: Int = 0,
    val canSend: Boolean = true,
)

/** The rule being edited in the Auto-replies dialog. Minutes are counted from midnight; days bit 0 = Monday. */
data class AutoReplyDraft(
    val id: Long = 0,
    val name: String = "",
    val message: String = "",
    val startMinute: Int = 18 * 60,
    val endMinute: Int = 19 * 60,
    val days: Int = 0b0011111,
    val missedCalls: Boolean = true,
    val texts: Boolean = true,
    val contactsOnly: Boolean = true,
    val enabled: Boolean = true,
)

/** Shield › Family safety (1.3.0). */
data class GuardianUi(val number: String, val name: String)

data class FamilyUiState(
    /** 1.5.0: who rings straight through in Strict, picked by the user. The guardians below count as well. */
    val family: List<GuardianUi> = emptyList(),
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val elderMode: Boolean = false,
    val guardianAlerts: Boolean = true,
    val guardians: List<GuardianUi> = emptyList(),
    /** Callion holds the SMS role, so it can text guardians. */
    val canSend: Boolean = true,
    /** The name the alert uses; blank until the user sets one. */
    val ownerName: String = "",
    /** What a guardian would receive, word for word. */
    val preview: String = "",
    /** "Last alert: Today, 6:14 PM, to Rahul". */
    val lastAlert: String? = null,
)

/** Messages › Backup & restore (1.3.0). */
data class BackupUiState(
    /** "1,234 texts in 56 conversations". */
    val onPhone: String = "",
    val busy: Boolean = false,
    /** What busy is doing: "Encrypting…", "Restoring…". */
    val busyLabel: String = "",
    /** The last result, shown in a card until the screen closes. */
    val result: String? = null,
    val resultOk: Boolean = true,
)

/** A contact offered while adding a guardian. */
data class ContactSuggestionUi(val name: String, val number: String)

/** Whether the guardian picker can read the address book, and what to show when it can't. */
enum class ContactsAccess {
    /** Not checked yet: nothing is drawn for a frame. */
    UNKNOWN,
    GRANTED,
    /** Not granted and Android shows no rationale: first visit (the system dialog is about to open). */
    ASK,
    /** Denied once: explain why before asking again. */
    RATIONALE,
    /** Denied with "Don't ask again" (or by policy): only App settings can turn it on. */
    BLOCKED,
}

data class PickedGuardianUi(val key: String, val name: String, val number: String)

/** What the contact picker fills: the people Scam Guard texts, or the family who ring through in Strict (1.5.0). */
enum class PickKind { GUARDIAN, FAMILY }

/** Shield › Family safety › Choose guardians or Choose family: a multi-select contact picker. */
data class GuardianPickerUi(
    val kind: PickKind = PickKind.GUARDIAN,
    val access: ContactsAccess = ContactsAccess.UNKNOWN,
    val loading: Boolean = false,
    val query: String = "",
    /** Contacts matching [query], each with its numbers. */
    val contacts: List<com.altercall.ai.guard.PickableContact> = emptyList(),
    /** Contacts with a phone number on the phone, before the search. */
    val totalContacts: Int = 0,
    /** In the order they were ticked; shown as removable chips. */
    val selected: List<PickedGuardianUi> = emptyList(),
    /** The most this list can hold, and the room left before this selection. */
    val max: Int = com.altercall.ai.guard.GuardianAlerts.MAX_GUARDIANS,
    val remaining: Int = max,
    val saving: Boolean = false,
) {
    val selectedKeys: Set<String> get() = selected.mapTo(HashSet()) { it.key }
    val full: Boolean get() = selected.size >= remaining
}

/** Messages › Recently deleted. */
data class TrashItemUi(val key: String, val title: String, val snippet: String, val count: Int, val deletedLabel: String, val daysLeft: Int)

enum class MessageStatusUi { RECEIVED, SENDING, SENT, DELIVERED, FAILED, SCHEDULED, MMS }

data class MessageUi(
    val id: Long,
    val body: String,
    val timeLabel: String,
    val outgoing: Boolean,
    val status: MessageStatusUi,
    val dayLabel: String? = null,
    /** 1.0.9: the code in [body] is hidden by the OTP-on-call guard until the user reveals it. */
    val guarded: Boolean = false,
)

enum class ScheduleOption(val label: String) { IN_1_HOUR("In 1 hour"), TONIGHT("Tonight, 8:00 PM"), TOMORROW_MORNING("Tomorrow, 9:00 AM"), CUSTOM("Pick date & time…") }

data class ThreadUiState(
    val key: String? = null,
    val title: String = "",
    val subtitle: String? = null,
    val messages: List<MessageUi> = emptyList(),
    val label: SmsLabel? = null,
    val labelReason: String? = null,
    val roleHeld: Boolean = true,
    val isBusiness: Boolean = false,
    val canCall: Boolean = true,
    /** New conversation: recipient being typed + live contact suggestions. */
    val isNew: Boolean = false,
    val recipient: String = "",
    val suggestions: List<ContactUi> = emptyList(),
    val draft: String = "",
    /** New message: recipients added as chips (bulk send goes to each separately). */
    val recipients: List<ContactUi> = emptyList(),
    /** 1.0.9 Explainable Risk Index for the latest incoming message; null when there's nothing to explain. */
    val risk: com.altercall.ai.guard.RiskExplanation? = null,
    /** 1.0.9: the sender ID is a registered header of a known organisation ("HDFC Bank"). */
    val knownSender: String? = null,
    /** Reports made from Callion so far (shown in the report sheet). */
    val reportsMade: Int = 0,
    /** 1.3.0: suggested replies to the last personal text, worked out on the phone. Empty when there's nothing to suggest. */
    val quickReplies: List<String> = emptyList(),
)
