package com.altercall.presentation

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.altercall.presentation.ui.model.DialerMode
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.model.Tab
import com.altercall.presentation.ui.screens.DialerHomeScreen
import com.altercall.presentation.ui.screens.KeypadActions
import com.altercall.presentation.ui.screens.MainScaffold
import com.altercall.presentation.ui.screens.MessagesActions
import com.altercall.presentation.ui.screens.MessagesScreen
import com.altercall.presentation.ui.screens.RecentsActions
import com.altercall.presentation.ui.screens.RulesScreen
import com.altercall.presentation.ui.screens.ShieldScreen
import com.altercall.presentation.ui.screens.ThreadActions
import com.altercall.presentation.ui.screens.ThreadScreen
import com.altercall.presentation.ui.screens.VaultScreen
import com.altercall.presentation.ui.screens.VoiceActions
import com.altercall.presentation.viewmodel.ActivityViewModel
import com.altercall.presentation.viewmodel.DialerViewModel
import com.altercall.presentation.viewmodel.MessagesViewModel
import com.altercall.presentation.viewmodel.RulesViewModel
import com.altercall.presentation.viewmodel.ShieldViewModel
import com.altercall.presentation.viewmodel.ThreadViewModel
import com.altercall.presentation.viewmodel.VaultViewModel
import com.altercall.security.BiometricGate
import com.altercall.security.SecureScreen
import com.altercall.telecom.AppRole
import kotlinx.coroutines.launch
import java.util.Calendar

private const val THREAD = "thread"
private const val THREAD_ROUTE = "$THREAD?key={key}&to={to}&body={body}"

private fun threadRoute(key: String? = null, to: String? = null, body: String? = null) = buildString {
    append(THREAD).append('?')
    append(listOfNotNull(key?.let { "key=" + Uri.encode(it) }, to?.let { "to=" + Uri.encode(it) }, body?.let { "body=" + Uri.encode(it) }).joinToString("&"))
}

/**
 * Five state-preserving tabs, left to right: Messages · Shield · Dialer (centre, start) · Rules · Vault.
 * startDestination is DIALER and the selected-tab fallback is DIALER, so on cold launch the
 * bottom bar highlights Dialer on the very first frame (no Shield → Dialer flicker).
 */
@Composable
fun AppNavHost(activity: MainActivity) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val current = when {
        route == null -> Tab.DIALER
        route.startsWith(THREAD) -> Tab.MESSAGES
        else -> Tab.entries.firstOrNull { it.name == route } ?: Tab.DIALER
    }
    fun go(t: Tab) = nav.navigate(t.name) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true; restoreState = true
    }

    val snackbar = remember { SnackbarHostState() }
    val main: MainViewModel = hiltViewModel()
    val unread by main.unread.collectAsStateWithLifecycle()
    val requestRole = rememberRoleFlow(activity, main.roles, snackbar) { main.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { main.refresh() }

    // Deep links from other apps / notifications.
    LaunchedEffect(activity.pendingDial) { if (activity.pendingDial != null) go(Tab.DIALER) }
    LaunchedEffect(activity.pendingThread) {
        val key = activity.pendingThread ?: return@LaunchedEffect
        activity.pendingThread = null
        go(Tab.MESSAGES)
        if (key.isNotBlank()) nav.navigate(threadRoute(key = key))
    }
    LaunchedEffect(activity.pendingCompose) {
        val c = activity.pendingCompose ?: return@LaunchedEffect
        activity.pendingCompose = null
        go(Tab.MESSAGES)
        nav.navigate(threadRoute(to = c.address.ifBlank { null }, body = c.body))
    }

    val sharedMenu = listOf(
        HeaderAction("Manage rules") { go(Tab.RULES) },
        HeaderAction("Privacy audit") { go(Tab.VAULT) },
    )

    MainScaffold(
        selected = current, onSelect = ::go, snackbarHostState = snackbar,
        showBottomBar = route?.startsWith(THREAD) != true,
        badges = mapOf(Tab.MESSAGES to unread),
    ) { padding ->
        NavHost(nav, startDestination = Tab.DIALER.name) {
            composable(Tab.DIALER.name) {
                val dvm: DialerViewModel = hiltViewModel()
                val avm: ActivityViewModel = hiltViewModel()
                val keypad by dvm.state.collectAsStateWithLifecycle()
                val recents by avm.state.collectAsStateWithLifecycle()
                val needPerm by dvm.needsCallPermission.collectAsStateWithLifecycle()
                var mode by rememberSaveable { mutableStateOf(DialerMode.KEYPAD) }
                var searching by rememberSaveable { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) dvm.call() }
                LaunchedEffect(needPerm) { if (needPerm) { dvm.needsCallPermission.value = false; callPerm.launch(Manifest.permission.CALL_PHONE) } }
                LaunchedEffect(activity.pendingDial) { activity.pendingDial?.let { dvm.prefill(it); mode = DialerMode.KEYPAD; activity.pendingDial = null } }
                if (mode == DialerMode.RECENTS) SecureScreen() // transcripts on screen → no screenshots / recents thumbnail
                DialerHomeScreen(
                    mode = mode, onMode = { mode = it; searching = false; dvm.query(""); avm.setQuery("") },
                    searching = searching,
                    onSearchToggle = { searching = !searching; if (!searching) { dvm.query(""); avm.setQuery("") } },
                    keypad = keypad,
                    keypadActions = KeypadActions(
                        onDigit = { dvm.digit(it) }, onLongZero = dvm::longZero, onBackspace = dvm::backspace, onCall = dvm::call,
                        onQuery = dvm::query, onPickContact = { dvm.pick(it); searching = false; dvm.query("") },
                    ),
                    recents = recents,
                    recentsActions = RecentsActions(
                        onFilter = avm::setFilter, onQuery = avm::setQuery, onToggle = avm::toggle,
                        onUnlock = { scope.launch { if (!BiometricGate.isAvailable(activity) || BiometricGate.authenticate(activity)) avm.markUnlocked() } },
                        onAllow = { avm.allow(it) }, onBlock = { avm.block(it) },
                    ),
                    menu = listOf(HeaderAction("Call history") { mode = DialerMode.RECENTS }) + sharedMenu +
                        HeaderAction("Test the AI screener") { go(Tab.VAULT) },
                    contentPadding = padding,
                )
            }
            composable(Tab.MESSAGES.name) {
                SecureScreen()
                val vm: MessagesViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                var confirmDeleteSpam by remember { mutableStateOf(false) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshRole() }
                LaunchedEffect(Unit) { vm.events.collect { snackbar.showSnackbar(it) } }
                MessagesScreen(
                    state,
                    MessagesActions(
                        onFilter = vm::setFilter, onQuery = vm::setQuery, onSearchToggle = vm::toggleSearch,
                        onOpen = { nav.navigate(threadRoute(key = it.key)) }, onCompose = { nav.navigate(threadRoute()) },
                        onSetDefault = { requestRole(AppRole.SMS) }, onImport = { vm.importExisting() },
                    ),
                    menu = listOf(
                        HeaderAction("Mark all as read") { vm.markAllRead() },
                        HeaderAction("Import from Android SMS store") { vm.importExisting() },
                        HeaderAction("Copy to Android SMS store") { vm.exportToSystem() },
                    ) + sharedMenu + HeaderAction("Delete all spam", destructive = true) { confirmDeleteSpam = true },
                    contentPadding = padding,
                )
                if (confirmDeleteSpam) AlertDialog(
                    onDismissRequest = { confirmDeleteSpam = false },
                    title = { Text("Delete all spam?") },
                    text = { Text("Conversations filed as spam are permanently removed from the encrypted store. Threads you've replied to are kept.") },
                    confirmButton = { TextButton(onClick = { confirmDeleteSpam = false; vm.deleteSpam() }) { Text("Delete") } },
                    dismissButton = { TextButton(onClick = { confirmDeleteSpam = false }) { Text("Cancel") } },
                )
            }
            composable(
                THREAD_ROUTE,
                arguments = listOf("key", "to", "body").map { navArgument(it) { type = NavType.StringType; nullable = true; defaultValue = null } },
            ) {
                SecureScreen()
                val vm: ThreadViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val picker by vm.picker.collectAsStateWithLifecycle()
                val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onContactsPermission(it) }
                var confirmDelete by remember { mutableStateOf(false) }
                val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.call() }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onOpen() }
                LaunchedEffect(state.key, state.messages.size) { vm.onOpen() } // read receipts while the thread is open
                LaunchedEffect(Unit) {
                    vm.events.collect { e ->
                        when (e) {
                            is ThreadViewModel.Event.Toast -> snackbar.showSnackbar(e.text)
                            ThreadViewModel.Event.Closed -> nav.popBackStack()
                            ThreadViewModel.Event.PickCustomTime -> pickDateTime(activity) { vm.scheduleAt(it) }
                        }
                    }
                }
                ThreadScreen(
                    state,
                    ThreadActions(
                        onBack = { nav.popBackStack() }, onDraft = vm::setDraft, onSend = { vm.send() }, onSchedule = { vm.schedule(it) },
                        onRetry = { vm.retry(it) }, onSendNow = { vm.sendNow(it) }, onCancelScheduled = { vm.cancelScheduled(it) },
                        onCall = { if (activity.hasPermission(Manifest.permission.CALL_PHONE)) vm.call() else callPerm.launch(Manifest.permission.CALL_PHONE) },
                        onMarkSpam = { vm.markSpam() }, onNotSpam = { vm.notSpam() }, onDelete = { confirmDelete = true },
                        onRecipient = vm::setRecipient, onPickRecipient = vm::pickRecipient,
                        onOpenContacts = vm::openPicker, onCloseContacts = vm::closePicker, onContactsQuery = vm::setPickerQuery,
                        onGrantContacts = { contactsPerm.launch(Manifest.permission.READ_CONTACTS) },
                    ),
                    padding,
                    picker = picker,
                )
                if (confirmDelete) AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete conversation?") },
                    text = { Text("All messages in this conversation are removed from the encrypted store, including scheduled ones.") },
                    confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete") } },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
            composable(Tab.SHIELD.name) {
                val vm: ShieldViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    vm.refresh(it, activity.hasPermission(Manifest.permission.READ_CONTACTS)); vm.refreshReadiness()
                }
                // Badges flip Set up → Active when the user comes back from the role sheet or Settings › Default apps.
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    vm.refresh(activity.hasPermission(Manifest.permission.RECORD_AUDIO), activity.hasPermission(Manifest.permission.READ_CONTACTS))
                }
                ShieldScreen(
                    state = state,
                    onToggleAi = vm::setAiEnabled,
                    onSetupRole = { requestRole(it.role()) },
                    onGrantMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    onOpenSimulator = { go(Tab.VAULT) },
                    contentPadding = padding,
                    onSensitivity = vm::setSensitivity,
                )
            }
            composable(Tab.RULES.name) {
                val vm: RulesViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
                LaunchedEffect(Unit) { vm.events.collect { snackbar.showSnackbar(it) } }
                RulesScreen(
                    state, { t, p, l -> vm.add(t, p, l) }, { vm.delete(it) },
                    { n, g -> vm.saveScript(n, g) }, { vm.setRetention(it) }, { vm.setBiometric(it) }, padding,
                    voiceActions = VoiceActions(
                        onVoice = { vm.setVoice(it) }, onSpeed = { vm.setSpeed(it) }, onPreview = vm::togglePreview,
                        onTestInSimulator = { go(Tab.VAULT) },
                        onImportModel = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    ),
                )
            }
            composable(Tab.VAULT.name) {
                SecureScreen()
                val vm: VaultViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.setMicGranted(it) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.setMicGranted(activity.hasPermission(Manifest.permission.RECORD_AUDIO)) }
                VaultScreen(
                    state, onStartSimulator = { vm.startSimulator() }, onStopSimulator = vm::stopSimulator,
                    onGrantMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }, onWipe = { vm.wipe() }, contentPadding = padding,
                )
            }
        }
    }
}

/** Platform date → time pickers for "Schedule send › Pick date & time…". */
private fun pickDateTime(context: Context, onPicked: (Long) -> Unit) {
    val now = Calendar.getInstance()
    DatePickerDialog(context, { _, y, m, d ->
        TimePickerDialog(context, { _, h, min ->
            onPicked(Calendar.getInstance().apply { set(y, m, d, h, min, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis)
        }, (now.get(Calendar.HOUR_OF_DAY) + 1) % 24, 0, DateFormat.is24HourFormat(context)).show()
    }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).apply {
        datePicker.minDate = now.timeInMillis - 1_000
    }.show()
}

