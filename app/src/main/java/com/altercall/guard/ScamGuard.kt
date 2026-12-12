package com.altercall.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.altercall.R
import com.altercall.ai.guard.GuardDecision
import com.altercall.ai.guard.OtpGuard
import com.altercall.data.prefs.SettingsRepository
import com.altercall.data.repository.CountryCodeProvider
import com.altercall.data.repository.RuleRepository
import com.altercall.presentation.guard.ScamGuardActivity
import com.altercall.telecom.CallManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A warning on screen: the decision plus where the text is, so "Show code" can unhide it there too. */
data class GuardAlert(val decision: GuardDecision, val sender: String, val threadKey: String, val messageId: Long, val originalBody: String, val atMs: Long)

/**
 * OTP-on-call guard (1.0.9). When a code, a UPI request or a debit arrives while you're on a call with an unknown
 * number (or just after), the text is stored as "guarded" (its code hidden everywhere) and a full-screen warning opens
 * over whatever is on screen, the call screen included.
 *
 * The warning opens two ways: directly (allowed while Telecom has Callion's InCallService bound, i.e. during a call),
 * and through a full-screen-intent notification (allowed for calling apps), which also covers the locked phone and the
 * few minutes after the call. Nothing leaves the phone.
 */
class ScamGuard(
    private val context: Context,
    private val calls: CallManager,
    private val settings: SettingsRepository,
    private val rules: RuleRepository,
    private val cc: CountryCodeProvider,
) {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val _alert = MutableStateFlow<GuardAlert?>(null)
    val alert: StateFlow<GuardAlert?> = _alert.asStateFlow()

    /** Decides for an incoming text; null when nothing needs guarding (no call, a contact, the guard is off…). */
    suspend fun check(body: String): GuardDecision? {
        val s = settings.current()
        if (!s.otpGuard) return null
        var ctx = calls.guardContext() ?: return null
        // An allow rule is as good as a contact.
        if (!ctx.callerKnown) ctx.callerNumber?.let(cc::normalize)?.let { e164 ->
            if (rules.snapshot().isAllowed(e164)) ctx = ctx.copy(callerKnown = true)
        }
        return OtpGuard.decide(body, ctx, s.guardContacts)
    }

    fun raise(a: GuardAlert) {
        _alert.value = a
        createChannel()
        val open = PendingIntent.getActivity(
            context, 7, Intent(context, ScamGuardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val public = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_shield).setContentTitle("Scam Guard warning").build()
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("⚠ ${a.decision.title}")
            .setContentText("Arrived during a call with ${a.decision.callerLabel}. Tap to see why.")
            .setStyle(Notification.BigTextStyle().bigText(a.decision.advice))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setColor(0xFFEF4444.toInt())
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setAutoCancel(true)
            .build()
        runCatching { if (nm.areNotificationsEnabled()) nm.notify(NOTIFICATION_ID, n) }
        // During a call the bound InCallService lets Callion start an activity from the background.
        runCatching { context.startActivity(Intent(context, ScamGuardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            .onFailure { Log.i(TAG, "warning will open from the notification: ${it.message}") }
    }

    fun dismiss() {
        _alert.value = null
        nm.cancel(NOTIFICATION_ID)
    }

    private fun createChannel() {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Scam Guard warnings", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Full-screen warning when a one-time code or payment request arrives during a call with an unknown number"
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        })
    }

    companion object {
        const val CHANNEL = "scam_guard"
        private const val NOTIFICATION_ID = 7100
        private const val TAG = "ScamGuard"
    }
}
