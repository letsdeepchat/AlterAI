package com.altercall.presentation.ui.model

import androidx.compose.ui.graphics.ImageBitmap
import com.altercall.domain.CallDirection

/** The secret vault's sections (1.4.0). */
enum class VaultSection { CONTACTS, CALLS, MESSAGES, NOTES, APPS }

/** How a vaulted call ended, as a short coloured pill. */
enum class VaultCallStatus { ANSWERED, OUTGOING, MISSED, DECLINED, BLOCKED, SCREENED_OUT, MESSAGE, AI_REPLIED, RANG }

data class VaultContactUi(val number: String, val name: String, val calls: Int, val texts: Int)

/** One vaulted call: everything already formatted for display, so no epoch, enum or raw field reaches the screen. */
data class VaultCallUi(
    val id: Long,
    val title: String,
    /** The number, when [title] is a name. */
    val subtitle: String?,
    val direction: CallDirection,
    val status: VaultCallStatus,
    /** Local date and time, e.g. "9:41 AM", "Yesterday, 6:05 PM" or "12 Mar, 6:05 PM". */
    val timeLabel: String,
    /** "4 min 12 s", or null when it never connected. */
    val durationLabel: String?,
    /** What the AI or the user wrote about the call, if anything. */
    val summary: String?,
    /** The recording this caller left with the AI (1.5.0). Private callers' voice notes play only here. */
    val voiceNote: VoiceNoteUi? = null,
)

data class VaultThreadUi(val key: String, val title: String, val snippet: String, val timeLabel: String, val unread: Int)

data class VaultMessageUi(val id: Long, val body: String, val outgoing: Boolean, val timeLabel: String)

data class VaultConversationUi(val key: String, val title: String, val messages: List<VaultMessageUi>)

data class VaultNoteUi(val id: Long, val title: String, val body: String, val updatedLabel: String)

data class VaultAppUi(val packageName: String, val label: String, val icon: ImageBitmap?)

data class SecretVaultUi(
    val section: VaultSection = VaultSection.CONTACTS,
    /** Private contacts + notes + app shortcuts: what the vault itself stores, all encrypted. */
    val itemCount: Int = 0,
    /** When the code (or the owner's biometrics) was last checked, formatted. */
    val verifiedLabel: String = "",
    val contacts: List<VaultContactUi> = emptyList(),
    val calls: List<VaultCallUi> = emptyList(),
    val threads: List<VaultThreadUi> = emptyList(),
    val notes: List<VaultNoteUi> = emptyList(),
    val apps: List<VaultAppUi> = emptyList(),
    /** A private conversation opened read-only inside the vault. */
    val conversation: VaultConversationUi? = null,
    /** "Add a shortcut": launchable apps, loaded when the dialog opens (null = loading). */
    val launchable: List<VaultAppUi>? = null,
    /** Matches from Contacts while adding a private contact. */
    val suggestions: List<ContactSuggestionUi> = emptyList(),
    /** The voice note being played or paused. */
    val voicePlayback: VoicePlaybackUi? = null,
)

/** Vault tab › Secret vault card: whether a dialer code is set, and the vault's status in plain words. */
data class SecretVaultSetupUi(
    val codeSet: Boolean = false,
    val itemCount: Int = 0,
    /** "Set 12 Mar 2026", formatted. */
    val setLabel: String = "",
    val verifiedLabel: String = "",
    /** Biometrics or a screen lock are set up, so "Forgot code?" can verify it's the owner. */
    val canVerifyOwner: Boolean = true,
    /** The dialog that is open, if any. */
    val step: VaultSetupStep = VaultSetupStep.NONE,
    /** The current code typed in [VaultSetupStep.CURRENT_FOR_CHANGE] / [VaultSetupStep.CURRENT_FOR_OFF] was wrong. */
    val wrongCurrent: Boolean = false,
)

/** Dialogs of the Secret vault card. Changing or turning off the code always verifies the owner first. */
enum class VaultSetupStep { NONE, NEW_CODE, CURRENT_FOR_CHANGE, CURRENT_FOR_OFF, CONFIRM_OFF }
