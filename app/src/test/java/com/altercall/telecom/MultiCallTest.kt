package com.altercall.telecom

import com.altercall.telecom.MultiCall.Line
import com.altercall.telecom.MultiCall.State
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MultiCallTest {
    private val mom = Line(1, "Mom", State.ACTIVE, canHold = true)
    private val priya = Line(2, "Priya", State.HOLDING, canHold = true)

    @Test fun `one active call can add a call and hold, nothing else`() {
        val p = MultiCall.plan(listOf(mom), focusKey = 1)
        assertThat(p.canAddCall).isTrue()
        assertThat(p.canHold).isTrue()
        assertThat(p.canSwap).isFalse()
        assertThat(p.canMerge).isFalse()
        assertThat(p.others).isEmpty()
    }

    @Test fun `active plus held offers swap and merge, shows the held call, and no third call`() {
        val p = MultiCall.plan(listOf(mom.copy(canMerge = true), priya), focusKey = 1)
        assertThat(p.canSwap).isTrue()
        assertThat(p.canMerge).isTrue()
        assertThat(p.canAddCall).isFalse()
        assertThat(p.others).containsExactly(MultiCall.Other(2, "Priya", "On hold"))
    }

    @Test fun `a call ringing while you talk is call waiting`() {
        val ringing = Line(3, "+91 98200 11223", State.RINGING)
        val p = MultiCall.plan(listOf(mom, ringing), focusKey = 3)
        assertThat(p.waitingBehind).isEqualTo("Mom")
        assertThat(p.others.single().status).isEqualTo("On call")
    }

    @Test fun `a lone ringing call is not call waiting`() {
        assertThat(MultiCall.plan(listOf(Line(3, "X", State.RINGING)), focusKey = 3).waitingBehind).isNull()
    }

    @Test fun `a conference lists its participants and hides them from the other calls`() {
        val conf = Line(10, "Conference call", State.ACTIVE, conference = true, canHold = true)
        val a = Line(11, "Mom", State.ACTIVE, parentKey = 10, canSeparate = true, canDisconnect = true)
        val b = Line(12, "Priya", State.ACTIVE, parentKey = 10, canSeparate = false, canDisconnect = true)
        val p = MultiCall.plan(listOf(conf, a, b), focusKey = 10)
        assertThat(p.participants.map { it.label }).containsExactly("Mom", "Priya").inOrder()
        assertThat(p.participants.first().canSeparate).isTrue()
        assertThat(p.participants.last().canSeparate).isFalse()
        assertThat(p.others).isEmpty()
        assertThat(p.canAddCall).isTrue()
    }

    @Test fun `while the AI screener owns the call, no call controls are offered`() {
        val p = MultiCall.plan(listOf(mom.copy(aiBusy = true, canMerge = true), priya), focusKey = 1)
        assertThat(p.canHold).isFalse()
        assertThat(p.canSwap).isFalse()
        assertThat(p.canMerge).isFalse()
        assertThat(p.canAddCall).isFalse()
    }

    @Test fun `an unknown focus gives an empty plan`() {
        assertThat(MultiCall.plan(listOf(mom), focusKey = 99)).isEqualTo(MultiCall.Plan())
    }
}
