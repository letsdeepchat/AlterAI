package com.altercall.presentation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.altercall.diagnostics.CrashLog
import com.altercall.presentation.ui.screens.CrashReportDialog
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import com.altercall.data.prefs.AppSettings
import com.altercall.data.prefs.SettingsRepository
import com.altercall.presentation.ui.screens.ProminentDisclosure
import com.altercall.presentation.ui.theme.AlterTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Entry point. Handles ACTION_DIAL with and without tel: (ROLE_DIALER) and SENDTO/VIEW for
 * sms:/smsto:/mms:/mmsto: (ROLE_SMS).
 * FragmentActivity because BiometricPrompt needs one.
 *
 * Ordering guarantee for Play review: nothing — no runtime permission and no RoleManager
 * request — is triggered before the Prominent Disclosure has been accepted.
 */
@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var settings: SettingsRepository

    /** Number from an ACTION_DIAL / tel: intent, consumed by the Dialer tab. */
    var pendingDial by mutableStateOf<String?>(null)
    /** Thread key from a message notification ("" = Messages list), consumed by AppNavHost. */
    var pendingThread by mutableStateOf<String?>(null)
    /** SENDTO / VIEW sms:, smsto:, mms:, mmsto: from another app (required for ROLE_SMS). */
    var pendingCompose by mutableStateOf<ComposeRequest?>(null)
    /** Text shared from another app ("Share › Check with Callion"), checked on-device in Shield › Check anything. */
    var pendingCheck by mutableStateOf<String?>(null)
    /** A call history row to open (a call summary or silenced-call notification). */
    var pendingCall by mutableStateOf<Long?>(null)
    var pendingContact by mutableStateOf<ContactRequest?>(null)

    data class ComposeRequest(val address: String, val body: String?)
    /** [contactId] opens that contact; without one, a new contact starts with [number]. */
    data class ContactRequest(val contactId: Long?, val number: String?)
    var resumeTick by mutableStateOf(0)
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.breadcrumb("MainActivity.onCreate (restored=${savedInstanceState != null})")
        enableEdgeToEdge()
        handleIntent(intent)
        val lastCrash = if (savedInstanceState == null) CrashLog.consume(this) else null
        setContent {
            val textFlow = remember { settings.settings.map { it.fontSize to it.elderMode }.distinctUntilChanged() }
            val text by textFlow.collectAsState(initial = com.altercall.domain.FontSizePreset.DEFAULT to false)
            AlterTheme { com.altercall.presentation.ui.components.AppTextScale(text.first, text.second) {
                var crashReport by remember { mutableStateOf(lastCrash) }
                crashReport?.let { report -> CrashReportDialog(report) { crashReport = null } }
                val acceptedFlow = remember { settings.settings.map<AppSettings, Boolean?> { it.disclosureAccepted }.distinctUntilChanged() }
                val accepted by acceptedFlow.collectAsState(initial = null)
                val scope = rememberCoroutineScope()
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
                when (accepted) {
                    null -> Unit // DataStore loading: render nothing for one frame rather than flashing the disclosure
                    false -> ProminentDisclosure(
                        onAccept = {
                            scope.launch { settings.setDisclosureAccepted(true) }
                            permLauncher.launch(initialPermissions())
                        },
                        onDecline = { finish() },
                    )
                    true -> {
                        LaunchedEffect(Unit) {
                            val missing = initialPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                            if (missing.isNotEmpty() && savedInstanceState == null) permLauncher.launch(missing.toTypedArray())
                        }
                        AppNavHost(activity = this@MainActivity)
                    }
                }
            } }
        }
    }

    override fun onResume() { super.onResume(); resumeTick++ }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val scheme = i.data?.scheme
        when {
            i.action == ACTION_OPEN_MESSAGES -> pendingThread = i.getStringExtra(EXTRA_THREAD_KEY).orEmpty()
            i.action == ACTION_OPEN_CALL -> i.getLongExtra(EXTRA_CALL_ID, -1L).takeIf { it > 0 }?.let { pendingCall = it }
            // From the call screen's ⋮ menu: open the caller's contact, or start one with their number.
            i.action == ACTION_OPEN_CONTACT -> pendingContact = ContactRequest(i.getLongExtra(EXTRA_CONTACT_ID, -1L).takeIf { it > 0 }, i.getStringExtra(EXTRA_NUMBER))
            i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true ->
                i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { pendingCheck = it.take(4000) }
            (i.action == Intent.ACTION_SENDTO || i.action == Intent.ACTION_VIEW) && scheme in SMS_SCHEMES -> {
                val recipients = i.data?.schemeSpecificPart?.substringBefore('?').orEmpty()
                val body = i.getStringExtra("sms_body") ?: i.getStringExtra(Intent.EXTRA_TEXT)
                    ?: i.data?.query?.substringAfter("body=", "")?.takeIf { it.isNotEmpty() }?.let(android.net.Uri::decode)
                pendingCompose = ComposeRequest(recipients.split(';', ',').firstOrNull()?.trim().orEmpty(), body)
            }
            i.action == Intent.ACTION_DIAL || (i.action == Intent.ACTION_VIEW && scheme == "tel") ->
                pendingDial = i.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart ?: ""
        }
    }

    fun hasPermission(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun initialPermissions(): Array<String> = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    companion object {
        const val EXTRA_CALL_ID = "call_id"
        const val ACTION_OPEN_CALL = "com.altercall.action.OPEN_CALL"
        const val ACTION_OPEN_CONTACT = "com.altercall.action.OPEN_CONTACT"
        const val EXTRA_CONTACT_ID = "contact_id"
        const val EXTRA_NUMBER = "number"
        const val ACTION_OPEN_MESSAGES = "com.altercall.action.OPEN_MESSAGES"
        const val EXTRA_THREAD_KEY = "thread_key"
        private val SMS_SCHEMES = setOf("sms", "smsto", "mms", "mmsto")
    }

}
