package com.altercall.inbox

import com.altercall.ai.inbox.AutoReplyPresets
import com.altercall.data.work.ReminderWorker
import com.altercall.presentation.ui.screens.toDraft
import com.altercall.presentation.ui.screens.toRule
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Calendar

class SmartInboxAppTest {
    private fun today(h: Int, m: Int = 0) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test fun morningReminderWaitsUntilNineToday() {
        assertThat(ReminderWorker.delayUntilNext(9, today(7))).isEqualTo(2 * 3_600_000L)
    }

    @Test fun afterNineTheReminderIsTomorrow() {
        val d = ReminderWorker.delayUntilNext(9, today(10))
        assertThat(d).isAtLeast(22 * 3_600_000L) // 23 h, give or take a daylight-saving hour
        assertThat(d).isAtMost(24 * 3_600_000L)
    }

    @Test fun presetSurvivesTheEditDialog() {
        val rule = AutoReplyPresets.DRIVING
        assertThat(rule.toDraft().toRule()).isEqualTo(rule)
    }

    @Test fun senderNameUsesTheKnownBankOrTheHeaderRoot() {
        assertThat(SmartInbox.senderName("AX-HDFCBK-S", "")).isEqualTo("HDFC Bank")
        assertThat(SmartInbox.senderName("VM-SWIGGY-T", "")).isEqualTo("SWIGGY")
        assertThat(SmartInbox.senderName("+919812345678", "SBI customer care")).isEqualTo("+919812345678")
    }
}
