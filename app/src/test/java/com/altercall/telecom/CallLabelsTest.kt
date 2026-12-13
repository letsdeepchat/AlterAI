package com.altercall.telecom

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The call screen and notifications always have a name to show; 1.0.6 crashed when a voicemail call had none. */
class CallLabelsTest {
    @Test fun `voicemail calls have an empty number and are labelled Voicemail`() {
        assertThat(CallLabels.number("")).isNull()
        assertThat(CallLabels.label("voicemail", CallLabels.number(""), null)).isEqualTo("Voicemail")
    }

    @Test fun `a conference is labelled as one, whatever its handle`() {
        assertThat(CallLabels.label(null, null, null, conference = true)).isEqualTo("Conference call")
        assertThat(CallLabels.label("tel", "+919876543210", "Mom", conference = true)).isEqualTo("Conference call")
    }

    @Test fun `a contact name wins over the number, and blanks fall through`() {
        assertThat(CallLabels.label("tel", "+919876543210", "Mom")).isEqualTo("Mom")
        assertThat(CallLabels.label("tel", "+919876543210", "  ")).isEqualTo("+919876543210")
        assertThat(CallLabels.label("tel", " ", "")).isEqualTo("Unknown caller")
        assertThat(CallLabels.label(null, null, null)).isEqualTo("Unknown caller")
    }

    @Test fun `numbers are trimmed and blank ones are missing`() {
        assertThat(CallLabels.number(" 98765 ")).isEqualTo("98765")
        assertThat(CallLabels.number("   ")).isNull()
        assertThat(CallLabels.number(null)).isNull()
    }

    @Test fun `the notification name is never blank`() {
        assertThat(CallNotifications.callerName("")).isEqualTo("Unknown caller")
        assertThat(CallNotifications.callerName(null)).isEqualTo("Unknown caller")
        assertThat(CallNotifications.callerName(" Priya ")).isEqualTo("Priya")
    }

    @Test fun `ringing subtitle shows a real risk first, else the predicted intent, and why the AI couldn't screen`() {
        assertThat(CallLabels.ringingSubtitle(0.8, "Spoofed number", false, null, "Likely delivery")).isEqualTo("⚠ 80% risk · Spoofed number")
        assertThat(CallLabels.ringingSubtitle(0.1, "Low risk", false, null, "Likely delivery")).isEqualTo("Likely delivery")
        assertThat(CallLabels.ringingSubtitle(null, null, true, "Battery saver on", "Likely bank or finance"))
            .isEqualTo("Likely bank or finance · AI couldn't screen: Battery saver on")
        assertThat(CallLabels.ringingSubtitle(null, null, false, "Battery saver on", null)).isEqualTo("Incoming call")
    }
}
