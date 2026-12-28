package com.altercall.ai

import com.altercall.ai.ConnectPolicy.Decision.CONNECT
import com.altercall.ai.ConnectPolicy.Decision.VOICE_NOTE
import com.altercall.ai.ScreeningStateMachine.Action
import com.altercall.ai.ScreeningStateMachine.Event
import com.altercall.ai.ScreeningStateMachine.Resolution
import com.altercall.ai.ScreeningStateMachine.State
import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** 1.5.0: after the AI has listened, intent and spam risk together decide whether the user is rung. */
class ConnectPolicyTest {

    private val delivery = "Hello, Amazon delivery, your parcel is at the gate"

    private fun talk(mode: Sensitivity, risk: Double, contact: String? = null, vararg said: String): State {
        val m = ScreeningStateMachine(IntentClassifier(), ScreeningStateMachine.Script("Asha"), mode, ReceptionistRules.DEFAULT, risk, contact)
        m.on(Event.Start); m.on(Event.SpeechDone)
        for (line in said) { m.on(Event.Heard(line, vadDetectedSpeech = true)); if (m.state is State.Probing) m.on(Event.SpeechDone) }
        return m.state
    }
    private val connected = State.Resolved(Resolution.ESCALATED)

    @Test fun `Balanced connects a believable caller unless the number is high risk`() {
        assertThat(talk(Sensitivity.BALANCED, 0.27, null, delivery)).isEqualTo(connected)
        assertThat(talk(Sensitivity.BALANCED, 0.60, null, delivery)).isEqualTo(connected)
        assertThat(talk(Sensitivity.BALANCED, 0.90, null, delivery)).isEqualTo(State.TakingMessage)
    }

    @Test fun `a caller who stays vague is connected only in Balanced and only from a low-risk number`() {
        val vague = arrayOf("hello", "hello hello")
        assertThat(talk(Sensitivity.BALANCED, 0.27, null, *vague)).isEqualTo(connected)
        assertThat(talk(Sensitivity.BALANCED, 0.65, null, *vague)).isEqualTo(State.TakingMessage) // hidden number
        assertThat(talk(Sensitivity.STRICT, 0.05, null, *vague)).isEqualTo(State.TakingMessage)
        assertThat(talk(Sensitivity.CONTACTS_ONLY, 0.05, null, *vague)).isEqualTo(State.TakingMessage)
    }

    @Test fun `a saved contact the AI answers in Strict is always connected, by name`() {
        assertThat(talk(Sensitivity.STRICT, 0.0, "Ravi", "hello", "hello hello")).isEqualTo(connected)
        val m = ScreeningStateMachine(IntentClassifier(), ScreeningStateMachine.Script("Asha"), Sensitivity.STRICT, contactName = "Ravi")
        m.on(Event.Start); m.on(Event.SpeechDone)
        val a = m.on(Event.Heard(delivery, vadDetectedSpeech = true))
        assertThat(a.filterIsInstance<Action.EscalateToUser>().single().summary).startsWith("Ravi · ")
    }

    @Test fun `the thresholds, in one table`() {
        for ((risk, expected) in listOf(0.0 to CONNECT, 0.69 to CONNECT, 0.70 to VOICE_NOTE, 1.0 to VOICE_NOTE)) {
            assertWithMessage("genuine at $risk").that(ConnectPolicy.forGenuineCaller(risk)).isEqualTo(expected)
        }
        for ((risk, expected) in listOf(0.0 to CONNECT, 0.34 to CONNECT, 0.35 to VOICE_NOTE)) {
            assertWithMessage("vague at $risk").that(ConnectPolicy.forVagueCaller(risk, Sensitivity.BALANCED, false)).isEqualTo(expected)
        }
    }
}
