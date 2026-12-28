package com.altercall.presentation.ui.model

import com.altercall.domain.AnnounceMode
import com.altercall.domain.AnswerGesture
import com.altercall.domain.ContactSort
import com.altercall.domain.NameFormat
import com.altercall.domain.QuickResponses
import com.altercall.domain.Sensitivity

/** Every value the Phone settings hub shows. Built by SettingsViewModel; pure for ui-preview and tests. */
data class CallSettingsUi(
    val filterSpam: Boolean = true,
    /** The global call-screening switch (1.2.0): unknown callers talk to the AI first. Off: every call rings. */
    val screenCalls: Boolean = true,
    val showSpamId: Boolean = true,
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val assistedDialing: Boolean = true,
    val homeCountry: String = "",
    val keepTranscripts: Boolean = true,
    val retentionDays: Int = 30,
    val announce: AnnounceMode = AnnounceMode.NEVER,
    val flipToSilence: Boolean = false,
    val gesture: AnswerGesture = AnswerGesture.TAP,
    val dialpadTones: Boolean = true,
    val dialpadVibration: Boolean = true,
    val vibrateForCalls: Boolean = true,
    val quickResponses: List<String> = QuickResponses.DEFAULTS,
    val contactSort: ContactSort = ContactSort.FIRST_NAME,
    val nameFormat: NameFormat = NameFormat.FIRST_FIRST,
    val blockedCount: Int = 0,
    val callCount: Int = 0,
    val voicemailNumber: String? = null,
    val appVersion: String = "",
    /** Messages settings */
    val smsRoleHeld: Boolean = false,
    val spamTexts: Int = 0,
    /** Settings › Font size (1.4.0). */
    val fontSize: com.altercall.domain.FontSizePreset = com.altercall.domain.FontSizePreset.DEFAULT,
    val elderMode: Boolean = false,
)

/** One row of a settings page. Ids are stable strings the screen hands back to its ViewModel. */
sealed interface SettingsRow {
    data class Header(val title: String) : SettingsRow
    data class Nav(val id: String, val title: String, val summary: String? = null, val external: Boolean = false) : SettingsRow
    data class Toggle(val id: String, val title: String, val summary: String? = null, val checked: Boolean) : SettingsRow
    data class Choice(val id: String, val title: String, val options: List<String>, val selected: Int) : SettingsRow {
        val summary: String get() = options.getOrNull(selected).orEmpty()
    }
    data class Action(val id: String, val title: String, val summary: String? = null, val destructive: Boolean = false) : SettingsRow
    data class Info(val text: String) : SettingsRow
    /** Font size (1.4.0): its title and the preset's name come from string resources, so the screen draws it. */
    data class FontSize(val preset: com.altercall.domain.FontSizePreset) : SettingsRow { val id: String get() = SettingId.FONT_SIZE }
}

/** Pages of the Phone settings hub and of Messages › Settings. A page with [titleRes] takes its title from resources. */
enum class SettingsPage(val title: String, val titleRes: Int = 0) {
    MAIN("Settings"),
    CALLER_ID("Caller ID & spam"),
    ACCESSIBILITY("Accessibility"),
    ASSISTED_DIALING("Assisted dialing"),
    CALL_RECORDING("Call recording"),
    DISPLAY("Display options"),
    QUICK_RESPONSES("Quick responses"),
    SOUNDS("Sounds and vibration"),
    VOICEMAIL("Voicemail"),
    HELP("Help and feedback"),
    MESSAGES("Messages settings"),
    FONT_SIZE("", com.altercall.R.string.font_size_title),
}

/** Row ids (shared by the pages below and SettingsViewModel / AppNavHost). */
object SettingId {
    const val CALLER_ID = "caller_id"; const val SHOW_SPAM_ID = "show_spam_id"; const val FILTER_SPAM = "filter_spam"
    const val SCREEN_CALLS = "screen_calls"
    const val SENSITIVITY = "sensitivity"; const val ACCESSIBILITY = "accessibility"; const val TTY = "tty"; const val HEARING_AID = "hac"
    const val ASSISTED = "assisted"; const val BLOCKED = "blocked"; const val CALLING_ACCOUNTS = "calling_accounts"
    const val RECORDING = "recording"; const val KEEP_TRANSCRIPTS = "keep_transcripts"; const val RETENTION = "retention"
    const val DISPLAY = "display"; const val SORT = "sort"; const val NAME_FORMAT = "name_format"
    const val GESTURE = "gesture"; const val QUICK = "quick"; const val SOUNDS = "sounds"; const val RINGTONE = "ringtone"
    const val VIBRATE_CALLS = "vibrate_calls"; const val DTMF_TONES = "dtmf_tones"; const val DTMF_VIBRATE = "dtmf_vibrate"
    const val VOICEMAIL = "voicemail"; const val CALL_VOICEMAIL = "call_voicemail"; const val VOICEMAIL_SETTINGS = "voicemail_settings"
    const val ANNOUNCE = "announce"; const val FLIP = "flip"; const val CLEAR_HISTORY = "clear_history"; const val HELP = "help"
    const val FEEDBACK = "feedback"; const val PRIVACY = "privacy"; const val SHIELD = "shield"
    const val SMS_DEFAULT = "sms_default"; const val SMS_NOTIFICATIONS = "sms_notifications"; const val BLOCK_FILTER = "block_filter"
    const val FONT_SIZE = "font_size"
    const val TRASH = "trash"; const val IMPORT = "import"; const val EXPORT = "export"; const val DELETE_SPAM = "delete_spam"
}

val RETENTION_CHOICES = listOf(7, 30, 90)

private fun onOff(b: Boolean) = if (b) "On" else "Off"

/** The global switch, on the main page and under Caller ID & spam. Also a Quick Settings tile. */
private fun screenCallsRow(s: CallSettingsUi) = SettingsRow.Toggle(SettingId.SCREEN_CALLS, "AI call screening",
    if (s.screenCalls) when (s.sensitivity) {
        Sensitivity.STRICT -> "Family rings straight away. Everyone else talks to the AI first, and it rings you when they have a real reason"
        Sensitivity.BALANCED -> "Contacts and family ring straight away. Everyone else talks to the AI first, and it rings you when they have a real reason"
        Sensitivity.CONTACTS_ONLY -> "Saved contacts ring straight away. Everyone else talks to the AI first, and it rings you when they have a real reason"
    }
    else "Every call rings straight through. Numbers you blocked are still declined", s.screenCalls)

/** The rows of [page]. Pure: the same function feeds the app and the screenshot renderer. */
fun settingsRows(page: SettingsPage, s: CallSettingsUi): List<SettingsRow> = when (page) {
    SettingsPage.MAIN -> listOf(
        SettingsRow.Header("Call Assist"),
        screenCallsRow(s),
        SettingsRow.Nav(SettingId.CALLER_ID, "Caller ID & spam", if (s.filterSpam) "Spam calls are filtered on this phone" else "Spam filtering is off"),
        SettingsRow.Header("General"),
        SettingsRow.Nav(SettingId.ACCESSIBILITY, "Accessibility", "TTY mode, hearing aids"),
        SettingsRow.Nav(SettingId.ASSISTED, "Assisted dialing", onOff(s.assistedDialing)),
        SettingsRow.Nav(SettingId.BLOCKED, "Blocked numbers", if (s.blockedCount == 1) "1 number" else "${s.blockedCount} numbers"),
        SettingsRow.Nav(SettingId.CALLING_ACCOUNTS, "Calling accounts", "SIMs and calling account settings", external = true),
        SettingsRow.Nav(SettingId.RECORDING, "Call recording", if (s.keepTranscripts) "Voice notes and AI transcripts are kept ${s.retentionDays} days" else "Voice notes are kept ${s.retentionDays} days, transcripts aren't"),
        SettingsRow.FontSize(s.fontSize),
        SettingsRow.Nav(SettingId.DISPLAY, "Display options", "Sort by ${s.contactSort.label.lowercase()} · ${s.nameFormat.label.lowercase()}"),
        SettingsRow.Choice(SettingId.GESTURE, "Incoming call gesture", AnswerGesture.entries.map { it.label }, s.gesture.ordinal),
        SettingsRow.Nav(SettingId.QUICK, "Quick responses", "${s.quickResponses.size} replies for declining a call with a text"),
        SettingsRow.Nav(SettingId.SOUNDS, "Sounds and vibration", "Ringtone, vibration, dialpad tones"),
        SettingsRow.Nav(SettingId.VOICEMAIL, "Voicemail", s.voicemailNumber?.let { "Voicemail number $it" } ?: "Call voicemail, carrier settings"),
        SettingsRow.Header("Advanced"),
        SettingsRow.Choice(SettingId.ANNOUNCE, "Caller ID announcement", AnnounceMode.entries.map { it.label }, s.announce.ordinal),
        SettingsRow.Toggle(SettingId.FLIP, "Flip to silence", "Turn the phone face down on a flat surface to silence an incoming call", s.flipToSilence),
        SettingsRow.Header("Management"),
        SettingsRow.Action(SettingId.CLEAR_HISTORY, "Clear call history",
            when (s.callCount) { 0 -> "Call history is empty"; 1 -> "Delete 1 call with its transcript, note and voice note"; else -> "Delete all ${s.callCount} calls with their transcripts, notes and voice notes" }, destructive = true),
        SettingsRow.Nav(SettingId.HELP, "Help and feedback"),
    )
    SettingsPage.CALLER_ID -> listOf(
        SettingsRow.Toggle(SettingId.SHOW_SPAM_ID, "See caller and spam ID", "Show the risk score and the reason on incoming calls and in your call history", s.showSpamId),
        screenCallsRow(s),
        SettingsRow.Toggle(SettingId.FILTER_SPAM, "Filter spam calls and texts",
            "The AI answers likely spam calls so your phone doesn't ring, and spam texts go to Spam. When off, only numbers you blocked are stopped, and AI screening is off too.", s.filterSpam),
        SettingsRow.Choice(SettingId.SENSITIVITY, "Who rings you directly", listOf("Strict", "Balanced", "Contacts only"), s.sensitivity.ordinal),
        SettingsRow.Info("Strict: only the family you chose in Shield. Balanced: contacts and family. Contacts only: saved contacts. The AI answers everyone else. It also sets how hard texts are filtered."),
        SettingsRow.Info("Caller ID and spam checks run entirely on this phone. Callion has no internet permission, so numbers are never looked up online."),
        SettingsRow.Nav(SettingId.SHIELD, "Open Shield"),
    )
    SettingsPage.ACCESSIBILITY -> listOf(
        SettingsRow.FontSize(s.fontSize),
        SettingsRow.Nav(SettingId.TTY, "TTY mode", "Set in Android's call accessibility settings", external = true),
        SettingsRow.Nav(SettingId.HEARING_AID, "Hearing aids", "Hearing aid compatibility and real-time text", external = true),
        SettingsRow.Info("These options belong to Android's phone service, so they open in system settings."),
    )
    SettingsPage.ASSISTED_DIALING -> listOf(
        SettingsRow.Toggle(SettingId.ASSISTED, "Assisted dialing",
            "While you're abroad, numbers you dial in your home country's format get your home country code" +
                (s.homeCountry.takeIf { it.isNotBlank() }?.let { " (+$it)" } ?: ""), s.assistedDialing),
        SettingsRow.Info("Example: dialling 098765 43210 while roaming calls +91 98765 43210. Emergency numbers are never changed."),
    )
    SettingsPage.CALL_RECORDING -> listOf(
        SettingsRow.Info("Callion never records your conversations: Android doesn't let apps that aren't part of the phone's system do that. " +
            "It keeps two things from calls the AI answers. A voice note, when the AI asks the caller for one and tells them it's recorded. " +
            "And the on-device transcript, under Recordings in your call history, where Play reads it aloud."),
        SettingsRow.Info("Some phones give apps no sound from a call at all. There the AI can't hear the caller or take a voice note, so your phone rings instead."),
        SettingsRow.Toggle(SettingId.KEEP_TRANSCRIPTS, "Keep screening transcripts", "Save what the caller and the AI said, encrypted on this phone", s.keepTranscripts),
        SettingsRow.Choice(SettingId.RETENTION, "Delete transcripts and voice notes after", RETENTION_CHOICES.map { "$it days" }, RETENTION_CHOICES.indexOf(s.retentionDays).coerceAtLeast(0)),
    )
    SettingsPage.DISPLAY -> listOf(
        SettingsRow.Choice(SettingId.SORT, "Sort by", ContactSort.entries.map { it.label }, s.contactSort.ordinal),
        SettingsRow.Choice(SettingId.NAME_FORMAT, "Name format", NameFormat.entries.map { it.label }, s.nameFormat.ordinal),
    )
    SettingsPage.QUICK_RESPONSES -> listOf(SettingsRow.Info("Edit the replies you can send when you decline a call with a text."))
    SettingsPage.FONT_SIZE -> emptyList() // drawn by FontSizePage
    SettingsPage.SOUNDS -> listOf(
        SettingsRow.Nav(SettingId.RINGTONE, "Phone ringtone", "Change it in Android's sound settings", external = true),
        SettingsRow.Toggle(SettingId.VIBRATE_CALLS, "Vibrate for calls", null, s.vibrateForCalls),
        SettingsRow.Toggle(SettingId.DTMF_TONES, "Dialpad tones", "Play a tone when you tap the keypad", s.dialpadTones),
        SettingsRow.Toggle(SettingId.DTMF_VIBRATE, "Dialpad vibration", "Vibrate briefly when you tap the keypad", s.dialpadVibration),
    )
    SettingsPage.VOICEMAIL -> listOf(
        SettingsRow.Action(SettingId.CALL_VOICEMAIL, "Call voicemail", s.voicemailNumber ?: "You can also touch and hold 1 on the keypad"),
        SettingsRow.Nav(SettingId.VOICEMAIL_SETTINGS, "Voicemail settings", "Number, notifications and greeting (from your carrier)", external = true),
    )
    SettingsPage.HELP -> listOf(
        SettingsRow.Header("Common questions"),
        SettingsRow.Info("Why are calls missing from my history? Callion lists the calls it handled since it became your phone app. It doesn't read Android's call log."),
        SettingsRow.Info("Can Callion record calls? No. Android doesn't allow it. When the AI answers, it can record the voice note a caller leaves for you, and it keeps the transcript of what was said."),
        SettingsRow.Info("Where is my data? Calls, transcripts, voice notes and messages are encrypted on this phone. Callion has no internet permission."),
        SettingsRow.Info("A real text landed in Spam? Open it and tap Not spam. Callion will remember the sender."),
        SettingsRow.Header("Feedback"),
        SettingsRow.Action(SettingId.FEEDBACK, "Send feedback", "Share your note and the app version with any app you choose"),
        SettingsRow.Nav(SettingId.PRIVACY, "Privacy audit", "See what Callion can and can't access"),
        SettingsRow.Info("Callion ${s.appVersion}"),
    )
    SettingsPage.MESSAGES -> listOf(
        SettingsRow.Nav(SettingId.SMS_DEFAULT, "Default SMS app", if (s.smsRoleHeld) "Callion is your SMS app" else "Callion isn't your SMS app yet", external = !s.smsRoleHeld),
        SettingsRow.Nav(SettingId.SMS_NOTIFICATIONS, "Notifications", "Sound, pop-up and lock-screen options", external = true),
        SettingsRow.Header("Spam protection"),
        SettingsRow.Choice(SettingId.SENSITIVITY, "Spam sensitivity", listOf("Strict", "Balanced", "Contacts only"), s.sensitivity.ordinal),
        SettingsRow.Nav(SettingId.BLOCK_FILTER, "Block & filter", if (s.blockedCount == 1) "1 blocked number" else "${s.blockedCount} blocked numbers"),
        SettingsRow.Info("Every text is checked on this phone. Promotions and money or UPI lures go to Spam; bank, OTP and delivery alerts stay in Non-spam."),
        SettingsRow.Header("Storage"),
        SettingsRow.Nav(SettingId.TRASH, "Recently deleted", "Deleted conversations are kept 30 days"),
        SettingsRow.Action(SettingId.IMPORT, "Import from Android SMS store", "Copy your existing texts into Callion's encrypted store"),
        SettingsRow.Action(SettingId.EXPORT, "Copy to Android SMS store", "Before switching SMS apps. Those copies aren't encrypted by Callion"),
    )
}
