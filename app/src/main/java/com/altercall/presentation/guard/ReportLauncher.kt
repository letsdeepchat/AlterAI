package com.altercall.presentation.guard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import com.altercall.ai.guard.ReportMedium
import com.altercall.ai.guard.ReportTarget
import com.altercall.ai.guard.ScamReports
import com.altercall.ai.guard.TacticHit

/**
 * Carries out a one-tap report. Callion sends nothing itself and has no internet access:
 *  - 1909 opens a prefilled text in Callion's composer for the user to send;
 *  - Chakshu copies the details and opens the Sanchar Saathi app, or its website in the user's browser;
 *  - 1930 copies the details and opens Callion's dialer with 1930 typed in.
 */
object ReportLauncher {

    fun launch(
        activity: Activity,
        target: ReportTarget,
        medium: ReportMedium,
        from: String,
        atMs: Long,
        body: String?,
        tactics: List<TacticHit>,
        openCompose: (to: String, body: String) -> Unit,
        toast: (String) -> Unit,
    ) {
        when (target) {
            ReportTarget.TRAI_1909 -> {
                openCompose(ScamReports.TRAI_NUMBER, ScamReports.trai1909(medium, from, atMs, body))
                toast("Check the text, then tap Send. Your operator replies with a complaint number.")
            }
            ReportTarget.CHAKSHU -> {
                copy(activity, "Chakshu report", ScamReports.chakshuSummary(medium, from, atMs, body, tactics))
                val app = activity.packageManager.getLaunchIntentForPackage(ScamReports.SANCHAR_SAATHI_PACKAGE)
                val opened = open(activity, app) || open(activity, Intent(Intent.ACTION_VIEW, Uri.parse(ScamReports.CHAKSHU_URL)))
                toast(if (opened) "Details copied. In Sanchar Saathi choose Chakshu › Report suspected fraud, then paste."
                    else "Details copied. Open sancharsaathi.gov.in › Chakshu on any device and paste them.")
            }
            ReportTarget.CYBER_1930 -> {
                copy(activity, "1930 report", ScamReports.cyber1930Summary(medium, from, atMs, body))
                open(activity, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + ScamReports.CYBER_NUMBER)).setPackage(activity.packageName))
                toast("Details copied to read out. You can also report at cybercrime.gov.in")
            }
        }
    }

    private fun copy(activity: Activity, label: String, text: String) {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun open(activity: Activity, intent: Intent?): Boolean {
        intent ?: return false
        return try { activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }
        catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    }
}
