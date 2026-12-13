package com.altercall.ai

import com.altercall.ai.ScreeningStateMachine.Action
import com.altercall.ai.ScreeningStateMachine.Event
import com.altercall.ai.ScreeningStateMachine.Resolution
import com.altercall.ai.ScreeningStateMachine.State
import com.altercall.ai.receptionist.CallQuickReplies
import com.altercall.ai.receptionist.ReceptionistRules
import com.altercall.ai.receptionist.RuleAction
import com.altercall.ai.receptionist.TimeWaster
import com.altercall.domain.CallerIntent
import com.altercall.domain.Sensitivity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ReceptionistTest {
    private fun sm(rules: ReceptionistRules = ReceptionistRules.DEFAULT) =
        ScreeningStateMachine(IntentClassifier(), ScreeningStateMachine.Script("Asha"), Sensitivity.BALANCED, rules)

    private fun ScreeningStateMachine.answer(text: String): List<Action> {
        on(Event.Start); on(Event.SpeechDone)
        return on(Event.Heard(text, vadDetectedSpeech = true))
    }

    private val delivery = "Hello, Amazon delivery, your parcel is at the gate"
    private val scam = "This is your bank, your account will be blocked, share the otp immediately"

    @Test fun defaultsAreUnchanged() {
        val m = sm()
        assertThat(m.answer(delivery).filterIsInstance<Action.EscalateToUser>()).hasSize(1)
        val s = sm(); s.answer(scam); s.on(Event.SpeechDone)
        assertThat((s.state as State.Resolved).resolution).isEqualTo(Resolution.REJECTED_SPAM)
    }

    @Test fun deliveryRuleRepliesAndHangsUp() {
        val m = sm(ReceptionistRules(delivery = RuleAction.ReplyAndEnd(ReceptionistRules.DELIVERY_REPLIES[1])))
        val actions = m.answer(delivery)
        assertThat(actions).contains(Action.Speak(ReceptionistRules.DELIVERY_REPLIES[1]))
        assertThat(actions.filterIsInstance<Action.EscalateToUser>()).isEmpty()
        assertThat(m.on(Event.SpeechDone)).containsExactly(Action.Disconnect)
        assertThat((m.state as State.Resolved).resolution).isEqualTo(Resolution.REPLIED)
    }

    @Test fun appointmentRuleTakesAMessage() {
        val m = sm(ReceptionistRules(appointments = RuleAction.TakeMessage))
        m.answer("Hello, this is the clinic, regarding your appointment with the doctor tomorrow")
        assertThat(m.state).isEqualTo(State.TakingMessage)
    }

    @Test fun familyIsNeverDeclinedOrKeptBusy() {
        val rules = ReceptionistRules(personal = RuleAction.Decline)
        assertThat(rules.actionFor(CallerIntent.PERSONAL)).isEqualTo(RuleAction.Ring)
        assertThat(ReceptionistRules(personal = RuleAction.KeepBusy).actionFor(CallerIntent.PERSONAL)).isEqualTo(RuleAction.Ring)
        assertThat(ReceptionistRules(delivery = RuleAction.KeepBusy).actionFor(CallerIntent.DELIVERY)).isEqualTo(RuleAction.Ring)
    }

    @Test fun timeWasterKeepsAScammerTalkingThenSaysGoodbye() {
        val m = sm(ReceptionistRules(scams = RuleAction.KeepBusy))
        assertThat(m.answer(scam)).contains(Action.Speak(TimeWaster.LINES[0]))
        val spoken = mutableListOf(TimeWaster.LINES[0])
        repeat(TimeWaster.MAX_TURNS + 5) {
            if (m.state is State.Resolved) return@repeat
            m.on(Event.SpeechDone).filterIsInstance<Action.Speak>().forEach { spoken += it.text }
            if (m.state is State.Resolved) return@repeat
            m.on(Event.Heard("hello madam, tell me the otp quickly", vadDetectedSpeech = true)).filterIsInstance<Action.Speak>().forEach { spoken += it.text }
        }
        assertThat(spoken).containsAtLeastElementsIn(TimeWaster.LINES).inOrder()
        assertThat(spoken.last()).isEqualTo(TimeWaster.GOODBYE)
        assertThat((m.state as State.Resolved).resolution).isEqualTo(Resolution.REJECTED_SPAM)
        // never says anything that looks like a number, code or name
        spoken.forEach { assertThat(it).doesNotContainMatch("""\d{3,}""") }
    }

    @Test fun scammerHangingUpEndsTheTimeWaster() {
        val m = sm(ReceptionistRules(scams = RuleAction.KeepBusy))
        m.answer(scam); m.on(Event.SpeechDone)
        m.on(Event.CallerHungUp)
        assertThat((m.state as State.Resolved).resolution).isEqualTo(Resolution.CALLER_HUNG_UP)
    }

    @Test fun userQuickReplySpeaksAndEitherEndsOrKeepsListening() {
        val m = sm()
        m.on(Event.Start); m.on(Event.SpeechDone)
        val keep = CallQuickReplies.forIntent(CallerIntent.DELIVERY).first { !it.endsCall }
        assertThat(m.on(Event.UserReply(keep.text, keep.endsCall))).containsExactly(Action.StopAudio, Action.Speak(keep.text)).inOrder()
        assertThat(m.on(Event.SpeechDone).single()).isInstanceOf(Action.Listen::class.java)

        val end = CallQuickReplies.forIntent(CallerIntent.DELIVERY).first { it.endsCall }
        m.on(Event.UserReply(end.text, end.endsCall))
        m.on(Event.SpeechDone)
        assertThat((m.state as State.Resolved).resolution).isEqualTo(Resolution.REPLIED)
    }

    @Test fun everyIntentHasRepliesAndOneThatHoldsForRealCallers() {
        for (i in CallerIntent.entries + listOf(null)) {
            val r = CallQuickReplies.forIntent(i)
            assertThat(r).isNotEmpty()
            if (i != CallerIntent.TELEMARKETING && i != CallerIntent.SCAM_URGENCY) assertThat(r.any { !it.endsCall }).isTrue()
        }
    }

    @Test fun rulesRoundTripThroughStorage() {
        val all = listOf(RuleAction.Ring, RuleAction.TakeMessage, RuleAction.Decline, RuleAction.KeepBusy, RuleAction.ReplyAndEnd("Leave it at the door: thanks!"))
        for (a in all) assertThat(ReceptionistRules.decode(ReceptionistRules.encode(a), RuleAction.Ring)).isEqualTo(a)
        assertThat(ReceptionistRules.decode(null, RuleAction.Decline)).isEqualTo(RuleAction.Decline)
        assertThat(ReceptionistRules.decode("SOMETHING_NEW", RuleAction.Decline)).isEqualTo(RuleAction.Decline)
        assertThat(ReceptionistRules.decode("REPLY:", RuleAction.Ring)).isEqualTo(RuleAction.Ring)
    }
}
