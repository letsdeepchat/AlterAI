package com.altercall.ai.copilot

import com.altercall.domain.CallerIntent
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class CallCopilotTest {

    private val tz = TimeZone.getTimeZone("Asia/Kolkata")
    /** Friday 11 Dec 2026, 14:00 IST. */
    private val now = Calendar.getInstance(tz).apply { clear(); set(2026, Calendar.DECEMBER, 11, 14, 0) }.timeInMillis

    private fun at(daysAhead: Int, h: Int, m: Int = 0) =
        Calendar.getInstance(tz).apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, daysAhead); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m) }.timeInMillis

    @Test fun `spoken times`() {
        assertThat(SpokenTime.parse("call me back tomorrow at 5", now, tz)).isEqualTo(at(1, 17))
        assertThat(SpokenTime.parse("come at 11:30 am", now, tz)).isEqualTo(at(1, 11, 30)) // 11:30 today has passed
        assertThat(SpokenTime.parse("I'll be there at 6 pm", now, tz)).isEqualTo(at(0, 18))
        assertThat(SpokenTime.parse("in 2 hours", now, tz)).isEqualTo(now + 2 * 3_600_000L)
        assertThat(SpokenTime.parse("see you on Monday morning", now, tz)).isEqualTo(at(3, 10))
        assertThat(SpokenTime.parse("pay by 20 dec", now, tz)).isEqualTo(at(9, 10))
        assertThat(SpokenTime.parse("tonight", now, tz)).isEqualTo(at(0, 19))
        assertThat(SpokenTime.parse("the market has 10 items", now, tz)).isNull()
        assertThat(SpokenTime.parse("hello how are you", now, tz)).isNull()
    }

    @Test fun `a screened delivery call becomes a summary with a timed action`() {
        val s = CallCopilot.summarize(CallCopilot.Input(
            who = "Ravi", intent = CallerIntent.DELIVERY, endedAt = now, note = null,
            callerLines = listOf(
                "Hello.",
                "My name is Ravi, I'm calling from Bluedart about your parcel.",
                "I'm at the gate of building 4, please call me back in 10 minutes.",
            ),
        ), tz)
        assertThat(s.bullets.first()).isEqualTo("Ravi called about a delivery")
        assertThat(s.bullets).contains("Caller: I'm at the gate of building 4, please call me back in 10 minutes")
        assertThat(s.actions.map { it.kind }).containsExactly(ActionItem.Kind.CALL_BACK)
        assertThat(s.actions.single().dueAt).isEqualTo(now + 10 * 60_000L)
        assertThat(s.actions.single().title("Ravi")).isEqualTo("Call back · Ravi")
    }

    @Test fun `the user's note becomes to-dos and bullets`() {
        val s = CallCopilot.summarize(CallCopilot.Input(
            who = "Mom", intent = null, callerLines = emptyList(), endedAt = now,
            note = "Dinner plan for Sunday\n- send the flight details\nremind me to book the cab tomorrow at 8",
        ), tz)
        assertThat(s.bullets).containsExactly("Your note: Dinner plan for Sunday")
        assertThat(s.actions.map { it.kind }).containsExactly(ActionItem.Kind.SEND, ActionItem.Kind.TODO).inOrder()
        assertThat(s.actions[1].dueAt).isEqualTo(at(1, 8))
        assertThat(s.asText("Call with Mom")).contains("☐ Send the flight details")
    }

    @Test fun `a flagged scam call never produces a payment reminder`() {
        val s = CallCopilot.summarize(CallCopilot.Input(
            who = null, intent = CallerIntent.SCAM_URGENCY, endedAt = now, note = null,
            callerLines = listOf("This is the police, you must pay Rs 50000 today or you will be arrested."),
        ), tz)
        assertThat(s.actions).isEmpty()
        assertThat(s.warning).contains("Don't pay")
    }

    @Test fun `nothing to say is empty`() {
        assertThat(CallCopilot.summarize(CallCopilot.Input(null, null, listOf("Hello?", "Okay bye."), null, now), tz).isEmpty).isTrue()
    }
}
