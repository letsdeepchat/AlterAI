package com.altercall.guard

import android.util.Log
import com.altercall.ai.guard.GuardDecision
import com.altercall.ai.guard.GuardianAlerts
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.SmsRepository
import com.altercall.sms.SmsSender
import com.altercall.telecom.AppRole
import com.altercall.telecom.RoleHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Family guardian over SMS (1.3.0). After Scam Guard warns about a code, UPI request or debit during a call with an
 * unknown number, texts the user's guardians "Please call Asha now" from the user's own SIM. The text never contains
 * the code, the message or the full caller number, and [GuardianAlerts.mayAlert] caps it at one every 10 minutes and
 * five a day. The texts show up in Messages like any message the user sent, so nothing happens out of sight.
 */
@Singleton
class GuardianNotifier @Inject constructor(
    private val repo: SmsRepository,
    private val settings: SettingsRepository,
    private val roles: RoleHelper,
    private val sender: SmsSender,
) {
    private val lock = Mutex()
    private val _lastTexted = MutableStateFlow<Pair<Long, String>?>(null)

    /** (alert time, "Rahul and Priya") of the latest guardian alert, for the warning screen. */
    val lastTexted: StateFlow<Pair<Long, String>?> = _lastTexted.asStateFlow()

    suspend fun onGuardAlert(decision: GuardDecision, at: Long) = runCatching {
        val s = settings.current()
        if (!s.guardianAlerts || !roles.isHeld(AppRole.SMS)) return@runCatching
        val guardians = repo.guardians().ifEmpty { return@runCatching }
        lock.withLock {
            val now = System.currentTimeMillis()
            if (!GuardianAlerts.mayAlert(repo.guardianAlertsSince(now - 86_400_000L), now)) return@withLock
            val text = GuardianAlerts.alert(s.userName, decision.kind, decision.callerNumber, at)
            repo.logGuardianAlert(decision.kind.name, guardians.map { it.name }, now)
            guardians.forEach { g -> runCatching { sender.send(g.number, text) } }
            _lastTexted.value = now to names(guardians.map { it.name })
        }
    }.onFailure { Log.w(TAG, "guardian alert failed", it) }

    /** "Send a test text": tells the guardians what to expect. Returns how many were texted (0 without the SMS role). */
    suspend fun sendInvite(): Int {
        if (!roles.isHeld(AppRole.SMS)) return 0
        val guardians = repo.guardians()
        val text = GuardianAlerts.invite(settings.current().userName)
        guardians.forEach { g -> sender.send(g.number, text) }
        if (guardians.isNotEmpty()) repo.logGuardianAlert("TEST", guardians.map { it.name })
        return guardians.size
    }

    companion object {
        private const val TAG = "GuardianNotifier"
        fun names(list: List<String>): String = when (list.size) {
            0 -> ""
            1 -> list[0]
            else -> list.dropLast(1).joinToString(", ") + " and " + list.last()
        }
    }
}
