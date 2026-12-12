package com.altercall.telecom

import android.telecom.TelecomManager
import com.altercall.domain.CallerIntent
import com.altercall.domain.NumberSeries
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CallerInfoTest {
    @Test fun `network name is shown only when the caller allows it and it is a real name`() {
        val ok = TelecomManager.PRESENTATION_ALLOWED
        assertThat(CallSignalsMapper.networkName("RAHUL KUMAR", ok, "+919845077881")).isEqualTo("RAHUL KUMAR")
        assertThat(CallSignalsMapper.networkName("RAHUL KUMAR", TelecomManager.PRESENTATION_RESTRICTED, "+919845077881")).isNull()
        assertThat(CallSignalsMapper.networkName("  ", ok, "+919845077881")).isNull()
        assertThat(CallSignalsMapper.networkName("+91 98450 77881", ok, "+919845077881")).isNull()
        assertThat(CallSignalsMapper.networkName("9845077881", ok, null)).isNull()
    }

    @Test fun `contact beats network name, which beats the number`() {
        assertThat(CallLabels.label("tel", "+919845077881", "Rahul (HDFC)", networkName = "RAHUL KUMAR")).isEqualTo("Rahul (HDFC)")
        assertThat(CallLabels.label("tel", "+919845077881", null, networkName = "RAHUL KUMAR")).isEqualTo("RAHUL KUMAR")
        assertThat(CallLabels.label("tel", "+919845077881", null, networkName = " ")).isEqualTo("+919845077881")
    }

    @Test fun `introductions read like the call history`() {
        assertThat(CallerInfo.introduction("Ravi", CallerIntent.DELIVERY)).isEqualTo("Ravi · Delivery")
        assertThat(CallerInfo.introduction("Ravi", CallerIntent.UNKNOWN)).isEqualTo("Ravi")
        assertThat(CallerInfo.introduction(" ", CallerIntent.DELIVERY)).isNull()
    }

    @Test fun `info lines, most useful first`() {
        assertThat(CallerInfo.lines(true, NumberSeries.SERVICE_1600, "Ravi · Delivery")).containsExactly(
            "Name from your network",
            "Bank, insurer or government service line (1600 series)",
            "Introduced as Ravi · Delivery on an earlier call",
        ).inOrder()
        assertThat(CallerInfo.lines(false, null, null)).isEmpty()
    }
}
