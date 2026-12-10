package com.altercall.domain

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RoleRequestClassifierTest {
    private fun c(ok: Boolean, held: Boolean, avail: Boolean = true, ms: Long = 3_000) =
        RoleRequestClassifier.classify(ok, held, avail, ms)

    @Test fun grantedWhenHeldEvenIfResultCanceled() {
        assertThat(c(ok = false, held = true)).isEqualTo(RoleRequestOutcome.GRANTED)
        assertThat(c(ok = true, held = true)).isEqualTo(RoleRequestOutcome.GRANTED)
    }

    @Test fun instantCancelIsIgnored() {
        assertThat(c(ok = false, held = false, ms = 80)).isEqualTo(RoleRequestOutcome.IGNORED)
        assertThat(c(ok = false, held = false, ms = RoleRequestClassifier.IGNORED_THRESHOLD_MS - 1)).isEqualTo(RoleRequestOutcome.IGNORED)
    }

    @Test fun slowCancelIsUserDecline() {
        assertThat(c(ok = false, held = false, ms = RoleRequestClassifier.IGNORED_THRESHOLD_MS)).isEqualTo(RoleRequestOutcome.DECLINED)
        assertThat(c(ok = false, held = false, ms = 6_000)).isEqualTo(RoleRequestOutcome.DECLINED)
    }

    @Test fun okButNotHeldIsIgnored() {
        assertThat(c(ok = true, held = false)).isEqualTo(RoleRequestOutcome.IGNORED)
    }

    @Test fun unavailableRole() {
        assertThat(c(ok = false, held = false, avail = false, ms = 10)).isEqualTo(RoleRequestOutcome.UNAVAILABLE)
    }
}
