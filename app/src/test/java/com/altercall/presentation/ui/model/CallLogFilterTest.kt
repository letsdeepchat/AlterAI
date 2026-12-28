package com.altercall.presentation.ui.model

import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Dialer › call history filters: All, Missed, Contacts, Non-spam, Spam, Recordings. */
class CallLogFilterTest {
    private fun call(
        id: Long, outcome: CallOutcome, decision: ScreeningDecision = ScreeningDecision.ALLOW,
        direction: CallDirection = CallDirection.INCOMING, contact: Boolean = false,
    ) = CallItemUi(id, "Caller $id", "+9198765000$id", "Today", decision, outcome, 0.1, null, "", null, direction = direction, isContact = contact)

    private val log = listOf(
        call(1, CallOutcome.ALLOWED, contact = true),
        call(2, CallOutcome.MISSED, contact = true),
        call(3, CallOutcome.DECLINED),
        call(4, CallOutcome.BLOCKED, ScreeningDecision.BLOCK),
        call(5, CallOutcome.AI_REJECTED, ScreeningDecision.SCREEN_WITH_AI),
        call(6, CallOutcome.AI_ESCALATED, ScreeningDecision.SCREEN_WITH_AI),
        call(7, CallOutcome.ALLOWED, direction = CallDirection.OUTGOING, contact = true),
    )

    private fun ids(f: ActivityFilterUi) = log.filter { matchesCallFilter(it, f) }.map { it.id }

    @Test fun `all shows every call`() { assertThat(ids(ActivityFilterUi.ALL)).hasSize(log.size) }
    @Test fun `missed is unanswered incoming only (declined is not missed)`() { assertThat(ids(ActivityFilterUi.MISSED)).containsExactly(2L) }
    @Test fun `contacts are calls with saved numbers in either direction`() { assertThat(ids(ActivityFilterUi.CONTACTS)).containsExactly(1L, 2L, 7L) }
    @Test fun `spam is blocked or rejected by the AI`() { assertThat(ids(ActivityFilterUi.SPAM)).containsExactly(4L, 5L) }
    @Test fun `non-spam is the complement of spam`() {
        assertThat(ids(ActivityFilterUi.NON_SPAM)).containsExactlyElementsIn(log.map { it.id } - ids(ActivityFilterUi.SPAM).toSet())
    }
    @Test fun `recordings are the AI-screened calls`() { assertThat(ids(ActivityFilterUi.RECORDINGS)).containsExactly(5L, 6L) }
    @Test fun `filters appear in the requested order`() { assertThat(ActivityFilterUi.entries.map { it.label }) .containsExactly("All", "Missed", "Voice notes", "Contacts", "Non-spam", "Spam", "Recordings").inOrder() }
}
