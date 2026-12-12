package com.altercall.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.altercall.ai.GreetingScriptInput
import com.altercall.ai.ScreeningStateMachine
import com.altercall.domain.AnnounceMode
import com.altercall.domain.AnswerGesture
import com.altercall.domain.ContactSort
import com.altercall.domain.NameFormat
import com.altercall.domain.QuickResponses
import com.altercall.domain.Sensitivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    val aiEnabled: Boolean = true,
    val sensitivity: Sensitivity = Sensitivity.BALANCED,
    val userName: String = "the owner",
    val greeting: String = ScreeningStateMachine.Script.DEFAULT_GREETING,
    val retentionDays: Int = 30,
    val biometricLock: Boolean = false,
    val disclosureAccepted: Boolean = false,
    val countryCodeOverride: String? = null,
    val voiceId: String = com.altercall.ai.tts.VoiceCatalog.DEFAULT_ID,
    val speechRate: Float = 1.0f,
    // ── Phone settings (1.0.6) ──
    /** Call Assist › See caller and spam ID: risk labels on incoming calls and in the call history. */
    val showSpamId: Boolean = true,
    val assistedDialing: Boolean = true,
    /** Call recording: keep the on-device transcript of AI-screened calls. */
    val keepTranscripts: Boolean = true,
    val announce: AnnounceMode = AnnounceMode.NEVER,
    val flipToSilence: Boolean = false,
    val gesture: AnswerGesture = AnswerGesture.TAP,
    val dialpadTones: Boolean = true,
    val dialpadVibration: Boolean = true,
    val vibrateForCalls: Boolean = true,
    val quickResponses: List<String> = QuickResponses.DEFAULTS,
    val contactSort: ContactSort = ContactSort.FIRST_NAME,
    val nameFormat: NameFormat = NameFormat.FIRST_FIRST,
    // ── Scam Guard (1.0.9) ──
    /** Hide codes and warn full-screen when an OTP / UPI request / debit arrives during a call with an unknown number. */
    val otpGuard: Boolean = true,
    /** Also guard calls with saved contacts (a contact's phone can be lost or their voice cloned). */
    val guardContacts: Boolean = false,
    // ── Smart inbox (1.1.0) ──
    /** One morning notification about bills due soon and texts waiting for a reply. */
    val reminders: Boolean = true,
    /** "Needs you" cards the user dismissed (Nudge keys), so they don't come back. */
    val dismissedNudges: Set<String> = emptySet(),
    // ── Family safety (1.3.0) ──
    /** Text the family guardians when Scam Guard steps in. */
    val guardianAlerts: Boolean = true,
    /** Bigger text in Callion, strict call screening and guardian alerts, for a parent's phone. */
    val elderMode: Boolean = false,
    /** What the AI receptionist does with confident delivery, appointment, sales and scam callers. */
    val receptionist: com.altercall.ai.receptionist.ReceptionistRules = com.altercall.ai.receptionist.ReceptionistRules.DEFAULT,
) {
    companion object { val RETENTION_CHOICES = listOf(7, 30, 90) }
}

/** Non-secret preferences. Secrets never go here (the DB key envelope lives in a separate store). */
class SettingsRepository(private val store: DataStore<Preferences>) {

    val settings: Flow<AppSettings> = store.data.map { p ->
        AppSettings(
            aiEnabled = p[AI_ENABLED] ?: true,
            sensitivity = p[SENSITIVITY]?.let { runCatching { Sensitivity.valueOf(it) }.getOrNull() } ?: Sensitivity.BALANCED,
            userName = p[USER_NAME] ?: "the owner",
            greeting = p[GREETING] ?: ScreeningStateMachine.Script.DEFAULT_GREETING,
            retentionDays = p[RETENTION] ?: 30,
            biometricLock = p[BIOMETRIC] ?: false,
            disclosureAccepted = p[DISCLOSURE] ?: false,
            countryCodeOverride = p[CC],
            voiceId = p[VOICE] ?: com.altercall.ai.tts.VoiceCatalog.DEFAULT_ID,
            speechRate = p[RATE] ?: 1.0f,
            showSpamId = p[SHOW_SPAM_ID] ?: true,
            assistedDialing = p[ASSISTED] ?: true,
            keepTranscripts = p[KEEP_TRANSCRIPTS] ?: true,
            announce = enumOr(p[ANNOUNCE], AnnounceMode.NEVER),
            flipToSilence = p[FLIP] ?: false,
            gesture = enumOr(p[GESTURE], AnswerGesture.TAP),
            dialpadTones = p[DTMF_TONES] ?: true,
            dialpadVibration = p[DTMF_VIBRATE] ?: true,
            vibrateForCalls = p[VIBRATE_CALLS] ?: true,
            quickResponses = p[QUICK]?.split(SEP)?.let(QuickResponses::sanitize) ?: QuickResponses.DEFAULTS,
            contactSort = enumOr(p[SORT], ContactSort.FIRST_NAME),
            nameFormat = enumOr(p[NAME_FORMAT], NameFormat.FIRST_FIRST),
            otpGuard = p[OTP_GUARD] ?: true,
            guardContacts = p[GUARD_CONTACTS] ?: false,
            reminders = p[REMINDERS] ?: true,
            dismissedNudges = p[DISMISSED] ?: emptySet(),
            guardianAlerts = p[GUARDIAN_ALERTS] ?: true,
            elderMode = p[ELDER] ?: false,
            receptionist = com.altercall.ai.receptionist.ReceptionistRules.DEFAULT.let { d ->
                com.altercall.ai.receptionist.ReceptionistRules(
                    delivery = com.altercall.ai.receptionist.ReceptionistRules.decode(p[RX_DELIVERY], d.delivery),
                    appointments = com.altercall.ai.receptionist.ReceptionistRules.decode(p[RX_APPOINTMENTS], d.appointments),
                    sales = com.altercall.ai.receptionist.ReceptionistRules.decode(p[RX_SALES], d.sales),
                    scams = com.altercall.ai.receptionist.ReceptionistRules.decode(p[RX_SCAMS], d.scams),
                )
            },
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setAiEnabled(v: Boolean) = store.edit { it[AI_ENABLED] = v }
    suspend fun setSensitivity(v: Sensitivity) = store.edit { it[SENSITIVITY] = v.name }
    suspend fun setUserName(v: String) = store.edit { it[USER_NAME] = GreetingScriptInput.name(v) }
    suspend fun setGreeting(v: String) = store.edit { it[GREETING] = GreetingScriptInput.greeting(v) }

    /** Rules › Save script: name and greeting in ONE edit, so a save is never half-applied or raced. */
    suspend fun saveScript(userName: String, greeting: String) = store.edit {
        it[USER_NAME] = GreetingScriptInput.name(userName)
        it[GREETING] = GreetingScriptInput.greeting(greeting)
    }
    suspend fun setRetentionDays(v: Int) = store.edit { it[RETENTION] = v.coerceIn(1, 365) }
    suspend fun setBiometricLock(v: Boolean) = store.edit { it[BIOMETRIC] = v }
    suspend fun setDisclosureAccepted(v: Boolean) = store.edit { it[DISCLOSURE] = v }
    suspend fun setVoice(id: String) = store.edit { it[VOICE] = id }
    suspend fun setSpeechRate(v: Float) = store.edit { it[RATE] = com.altercall.ai.tts.VoiceCatalog.clampSpeed(v) }
    suspend fun clear() = store.edit { it.clear() }

    suspend fun setShowSpamId(v: Boolean) = store.edit { it[SHOW_SPAM_ID] = v }
    suspend fun setAssistedDialing(v: Boolean) = store.edit { it[ASSISTED] = v }
    suspend fun setKeepTranscripts(v: Boolean) = store.edit { it[KEEP_TRANSCRIPTS] = v }
    suspend fun setAnnounce(v: AnnounceMode) = store.edit { it[ANNOUNCE] = v.name }
    suspend fun setFlipToSilence(v: Boolean) = store.edit { it[FLIP] = v }
    suspend fun setGesture(v: AnswerGesture) = store.edit { it[GESTURE] = v.name }
    suspend fun setDialpadTones(v: Boolean) = store.edit { it[DTMF_TONES] = v }
    suspend fun setDialpadVibration(v: Boolean) = store.edit { it[DTMF_VIBRATE] = v }
    suspend fun setVibrateForCalls(v: Boolean) = store.edit { it[VIBRATE_CALLS] = v }
    suspend fun setQuickResponses(v: List<String>) = store.edit { it[QUICK] = QuickResponses.sanitize(v).joinToString(SEP) }
    suspend fun setContactSort(v: ContactSort) = store.edit { it[SORT] = v.name }
    suspend fun setNameFormat(v: NameFormat) = store.edit { it[NAME_FORMAT] = v.name }
    suspend fun setOtpGuard(v: Boolean) = store.edit { it[OTP_GUARD] = v }
    suspend fun setGuardContacts(v: Boolean) = store.edit { it[GUARD_CONTACTS] = v }
    suspend fun setReminders(v: Boolean) = store.edit { it[REMINDERS] = v }
    suspend fun setGuardianAlerts(v: Boolean) = store.edit { it[GUARDIAN_ALERTS] = v }
    suspend fun setReceptionist(r: com.altercall.ai.receptionist.ReceptionistRules) = store.edit {
        it[RX_DELIVERY] = com.altercall.ai.receptionist.ReceptionistRules.encode(r.delivery)
        it[RX_APPOINTMENTS] = com.altercall.ai.receptionist.ReceptionistRules.encode(r.appointments)
        it[RX_SALES] = com.altercall.ai.receptionist.ReceptionistRules.encode(r.sales)
        it[RX_SCAMS] = com.altercall.ai.receptionist.ReceptionistRules.encode(r.scams)
    }

    /**
     * Elder mode in ONE edit. On: remembers the current screening sensitivity, moves Balanced up to Strict (Contacts
     * only is already tighter, so it stays) and turns guardian alerts on. Off: puts the sensitivity back, unless the
     * user picked a different level while elder mode was on.
     */
    suspend fun setElderMode(v: Boolean) = store.edit {
        if (v == (it[ELDER] ?: false)) return@edit
        it[ELDER] = v
        val current = it[SENSITIVITY] ?: Sensitivity.BALANCED.name
        if (v) {
            it[ELDER_PREV_SENSITIVITY] = current
            if (current == Sensitivity.BALANCED.name) it[SENSITIVITY] = Sensitivity.STRICT.name
            it[GUARDIAN_ALERTS] = true
        } else {
            val prev = it[ELDER_PREV_SENSITIVITY]
            val untouched = current == Sensitivity.STRICT.name || current == prev
            if (prev != null && untouched) it[SENSITIVITY] = prev
            it.remove(ELDER_PREV_SENSITIVITY)
        }
    }

    /** Keeps the newest 100 dismissals; keys carry the message time, so older ones can't match anything still shown. */
    suspend fun dismissNudge(key: String) = store.edit {
        val kept = ((it[DISMISSED] ?: emptySet()) + key).sortedByDescending { k -> k.substringAfterLast('|').toLongOrNull() ?: 0L }.take(100)
        it[DISMISSED] = kept.toSet()
    }

    private companion object {
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val SENSITIVITY = stringPreferencesKey("sensitivity")
        val USER_NAME = stringPreferencesKey("user_name")
        val GREETING = stringPreferencesKey("greeting")
        val RETENTION = intPreferencesKey("retention_days")
        val BIOMETRIC = booleanPreferencesKey("biometric_lock")
        val DISCLOSURE = booleanPreferencesKey("disclosure_accepted_v1")
        val CC = stringPreferencesKey("country_code_override")
        val VOICE = stringPreferencesKey("voice_id")
        val RATE = floatPreferencesKey("speech_rate")
        val SHOW_SPAM_ID = booleanPreferencesKey("show_spam_id")
        val ASSISTED = booleanPreferencesKey("assisted_dialing")
        val KEEP_TRANSCRIPTS = booleanPreferencesKey("keep_transcripts")
        val ANNOUNCE = stringPreferencesKey("caller_id_announce")
        val FLIP = booleanPreferencesKey("flip_to_silence")
        val GESTURE = stringPreferencesKey("answer_gesture")
        val DTMF_TONES = booleanPreferencesKey("dialpad_tones")
        val DTMF_VIBRATE = booleanPreferencesKey("dialpad_vibration")
        val VIBRATE_CALLS = booleanPreferencesKey("vibrate_for_calls")
        val QUICK = stringPreferencesKey("quick_responses")
        val SORT = stringPreferencesKey("contact_sort")
        val NAME_FORMAT = stringPreferencesKey("name_format")
        val OTP_GUARD = booleanPreferencesKey("otp_guard")
        val GUARD_CONTACTS = booleanPreferencesKey("guard_contacts")
        val REMINDERS = booleanPreferencesKey("reminders")
        val DISMISSED = stringSetPreferencesKey("dismissed_nudges")
        val GUARDIAN_ALERTS = booleanPreferencesKey("guardian_alerts")
        val ELDER = booleanPreferencesKey("elder_mode")
        val ELDER_PREV_SENSITIVITY = stringPreferencesKey("elder_prev_sensitivity")
        val RX_DELIVERY = stringPreferencesKey("rx_delivery")
        val RX_APPOINTMENTS = stringPreferencesKey("rx_appointments")
        val RX_SALES = stringPreferencesKey("rx_sales")
        val RX_SCAMS = stringPreferencesKey("rx_scams")
        const val SEP = "\u001F"

        inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
            name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: fallback
    }
}
