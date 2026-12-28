package com.altercall.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.altercall.ai.BurstDetector
import com.altercall.ai.IntentClassifier
import com.altercall.ai.LiteRtSpamModel
import com.altercall.ai.OfflineReadiness
import com.altercall.ai.OfflineStt
import com.altercall.ai.SpamRiskEngine
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.TtsModelStore
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.data.local.DatabaseHolder
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.VaultWiper
import com.altercall.security.AndroidKeystoreKeySource
import com.altercall.security.KeystoreManager
import com.altercall.security.PrivacyAuditor
import com.altercall.security.SqlCipherKeyProvider
import com.altercall.telecom.CallManager
import com.altercall.telecom.CallNotifications
import com.altercall.data.repository.SmsRepository
import com.altercall.sms.SmsIngest
import com.altercall.sms.SmsNotifications
import com.altercall.sms.SmsProviderBridge
import com.altercall.sms.SmsSender
import com.altercall.telecom.CallSignalsMapper
import com.altercall.telecom.OutgoingCalls
import com.altercall.telecom.RoleHelper
import com.altercall.telecom.ScreeningCoordinator
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApplicationScope
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class SettingsStore
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class KeyEnvelopeStore

// Two separate DataStore files: non-secret prefs vs the wrapped DB key envelope.
// A settings file that can't be parsed is replaced by empty settings (every default, Standard text) instead of
// crashing every screen. Only the non-secret store: the key envelope must never be silently reset.
// Before the first read, FontSizeSchema resets a font size saved by an older version of the scale and ScreeningSchema
// moves elder mode's own Strict to Contacts only.
private val Context.settingsStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { listOf(com.altercall.data.prefs.FontSizeSchema, com.altercall.data.prefs.ScreeningSchema) },
)
private val Context.keyStore by preferencesDataStore(name = "key_envelopes")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides @Singleton @ApplicationScope
    fun appScope(): CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, t ->
            // A failed background job (warm-up, SMS ingest, purge...) is logged, not a reason to kill the dialer.
            android.util.Log.e("AppScope", "Background job failed", t)
            com.altercall.diagnostics.CrashLog.breadcrumb("background job failed: ${t.javaClass.name}: ${t.message}")
        },
    )

    @Provides @Singleton @SettingsStore
    fun settingsStore(@ApplicationContext c: Context): DataStore<Preferences> = c.settingsStore

    @Provides @Singleton @KeyEnvelopeStore
    fun keyEnvelopeStore(@ApplicationContext c: Context): DataStore<Preferences> = c.keyStore

    // ── security ──
    @Provides @Singleton fun keystoreManager() = KeystoreManager(AndroidKeystoreKeySource())
    @Provides @Singleton fun sqlCipherKeyProvider(k: KeystoreManager, @KeyEnvelopeStore s: DataStore<Preferences>) = SqlCipherKeyProvider(k, s)
    @Provides @Singleton fun privacyAuditor(@ApplicationContext c: Context) = PrivacyAuditor(c)

    // ── data ──
    @Provides @Singleton fun databaseHolder(@ApplicationContext c: Context, kp: SqlCipherKeyProvider) = DatabaseHolder(c, kp)
    @Provides @Singleton fun settingsRepository(@SettingsStore s: DataStore<Preferences>) = SettingsRepository(s)
    @Provides @Singleton fun ruleRepository(h: DatabaseHolder, @ApplicationScope scope: CoroutineScope) = RuleRepository(h, scope)
    @Provides @Singleton fun callLogRepository(h: DatabaseHolder) = CallLogRepository(h)
    @Provides @Singleton fun contacts(@ApplicationContext c: Context) = ContactsLookup(c)
    @Provides @Singleton fun countryCode(@ApplicationContext c: Context) = CountryCodeProvider(c)
    @Provides @Singleton fun contactSearch(
        @ApplicationContext c: Context, k: ContactsLookup, v: com.altercall.data.repository.VaultRepository, @ApplicationScope scope: CoroutineScope,
    ) = com.altercall.data.repository.ContactSearch(c, k, v, scope)
    @Provides @Singleton fun vaultWiper(
        k: KeystoreManager, kp: SqlCipherKeyProvider, h: DatabaseHolder, s: SettingsRepository,
        code: com.altercall.security.vault.VaultSecretStore, session: com.altercall.security.vault.VaultSession,
    ) = VaultWiper(k, kp, h, s, code, session)
    // ── secret vault (1.4.0) ──
    @Provides @Singleton fun vaultSecretStore(@ApplicationContext c: Context, k: KeystoreManager) = com.altercall.security.vault.VaultSecretStore(c, k)
    @Provides @Singleton fun vaultSession(@ApplicationContext c: Context) = com.altercall.security.vault.VaultSession(c)
    @Provides @Singleton fun vaultRepository(h: DatabaseHolder, cc: CountryCodeProvider) = com.altercall.data.repository.VaultRepository(h, cc)

    @Provides @Singleton fun familyRepository(h: DatabaseHolder, sms: SmsRepository, cc: CountryCodeProvider) =
        com.altercall.data.repository.FamilyRepository(h, sms, cc)

    // ── ai ──
    @Provides @Singleton fun liteRtModel(@ApplicationContext c: Context) = LiteRtSpamModel(c)
    @Provides @Singleton fun spamRiskEngine(m: LiteRtSpamModel) = SpamRiskEngine(m, BurstDetector())
    @Provides @Singleton fun intentClassifier() = IntentClassifier()
    @Provides fun offlineStt(@ApplicationContext c: Context) = OfflineStt(c)
    @Provides @Singleton fun voicePack(@ApplicationContext c: Context) = com.altercall.ai.tts.VoicePack(c)
    @Provides @Singleton fun ttsModelStore(@ApplicationContext c: Context, pack: com.altercall.ai.tts.VoicePack) = TtsModelStore(c, pack)
    @Provides @Singleton fun neuralTts(@ApplicationContext c: Context, s: TtsModelStore, @ApplicationScope scope: CoroutineScope) =
        NeuralTtsEngine(c, s, scope)
    @Provides @Singleton fun voiceOutputs(@ApplicationContext c: Context, n: NeuralTtsEngine, s: SettingsRepository) =
        VoiceOutputFactory(c, n, s)
    @Provides @Singleton fun readiness(
        @ApplicationContext c: Context, stt: OfflineStt, m: LiteRtSpamModel, h: DatabaseHolder, k: KeystoreManager, n: NeuralTtsEngine,
    ) = OfflineReadiness(c, stt, m, h, k, n)

    // ── telecom ──
    @Provides @Singleton fun roleHelper(@ApplicationContext c: Context) = RoleHelper(c)
    @Provides @Singleton fun callManager() = CallManager()
    @Provides @Singleton fun notifications(@ApplicationContext c: Context) = CallNotifications(c)

    // ── Messages (ROLE_SMS) ──
    @Provides @Singleton fun smsRepository(h: DatabaseHolder, cc: CountryCodeProvider) = SmsRepository(h, cc)
    @Provides @Singleton fun smsNotifications(@ApplicationContext c: Context) = SmsNotifications(c)
    @Provides @Singleton fun scamGuard(@ApplicationContext c: Context, calls: CallManager, s: SettingsRepository, rules: RuleRepository, cc: CountryCodeProvider) =
        com.altercall.guard.ScamGuard(c, calls, s, rules, cc)
    @Provides @Singleton fun smsIngest(
        r: SmsRepository, c: ContactsLookup, rules: RuleRepository, s: SettingsRepository, cc: CountryCodeProvider, n: SmsNotifications,
        g: com.altercall.guard.ScamGuard, gn: com.altercall.guard.GuardianNotifier, v: com.altercall.data.repository.VaultRepository,
    ) = SmsIngest(r, c, rules, s, cc, n, g, gn, vault = v)
    @Provides @Singleton fun smsSender(@ApplicationContext c: Context, r: SmsRepository, k: ContactsLookup, n: SmsNotifications) = SmsSender(c, r, k, n)
    @Provides @Singleton fun smsBridge(@ApplicationContext c: Context, r: SmsRepository, i: SmsIngest, k: ContactsLookup) = SmsProviderBridge(c, r, i, k)
    @Provides @Singleton fun mapper(cc: CountryCodeProvider) = CallSignalsMapper(cc)
    @Provides @Singleton fun outgoing(@ApplicationContext c: Context, s: SettingsRepository, cc: CountryCodeProvider, @ApplicationScope scope: CoroutineScope) =
        OutgoingCalls(c, s, cc, scope)
    @Provides @Singleton fun contactsDirectory(@ApplicationContext c: Context) = com.altercall.data.repository.ContactsDirectory(c)
    @Provides @Singleton fun postCallCopilot(l: CallLogRepository, s: SettingsRepository, n: com.altercall.telecom.CallNotifications) =
        com.altercall.telecom.PostCallCopilot(l, s, n)
    @Provides @Singleton fun coordinator(
        e: SpamRiskEngine, m: LiteRtSpamModel, r: RuleRepository, s: SettingsRepository,
        c: ContactsLookup, cc: CountryCodeProvider, l: CallLogRepository, sms: SmsRepository, f: com.altercall.data.repository.FamilyRepository,
    ) = ScreeningCoordinator(e, m, r, s, c, cc, l, sms, f)
    @Provides @Singleton fun voiceNoteKeeper(
        @ApplicationContext c: Context, l: CallLogRepository, s: SettingsRepository, v: com.altercall.data.repository.VaultRepository, n: CallNotifications,
    ) = com.altercall.telecom.VoiceNoteKeeper(l, s, v, n, com.altercall.ai.voicenote.VoiceNoteTranscriber(c))
}
