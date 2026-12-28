package com.altercall.telecom

import android.Manifest
import android.app.Application
import android.telecom.Call
import androidx.test.core.app.ApplicationProvider
import com.altercall.ai.IntentClassifier
import com.altercall.ai.LiteRtSpamModel
import com.altercall.ai.LiveScreeningState
import com.altercall.ai.BurstDetector
import com.altercall.ai.SpamRiskEngine
import com.altercall.ai.tts.NeuralTtsEngine
import com.altercall.ai.tts.TtsModelStore
import com.altercall.ai.tts.VoiceOutput
import com.altercall.ai.tts.VoiceOutputFactory
import com.altercall.ai.tts.VoicePack
import com.altercall.ai.tts.VoiceStyle
import com.altercall.ai.voicenote.VoiceNoteTranscriber
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.repository.CallLogRepository
import com.altercall.data.repository.ContactsLookup
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.FamilyMember
import com.altercall.data.repository.FamilyRepository
import com.altercall.data.repository.RuleRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.data.repository.VaultRepository
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.RuleType
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Sensitivity
import com.altercall.inbox.AutoReplier
import com.altercall.sms.SmsNotifications
import com.altercall.sms.SmsSender
import com.altercall.testing.FakeContacts
import com.altercall.testing.FakeTelecom
import com.altercall.testing.TestDatabases
import com.altercall.testing.testSettings
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.time.Duration
import kotlin.math.PI
import kotlin.math.sin

/**
 * Whole calls through the real in-call service (1.5.0): Android's own Call objects, the app's own database, contacts and
 * settings. Only the voice, the microphone and Telecom itself are stand-ins.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class InCallServiceTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val dbs = TestDatabases(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = testSettings(context)
    private val cc = CountryCodeProvider(context)
    private val log = CallLogRepository(dbs.holder)
    private val rules = RuleRepository(dbs.holder, scope)
    private val sms = SmsRepository(dbs.holder, cc)
    private val contacts = ContactsLookup(context)
    private val vault = VaultRepository(dbs.holder, cc)
    private lateinit var family: FamilyRepository
    private val calls = CallManager()
    private val voice = SilentVoice()
    /** How far into the current recording the microphone is. */
    @Volatile private var heardMs = 0L
    private lateinit var service: AlterInCallService
    private lateinit var telecom: FakeTelecom

    /** Says every line at once and remembers it. */
    private class SilentVoice : VoiceOutput {
        val said = java.util.Collections.synchronizedList(mutableListOf<String>())
        override suspend fun prepare(usage: Int) = true
        override suspend fun speak(text: String): Boolean { said += text; return true }
        override fun stop() = Unit
        override fun release() = Unit
        override fun label() = "Test voice"
    }

    @Before fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS, Manifest.permission.RECORD_AUDIO)
        FakeContacts.install(FRIEND to "Priya", MOM to "Mom")
        shadowOf(context.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("in")
        family = FamilyRepository(dbs.holder, sms, cc)
        hear(silence = true)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false) // no offline language pack, unless a test has one
    }

    private fun start() {
        val controller = Robolectric.buildService(AlterInCallService::class.java)
        service = controller.get()
        // The app's own wiring (Hilt) needs the full app class; the same objects are handed over here instead.
        val hilt = generateSequence<Class<*>>(AlterInCallService::class.java) { it.superclass }.first { it.simpleName == "Hilt_AlterInCallService" }
        hilt.getDeclaredField("injected").apply { isAccessible = true }.setBoolean(service, true)
        val model = LiteRtSpamModel(context)
        val notifications = CallNotifications(context)
        service.coordinator = ScreeningCoordinator(SpamRiskEngine(model, BurstDetector()), model, rules, settings, contacts, cc, log, sms, family)
        service.mapper = CallSignalsMapper(cc)
        service.callManager = calls
        service.notifications = notifications
        service.settings = settings
        service.callLog = log
        service.classifier = IntentClassifier()
        val neural = NeuralTtsEngine(context, TtsModelStore(context, VoicePack(context)), scope)
        service.voices = object : VoiceOutputFactory(context, neural, settings) {
            override fun create(neuralWaitMs: Long, override: (() -> Pair<VoiceStyle, Float>)?): VoiceOutput = voice
            override suspend fun loadForCall(timeoutMs: Long) = true
            override fun releaseAfterCall() = Unit
        }
        service.copilot = PostCallCopilot(log, settings, notifications)
        service.voiceNotes = VoiceNoteKeeper(log, settings, vault, notifications, VoiceNoteTranscriber(context))
        service.appScope = scope
        service.autoReplier = AutoReplier(sms, contacts, rules, cc, RoleHelper(context), SmsSender(context, sms, contacts, SmsNotifications(context)))
        controller.create()
        telecom = FakeTelecom(service)
        settle()
    }

    @After fun tearDown() { scope.cancel(); dbs.close(); ShadowAudioRecord.clearSource() }

    // ── helpers ──

    /** What the phone's microphone picks up: nothing at all, or a second of speech followed by quiet room noise. */
    private fun hear(silence: Boolean = false, speechSeconds: Int = 0, msPerFrame: Long = 0) {
        val open = java.util.WeakHashMap<android.media.AudioRecord, ShadowAudioRecord.AudioRecordSource>() // asked for again on every read
        ShadowAudioRecord.setSourceProvider { mic ->
            open.getOrPut(mic) { object : ShadowAudioRecord.AudioRecordSource {
                var at = 0
                override fun readInShortArray(data: ShortArray, offset: Int, size: Int, blocking: Boolean): Int {
                    if (msPerFrame > 0) Thread.sleep(msPerFrame)
                    heardMs = at * 1000L / RATE
                    for (i in 0 until size) {
                        val loud = at in RATE / 2 until RATE / 2 + speechSeconds * RATE
                        data[offset + i] = when {
                            silence -> 0
                            loud -> (6_000 * sin(2 * PI * 220 * at / RATE) * (0.6 + 0.4 * sin(2 * PI * 4 * at / RATE))).toInt().toShort()
                            else -> ((at * 7919) % 21 - 10).toShort()
                        }
                        at++
                    }
                    return size
                }
            } }
        }
    }

    /** The phone's offline recogniser hears the caller say [text] the next time the AI listens. */
    private fun callerSays(text: String) {
        waitFor("the AI to listen") { calls.live.value?.phase == LiveScreeningState.Phase.LISTENING }
        settle(100)
        shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).triggerOnResults(
            android.os.Bundle().apply { putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) })
        settle(100)
    }

    private fun settle(ms: Long = 200) { repeat((ms / 20).toInt()) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(2) } }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.nanoTime() + 20_000_000_000
        while (!cond()) {
            assertWithMessage("waiting for: $what (asked ${telecom.asked}, screen ${calls.call.value?.state}, said ${voice.said})").that(System.nanoTime()).isLessThan(until)
            settle(100)
        }
    }

    private fun history(): List<CallRecordEntity> = runBlocking {
        dbs.calls.query("SELECT id FROM call_records ORDER BY id", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }.map { log.get(it)!! }
    }

    /** Where a call from [number] ends up: "rings", "AI" or "declined". */
    private fun routeOf(number: String?): String {
        val before = telecom.asked.size
        val id = telecom.incoming(number)
        var route: String? = null
        waitFor("a decision for $number") {
            route = when {
                "reject" in telecom.asked.drop(before) -> "declined"
                calls.call.value?.state == CallUiState.AI_SCREENING || "answer" in telecom.asked.drop(before) -> "AI"
                shadowOf(context.getSystemService(android.app.NotificationManager::class.java)).getNotification(CallNotifications.ID_CALL) != null -> "rings"
                else -> null
            }
            route != null
        }
        telecom.hangUp(id)
        waitFor("the call to clear") { calls.call.value == null }
        settle(1_000)
        return route!!
    }

    // ── 3 · who reaches the user, per mode ──

    @Test fun `strict rings only for family and sends everyone else to the AI`() {
        runBlocking { settings.setSensitivity(Sensitivity.STRICT); family.add(listOf(FamilyMember(MOM, "Mom"), FamilyMember(UNSAVED_BROTHER, "Bhai"))) }
        start()
        assertThat(routeOf(MOM)).isEqualTo("rings")
        assertThat(routeOf(UNSAVED_BROTHER)).isEqualTo("rings")
        assertThat(routeOf(FRIEND)).isEqualTo("AI")
        assertThat(routeOf(STRANGER)).isEqualTo("AI")
        assertThat(routeOf(null)).isEqualTo("AI") // hidden number
    }

    @Test fun `balanced rings for contacts and family and sends unknown callers to the AI`() {
        runBlocking { settings.setSensitivity(Sensitivity.BALANCED); family.add(listOf(FamilyMember(UNSAVED_BROTHER, "Bhai"))) }
        start()
        assertThat(routeOf(FRIEND)).isEqualTo("rings")
        assertThat(routeOf(UNSAVED_BROTHER)).isEqualTo("rings")
        assertThat(routeOf(STRANGER)).isEqualTo("AI")
        assertThat(routeOf(null)).isEqualTo("AI")
    }

    @Test fun `contacts only rings for saved contacts, and family who aren't saved go to the AI`() {
        runBlocking { settings.setSensitivity(Sensitivity.CONTACTS_ONLY); family.add(listOf(FamilyMember(MOM, "Mom"), FamilyMember(UNSAVED_BROTHER, "Bhai"))) }
        start()
        assertThat(routeOf(MOM)).isEqualTo("rings")
        assertThat(routeOf(FRIEND)).isEqualTo("rings")
        assertThat(routeOf(UNSAVED_BROTHER)).isEqualTo("AI")
        assertThat(routeOf(STRANGER)).isEqualTo("AI")
    }

    @Test fun `a number the user blocked is declined, and with screening off everyone else rings`() {
        runBlocking { rules.add(RuleType.BLOCK, STRANGER, "test"); settings.setScreeningOn(false) }
        start()
        assertThat(routeOf(STRANGER)).isEqualTo("declined")
        assertThat(routeOf(OTHER_STRANGER)).isEqualTo("rings")
        assertThat(history().first().outcome).isEqualTo(CallOutcome.BLOCKED)
    }

    // ── 3.4 · balanced weighs what the caller wants ──

    @Test fun `balanced connects a caller with a real reason and keeps a scam away`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        start()
        val courier = telecom.incoming(STRANGER)
        callerSays("Hi, this is Rohan from Blue Dart, I have a package for you at the gate")
        waitFor("the user to be rung") { calls.call.value?.state == CallUiState.AI_ESCALATED }
        assertThat(telecom.asked).doesNotContain("disconnect")
        telecom.hangUp(courier)
        waitFor("the call to clear") { calls.call.value == null }
        settle(1_000)

        val scammer = telecom.incoming(OTHER_STRANGER)
        callerSays("Your bank account is blocked, tell me the OTP immediately or police will arrest you")
        waitFor("the AI to end it") { telecom.state(scammer) == Call.STATE_DISCONNECTED }
        waitFor("the result") { history().last().outcome == CallOutcome.AI_REJECTED }
        assertThat(history().first().intent).isEqualTo(CallerIntent.DELIVERY)
        assertThat(history().last().intent).isEqualTo(CallerIntent.SCAM_URGENCY)
    }

    @Test fun `a caller the AI connects but nobody answers is asked for a voice note`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        hear(speechSeconds = 3)
        start()
        telecom.incoming(STRANGER)
        callerSays("Hi, this is Rohan from Blue Dart, I have a package for you at the gate")
        waitFor("the user to be rung") { calls.call.value?.state == CallUiState.AI_ESCALATED }
        settle(31_000)
        waitFor("the voice note") { runBlocking { history().singleOrNull()?.let { log.voiceNote(it.id) } } != null }
        assertThat(voice.said.any { it.startsWith("Sorry, they aren't answering") }).isTrue()
        waitFor("the call to be filed") { history().single().outcome == CallOutcome.MESSAGE_TAKEN }
    }

    // ── 6 · voice note ──

    @Test fun `a caller the AI doesn't connect is asked for a voice note, which is saved with the call`() {
        runBlocking { settings.setSensitivity(Sensitivity.STRICT) } // a vague caller is never connected in Strict
        hear(speechSeconds = 4)
        start()
        val id = telecom.incoming(STRANGER)
        waitFor("the call to be over") { telecom.state(id) == Call.STATE_DISCONNECTED && calls.call.value == null }
        waitFor("the voice note") { runBlocking { history().singleOrNull()?.let { log.voiceNote(it.id) } } != null }
        settle(1_000)

        assertThat(voice.said.single { "voice note after the beep" in it }).contains("how urgent it is")
        val row = history().single()
        assertThat(row.e164).isEqualTo("+91" + STRANGER.takeLast(10))
        assertThat(row.outcome).isEqualTo(CallOutcome.MESSAGE_TAKEN)
        assertThat(row.decision).isEqualTo(ScreeningDecision.SCREEN_WITH_AI)
        val note = runBlocking { log.voiceNoteAudio(row.id) }!!
        assertThat(note.durationMs).isIn(com.google.common.collect.Range.closed(3_500L, 6_500L)) // the speech, not the silence after it
        assertThat(note.pcm.maxOf { kotlin.math.abs(it.toInt()) }).isGreaterThan(10_000)
        waitFor("the notification") { shadowOf(context.getSystemService(android.app.NotificationManager::class.java)).allNotifications.any { it.channelId == "voice_notes" } }
    }

    @Test fun `a caller who hangs up while recording still leaves the voice note`() {
        runBlocking { settings.setSensitivity(Sensitivity.STRICT) }
        hear(speechSeconds = 30, msPerFrame = 2)
        start()
        val id = telecom.incoming(STRANGER)
        waitFor("the recording") { calls.live.value?.phase == LiveScreeningState.Phase.RECORDING && heardMs in 2_000..5_000 }
        telecom.hangUp(id) // still talking
        waitFor("the voice note") { runBlocking { history().singleOrNull()?.let { log.voiceNote(it.id) } } != null }
        waitFor("the call to be filed") { history().single().outcome == CallOutcome.MESSAGE_TAKEN }
        assertThat(runBlocking { log.voiceNoteAudio(1) }!!.durationMs).isAtLeast(1_500L)
    }

    @Test fun `when Android gives the AI only silence the user is rung instead`() {
        runBlocking { settings.setSensitivity(Sensitivity.STRICT) }
        hear(silence = true)
        start()
        telecom.incoming(STRANGER)
        waitFor("the user to be rung") { calls.call.value?.state == CallUiState.AI_ESCALATED }
        settle(500)
        assertThat(telecom.asked).doesNotContain("disconnect")
        assertThat(runBlocking { settings.current().callerAudioBlocked }).isTrue()
        assertThat(runBlocking { dbs.calls.voiceNotes().exists(1) }).isFalse()
    }

    // ── 4 · notes ──

    @Test fun `a note typed during a call is saved while the call goes on, and survives its end`() {
        start()
        val id = telecom.outgoing(FRIEND)
        waitFor("the call screen") { calls.call.value?.state == CallUiState.ACTIVE }
        val key = calls.call.value!!.noteKey
        calls.setNote(key, "Send the")
        calls.setNote(key, "Send the rent receipt")
        assertThat(calls.call.value!!.noteSave).isEqualTo(NoteSave.SAVING)
        waitFor("the note to be saved") { calls.call.value?.noteSave == NoteSave.SAVED }
        assertThat(telecom.state(id)).isEqualTo(Call.STATE_ACTIVE) // still talking
        assertThat(history().single().note).isEqualTo("Send the rent receipt")

        calls.setNote(key, "Send the rent receipt by Friday")
        telecom.hangUp(id) // right after the last letter, before the pause that saves it
        waitFor("the call to clear") { calls.call.value == null }
        waitFor("the last words") { history().single().note == "Send the rent receipt by Friday" }
        assertThat(history()).hasSize(1)
        assertThat(history().single().outcome).isEqualTo(CallOutcome.ALLOWED)
    }

    @Test fun `a note belongs to the call it was opened for, not to the one that takes its place`() {
        start()
        val first = telecom.outgoing(FRIEND)
        waitFor("the first call") { calls.call.value?.state == CallUiState.ACTIVE }
        val key = calls.call.value!!.noteKey
        calls.setNote(key, "For Priya")
        waitFor("saved") { calls.call.value?.noteSave == NoteSave.SAVED }
        telecom.hangUp(first)
        waitFor("cleared") { calls.call.value == null }
        telecom.outgoing(OTHER_STRANGER)
        waitFor("the second call") { calls.call.value?.state == CallUiState.ACTIVE }
        assertThat(calls.call.value!!.note).isNull()
        calls.setNote(key, "a late letter") // from a panel that was still showing the first call
        settle(1_000)
        assertThat(calls.call.value!!.note).isNull()
        assertThat(history().map { it.note }).containsExactly("For Priya")
    }

    private companion object {
        const val RATE = 16_000
        const val MOM = "+919811100001"
        const val FRIEND = "+919811100002"
        const val UNSAVED_BROTHER = "+919811100003"
        const val STRANGER = "+919811100004"
        const val OTHER_STRANGER = "+919811100005"
    }
}
