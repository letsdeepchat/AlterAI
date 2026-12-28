package com.altercall.telecom

import android.telecom.Call
import android.telecom.CallScreeningService
import android.util.Log
import com.altercall.ai.CallPipeline
import com.altercall.data.local.HandlingMode
import com.altercall.data.prefs.SettingsRepository
import com.altercall.domain.CallDirection
import com.altercall.domain.CallOutcome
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
    @Inject lateinit var settings: SettingsRepository
    @Inject @com.altercall.di.ApplicationScope lateinit var appScope: CoroutineScope

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onScreenCall(callDetails: Call.Details) {
        val responded = AtomicBoolean(false)
        fun respond(r: CallResponse) { if (responded.compareAndSet(false, true)) respondToCall(callDetails, r) }

        scope.launch {
            val routed = withTimeoutOrNull(BUDGET_MS) {
                var name: String? = null
                val signals = mapper.map(callDetails) { raw -> coordinator.contactName(raw).also { name = it } != null }
                if (signals.direction != CallDirection.INCOMING) return@withTimeoutOrNull null
                val st = settings.current()
                val who = coordinator.caller(signals, st.sensitivity)
                // Step 1: who is calling may settle it, without any scoring. Mode B logs the call when it ends.
                val known = if (roles.isModeB) CallPipeline.identify(who, st.sensitivity, st.screeningOn) else CallPipeline.identifyScreeningOnly(who)
                if (known != null) return@withTimeoutOrNull coordinator.identified(signals, name, known) to known
                val e = coordinator.evaluate(signals, name)
                val step = if (roles.isModeB) CallPipeline.route(e.verdict, st.sensitivity, st.screeningOn) else CallPipeline.routeScreeningOnly(e.verdict, st.screeningOn)
                e.routed(step) to step
            }
            if (routed == null) { respond(allow()); return@launch }
            val (evaluated, step) = routed

            val modeB = roles.isModeB
            val response = when (step.route) {
                CallPipeline.Route.RING -> allow()
                CallPipeline.Route.DECLINE -> CallResponse.Builder()
                    .setDisallowCall(true)
                    .setRejectCall(true)
                    .setSkipNotification(true)
                    .setSkipCallLog(false)          // keep it auditable in the system log too
                    .build()
                CallPipeline.Route.VERIFY -> allow() // Mode B: AlterInCallService answers it silently and the AI verifies the caller
                CallPipeline.Route.SILENCE -> CallResponse.Builder().setSilenceCall(true).build()
            }
            respond(response)

            // Logging happens after responding (in the app scope, which outlives this service's
            // binding) so it never eats into the telecom deadline. In Mode B a declined call never
            // reaches AlterInCallService, so it is logged here; every other call is logged there when it ends.
            if (modeB && step.route != CallPipeline.Route.DECLINE) return@launch
            appScope.launch { runCatching {
                when (step.route) {
                    CallPipeline.Route.DECLINE -> coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.BLOCKED)
                    CallPipeline.Route.SILENCE, CallPipeline.Route.VERIFY -> {
                        val id = coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.MISSED)
                        notifications.postSilencedScreening(id, evaluated)
                    }
                    CallPipeline.Route.RING -> coordinator.log(evaluated, HandlingMode.SCREENING_ROLE, CallOutcome.ALLOWED)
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
