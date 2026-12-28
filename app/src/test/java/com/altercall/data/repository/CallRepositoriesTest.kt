package com.altercall.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.altercall.ai.guard.Guardian
import com.altercall.ai.voicenote.MuLaw
import com.altercall.data.local.CallRecordEntity
import com.altercall.data.local.TranscriptTurnEntity
import com.altercall.data.local.VoiceNoteEntity
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import com.altercall.domain.Speaker
import com.altercall.testing.TestDatabases
import com.altercall.testing.callRecord
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Notes, voice notes and family in the call database (1.5.0). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CallRepositoriesTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val dbs = TestDatabases(context)
    private val calls = CallLogRepository(dbs.holder)

    @After fun tearDown() = dbs.close()

    private fun screened(at: Long = 1_000, note: String? = null) = callRecord("+919811100004", at, ScreeningDecision.SCREEN_WITH_AI, CallOutcome.AI_REJECTED, note)
    private fun recording(callId: Long, pcm: ShortArray = ShortArray(16_000) { 1_000 }) = VoiceNoteEntity(callId, MuLaw.encode(pcm), 16_000, 1_000, 5_000)

    // ── voice notes ──

    @Test fun `a voice note is stored with its call, plays back and is new until it is heard`() = runBlocking<Unit> {
        val id = calls.insert(screened())
        assertThat(calls.saveVoiceNote(recording(id))).isTrue()
        assertThat(calls.get(id)!!.outcome).isEqualTo(CallOutcome.MESSAGE_TAKEN)
        val audio = calls.voiceNoteAudio(id)!!
        assertThat(audio.sampleRate).isEqualTo(16_000)
        assertThat(audio.durationMs).isEqualTo(1_000)
        assertThat(audio.pcm[500].toDouble()).isWithin(40.0).of(1_000.0)
        assertThat(calls.observeVoiceNotes().first().single().heardAt).isNull()
        calls.markVoiceNoteHeard(id)
        val heard = calls.observeVoiceNotes().first().single().heardAt
        assertThat(heard).isNotNull()
        calls.markVoiceNoteHeard(id) // played again: the first time counts
        assertThat(calls.observeVoiceNotes().first().single().heardAt).isEqualTo(heard)
    }

    @Test fun `the call ends as a voice note whichever is written first`() = runBlocking<Unit> {
        val ended = calls.insert(screened())
        calls.finish(ended) { it.copy(outcome = CallOutcome.AI_REJECTED, durationMs = 30_000) }
        calls.saveVoiceNote(recording(ended))
        val recorded = calls.insert(screened())
        calls.saveVoiceNote(recording(recorded))
        calls.finish(recorded) { it.copy(outcome = CallOutcome.AI_REJECTED, durationMs = 30_000) }
        for (id in listOf(ended, recorded)) calls.get(id)!!.let {
            assertThat(it.outcome).isEqualTo(CallOutcome.MESSAGE_TAKEN)
            assertThat(it.durationMs).isEqualTo(30_000)
        }
    }

    @Test fun `a voice note for a call cleared meanwhile is dropped`() = runBlocking<Unit> {
        val id = calls.insert(screened())
        calls.clearAll()
        assertThat(calls.saveVoiceNote(recording(id))).isFalse()
        assertThat(calls.observeVoiceNotes().first()).isEmpty()
    }

    @Test fun `clearing the history deletes the voice notes with it`() = runBlocking<Unit> {
        val id = calls.insert(screened())
        calls.saveVoiceNote(recording(id))
        calls.clearAll()
        assertThat(calls.voiceNote(id)).isNull()
    }

    // ── typed notes ──

    @Test fun `changes from several places at once don't undo each other`() = runBlocking<Unit> {
        val id = calls.insert(screened())
        (1..40).map { n ->
            async(Dispatchers.IO) { calls.edit(id) { r -> if (n % 2 == 0) r.copy(durationMs = r.durationMs + 1) else r.copy(note = r.note.orEmpty() + "x") } }
        }.awaitAll()
        val r = calls.get(id)!!
        assertThat(r.durationMs).isEqualTo(20)
        assertThat(r.note).isEqualTo("x".repeat(20))
    }

    @Test fun `recent notes are the calls with a note, newest first`() = runBlocking<Unit> {
        calls.insert(screened(at = 1, note = "old")); calls.insert(screened(at = 2)); calls.insert(screened(at = 3, note = "  ")); calls.insert(screened(at = 4, note = "new"))
        assertThat(calls.observeNotes().first().map { it.note }).containsExactly("new", "old").inOrder()
    }

    @Test fun `the clean-up removes what the caller said but never a note the user typed`() = runBlocking<Unit> {
        val plain = calls.insert(screened(at = 10))
        val noted = calls.insert(screened(at = 20, note = "Plumber, 500 rupees").copy(summary = "Wants to visit"))
        val recent = calls.insert(screened(at = 1_000))
        for (id in listOf(plain, noted, recent)) {
            calls.saveVoiceNote(recording(id))
            calls.appendTurn(TranscriptTurnEntity(callId = id, speaker = Speaker.CALLER, text = "hello", atMs = 1))
        }
        calls.purgeOlderThan(500)
        assertThat(calls.get(plain)).isNull()
        assertThat(calls.get(noted)!!.note).isEqualTo("Plumber, 500 rupees")
        assertThat(calls.get(noted)!!.summary).isNull()
        assertThat(calls.voiceNote(noted)).isNull()
        assertThat(calls.transcript(noted)).isEmpty()
        assertThat(calls.voiceNote(recent)).isNotNull()
        assertThat(calls.transcript(recent)).hasSize(1)
    }

    // ── family ──

    private fun family(): FamilyRepository {
        shadowOf(context.getSystemService(android.telephony.TelephonyManager::class.java)).setSimCountryIso("in")
        val cc = CountryCodeProvider(context)
        return FamilyRepository(dbs.holder, SmsRepository(dbs.holder, cc), cc)
    }

    @Test fun `family is recognised however the number is written, and guardians count too`() = runBlocking<Unit> {
        val f = family()
        assertThat(f.add(listOf(FamilyMember("098111 00001", "Mom")))).isEqualTo(1)
        SmsRepository(dbs.holder, CountryCodeProvider(context)).addGuardian(Guardian("+91 98111 00009", "Didi"))
        for (n in listOf("+919811100001", "9811100001", "09811100001", "+919811100009")) assertThat(f.isFamily(n)).isTrue()
        for (n in listOf(null, "", "+919811100002", "11100001")) assertThat(f.isFamily(n)).isFalse()
        assertThat(f.observeAll().first().map { it.name }).containsExactly("Mom", "Didi").inOrder()
    }

    @Test fun `the same person isn't added twice, removing works and the list has a limit`() = runBlocking<Unit> {
        val f = family()
        f.add(listOf(FamilyMember("+919811100001", "Mom")))
        assertThat(f.add(listOf(FamilyMember("9811100001", "Mummy"), FamilyMember("+919811100002", "Dad")))).isEqualTo(1)
        assertThat(f.observeMembers().first().map { it.name }).containsExactly("Mom", "Dad").inOrder()
        assertThat(f.add((10..30).map { FamilyMember("+9198111000$it", "P$it") })).isEqualTo(-1) // all or nobody
        assertThat(f.observeMembers().first()).hasSize(2)
        f.remove("+919811100001")
        assertThat(f.observeMembers().first().map { it.name }).containsExactly("Dad")
    }
}
