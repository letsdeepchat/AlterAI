package com.altercall.telecom

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.altercall.data.local.HandlingMode
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
import com.altercall.domain.ScreeningDecision
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Mode A — ROLE_CALL_SCREENING.
 *
 * Telecom gives us ~5 s before it proceeds without our answer. We budget [BUDGET_MS] for the
 * whole pipeline (contacts lookup + rules snapshot + LiteRT) and fail OPEN (allow) if it's
 * exceeded: a screening bug must never block a legitimate caller.
 */
@AndroidEntryPoint
class AlterCallScreeningService : CallScreeningService() {

    @Inject lateinit var coordinator: ScreeningCoordinator
    @Inject lateinit var mapper: CallSignalsMapper
    @Inject lateinit var roles: RoleHelper
    @Inject lateinit var notifications: CallNotifications
    @Inject @com.altercall.di.ApplicationScope lateinit var appScope: CoroutineScope

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onScreenCall(callDetails: Call.Details) {
        val responded = AtomicBoolean(false)
        fun respond(r: CallResponse) { if (responded.compareAndSet(false, true)) respondToCall(callDetails, r) }

        scope.launch {
            val evaluated = withTimeoutOrNull(BUDGET_MS) {
                var name: String? = null
                val signals = mapper.map(callDetails) { raw -> coordinator.contactName(raw).also { name = it } != null }
                if (signals.direction != CallDirection.INCOMING) return@withTimeoutOrNull null
                coordinator.evaluate(signals, name)
            }
            if (evaluated == null) { respond(allow()); return@launch }

            val modeB = roles.isModeB
            val response = when (evaluated.verdict.decision) {
                ScreeningDecision.ALLOW -> allow()
                ScreeningDecision.BLOCK -> CallResponse.Builder()
                    .setDisallowCall(true)
                    .setRejectCall(true)
                    .setSkipNotification(true)
                    .setSkipCallLog(false)          // keep it auditable in the system log too
                    .build()
                ScreeningDecision.SCREEN_WITH_AI ->
                    if (modeB) allow()              // AlterInCallService answers it silently
                    else CallResponse.Builder().setSilenceCall(true).build()
            }
            respond(response)

            // Logging happens after responding (in the app scope, which outlives this service's
            // binding) so it never eats into the telecom deadline.
            appScope.launch { runCatching {
                when (evaluated.verdict.decision) {
                    ScreeningDecision.BLOCK -> coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.BLOCKED)
                    ScreeningDecision.SCREEN_WITH_AI -> if (!modeB) {
                        val id = coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.MISSED)
                        notifications.postSilencedScreening(id, evaluated)
                    }
                    ScreeningDecision.ALLOW -> if (!modeB) coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.ALLOWED)
                }
            }.onFailure { Log.e(TAG, "post-response logging failed", it) } }
        }
        // Hard stop: whatever happens above, answer Telecom before its deadline.
        scope.launch { kotlinx.coroutines.delay(BUDGET_MS + 300); respond(allow()) }
    }

    private fun allow() = CallResponse.Builder()
        .setDisallowCall(false).setRejectCall(false).setSilenceCall(false).setSkipCallLog(false).setSkipNotification(false)
        .build()

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private companion object {
        const val TAG = "AlterScreening"
        const val BUDGET_MS = 3_500L
    }
}
