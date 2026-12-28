package com.altercall.ai

import com.altercall.ai.ScreeningStateMachine.Action
import com.altercall.ai.ScreeningStateMachine.Event
import com.altercall.ai.ScreeningStateMachine.Resolution
import com.altercall.ai.ScreeningStateMachine.State
import com.altercall.domain.CallerIntent
import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScreeningStateMachineTest {
    private fun sm(s: Sensitivity = Sensitivity.BALANCED) =
        ScreeningStateMachine(IntentClassifier(), ScreeningStateMachine.Script("Deep"), s)

    @Test fun greetingUsesUserName() {
        val a = sm().on(Event.Start)
        assertThat((a.single() as Action.Speak).text).contains("assistant for Deep")
    }

    /** Silence gets one last chance to speak, as a voice note, before the call ends (1.5.0). */
    @Test fun deadAirAsksForAVoiceNoteThenRejects() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        assertThat((m.on(Event.DeadAir).single() as Action.Speak).text).contains("voice note after the beep")
        assertThat(m.on(Event.SpeechDone).single()).isInstanceOf(Action.RecordVoiceNote::class.java)
        val a = m.on(Event.NoVoiceNote(captureBlocked = false))
        assertThat((a.last() as Action.Speak).text).contains("does not accept unsolicited calls")
        assertThat(m.on(Event.SpeechDone)).containsExactly(Action.Disconnect)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.REJECTED_DEAD_AIR))
    }

    @Test fun aVoiceNoteIsThankedForAndEndsTheCall() {
        val m = sm(Sensitivity.STRICT); m.on(Event.Start); m.on(Event.SpeechDone)
        m.on(Event.Heard("hello", true)); m.on(Event.SpeechDone)
        val ask = m.on(Event.Heard("hello hello", true)).filterIsInstance<Action.Speak>().single().text
        assertThat(ask).contains("voice note"); assertThat(ask).contains("how urgent"); assertThat(ask).contains("recorded")
        assertThat(m.on(Event.SpeechDone)).containsExactly(Action.RecordVoiceNote(ScreeningStateMachine.VOICE_NOTE_MAX_MS, ScreeningStateMachine.DEAD_AIR_MS))
        assertThat((m.on(Event.VoiceNoteLeft).single() as Action.Speak).text).contains("saved")
        assertThat(m.on(Event.SpeechDone)).containsExactly(Action.Disconnect)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.MESSAGE_TAKEN))
    }

    @Test fun noVoiceNoteEndsPolitelyWithoutClaimingOne() {
        val m = sm(Sensitivity.STRICT); m.on(Event.Start); m.on(Event.SpeechDone)
        m.on(Event.Heard("hello", true)); m.on(Event.SpeechDone); m.on(Event.Heard("hello hello", true)); m.on(Event.SpeechDone)
        assertThat((m.on(Event.NoVoiceNote(captureBlocked = false)).single() as Action.Speak).text).doesNotContain("saved")
        m.on(Event.SpeechDone)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.NO_MESSAGE))
    }

    /** A phone that keeps the caller's voice from the AI must not look like a caller who said nothing. */
    @Test fun aBlockedMicrophoneRingsTheUserInsteadOfHangingUp() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone); m.on(Event.DeadAir); m.on(Event.SpeechDone)
        val a = m.on(Event.NoVoiceNote(captureBlocked = true))
        assertThat(a.filterIsInstance<Action.FailOpen>()).hasSize(1)
        assertThat(a).doesNotContain(Action.Disconnect)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.FAILED_OPEN))
    }

    @Test fun aConnectedCallNobodyAnswersEndsInAVoiceNoteOnce() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        m.on(Event.Heard("this is ravi from amazon with your parcel delivery", true))
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.ESCALATED))
        assertThat((m.on(Event.UserDidNotAnswer).single() as Action.Speak).text).contains("aren't answering")
        m.on(Event.SpeechDone)
        // The user was already rung, so a blocked microphone doesn't ring them a second time.
        assertThat(m.on(Event.NoVoiceNote(captureBlocked = true)).filterIsInstance<Action.FailOpen>()).isEmpty()
        m.on(Event.SpeechDone)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.NO_MESSAGE))
        assertThat(m.on(Event.UserDidNotAnswer)).isEmpty()
    }

    @Test fun takingOverStopsTheVoiceNote() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone); m.on(Event.DeadAir); m.on(Event.SpeechDone)
        assertThat(m.on(Event.UserTakeOver)).containsExactly(Action.StopAudio)
        assertThat(m.on(Event.VoiceNoteLeft)).isEmpty()
    }

    @Test fun scamRejected() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        m.on(Event.Heard("your account will be blocked, share the otp now", true))
        m.on(Event.SpeechDone)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.REJECTED_SPAM))
    }

    @Test fun deliveryEscalates() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        val a = m.on(Event.Heard("this is ravi from amazon with your parcel delivery", true))
        val esc = a.filterIsInstance<Action.EscalateToUser>().single()
        assertThat(esc.result.intent).isEqualTo(CallerIntent.DELIVERY)
        assertThat(m.state).isEqualTo(State.Resolved(Resolution.ESCALATED))
    }

    @Test fun ambiguousProbesOnceThenEscalatesWithCombinedContext() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        val first = m.on(Event.Heard("hello who is this", true))
        assertThat(first.filterIsInstance<Action.Speak>().single().text).contains("clarify")
        m.on(Event.SpeechDone)
        val second = m.on(Event.Heard("I am calling from the clinic about your appointment", true))
        val esc = second.filterIsInstance<Action.EscalateToUser>().single()
        assertThat(esc.summary).contains("hello who is this")
    }

    @Test fun strictTakesMessageWhenStillVague() {
        val m = sm(Sensitivity.STRICT); m.on(Event.Start); m.on(Event.SpeechDone)
        m.on(Event.Heard("hello", true)); m.on(Event.SpeechDone)
        m.on(Event.Heard("hello hello", true))
        assertThat(m.state).isEqualTo(State.TakingMessage)
    }

    @Test fun vadSpeechWithoutTranscriptIsNotSilence() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        val a = m.on(Event.Heard("", vadDetectedSpeech = true))
        assertThat(m.state).isInstanceOf(State.Probing::class.java)
        assertThat(a.filterIsInstance<Action.Classified>().single().result.intent).isEqualTo(CallerIntent.UNKNOWN)
    }

    @Test fun engineFailureFailsOpen() {
        val m = sm(); m.on(Event.Start)
        val a = m.on(Event.EngineFailure("tts init"))
        assertThat(a.filterIsInstance<Action.FailOpen>()).hasSize(1)
        assertThat(a).doesNotContain(Action.Disconnect)
    }

    @Test fun takeOverStopsAudioFromAnyState() {
        val m = sm(); m.on(Event.Start); m.on(Event.SpeechDone)
        assertThat(m.on(Event.UserTakeOver)).containsExactly(Action.StopAudio)
        assertThat(m.on(Event.DeadAir)).isEmpty()
    }
}
