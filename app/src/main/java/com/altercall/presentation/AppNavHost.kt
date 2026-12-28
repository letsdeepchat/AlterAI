package com.altercall.presentation

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import com.altercall.ai.guard.ReportMedium
import com.altercall.ai.guard.ReportTarget
import com.altercall.ai.guard.TacticHit
import com.altercall.presentation.ui.components.LocalPhotoLoader
import com.altercall.presentation.ui.components.PhotoLoader
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.model.MessagesFilterUi
import com.altercall.presentation.ui.model.SettingId
import com.altercall.presentation.ui.model.SettingsPage
import com.altercall.presentation.ui.model.Tab
import com.altercall.presentation.ui.screens.BlockFilterActions
import com.altercall.presentation.ui.screens.CheckActions
import com.altercall.presentation.ui.screens.CheckScreen
import com.altercall.presentation.ui.screens.HelplinesScreen
import com.altercall.presentation.ui.screens.FamilyActions
import com.altercall.presentation.ui.screens.FamilySafetyScreen
import com.altercall.presentation.ui.screens.GuardianPickerActions
import com.altercall.presentation.ui.screens.SecretVaultActions
import com.altercall.presentation.ui.screens.SecretVaultScreen
import com.altercall.presentation.ui.screens.SecretVaultSetupCard
import com.altercall.presentation.ui.screens.VaultSetupActions
import com.altercall.presentation.ui.model.VaultSetupStep
import com.altercall.presentation.viewmodel.SecretVaultViewModel
import com.altercall.presentation.viewmodel.VaultCodeViewModel
import com.altercall.presentation.ui.screens.GuardianPickerScreen
import com.altercall.presentation.ui.model.ContactsAccess
import com.altercall.presentation.ui.model.PickKind
import com.altercall.presentation.viewmodel.GuardianPickerViewModel
import com.altercall.presentation.ui.screens.ReportSheet
import com.altercall.presentation.ui.screens.BlockFilterScreen
import com.altercall.presentation.ui.screens.ContactDetailActions
import com.altercall.presentation.ui.screens.ContactDetailScreen
import com.altercall.presentation.ui.screens.ContactsActions
import com.altercall.presentation.ui.screens.ContactsScreen
import com.altercall.presentation.ui.screens.DialerHomeScreen
import com.altercall.presentation.ui.screens.KeypadActions
import com.altercall.presentation.ui.screens.MainScaffold
import com.altercall.presentation.ui.screens.MessagesActions
import com.altercall.presentation.ui.screens.MessagesScreen
import com.altercall.presentation.ui.screens.NewContactActions
import com.altercall.presentation.ui.screens.NewContactScreen
import com.altercall.presentation.ui.screens.RecentlyDeletedScreen
import com.altercall.presentation.ui.screens.RecentsActions
import com.altercall.presentation.ui.screens.RulesScreen
import com.altercall.presentation.ui.screens.SettingsActions
import com.altercall.presentation.ui.screens.SettingsScreen
import com.altercall.presentation.ui.screens.ShieldScreen
import com.altercall.presentation.ui.screens.ThreadActions
import com.altercall.presentation.ui.screens.ThreadScreen
import com.altercall.presentation.ui.screens.TrashActions
import com.altercall.presentation.ui.screens.MoneyScreen
import com.altercall.presentation.ui.screens.MoneyActions
import com.altercall.presentation.ui.screens.AutoRepliesScreen
import com.altercall.presentation.ui.screens.BackupActions
import com.altercall.presentation.ui.screens.BackupScreen
import com.altercall.presentation.ui.screens.AutoRepliesActions
import com.altercall.presentation.ui.screens.AutoReplyDialog
import com.altercall.presentation.ui.screens.VaultScreen
import com.altercall.presentation.ui.screens.VoiceActions
import com.altercall.presentation.guard.ReportLauncher
import com.altercall.presentation.viewmodel.ActivityViewModel
import com.altercall.presentation.viewmodel.BackupViewModel
import com.altercall.presentation.viewmodel.CheckViewModel
import com.altercall.presentation.viewmodel.ContactDetailViewModel
import com.altercall.presentation.viewmodel.ContactEvent
import com.altercall.presentation.viewmodel.ContactsViewModel
import com.altercall.presentation.viewmodel.DialerViewModel
import com.altercall.presentation.viewmodel.FamilyViewModel
import com.altercall.presentation.viewmodel.MessagesViewModel
import com.altercall.presentation.viewmodel.MoneyViewModel
import com.altercall.presentation.viewmodel.AutoRepliesViewModel
import com.altercall.presentation.viewmodel.NewContactViewModel
import com.altercall.presentation.viewmodel.RulesViewModel
import com.altercall.presentation.viewmodel.SettingsViewModel
import com.altercall.presentation.viewmodel.ShieldViewModel
import com.altercall.presentation.viewmodel.ThreadViewModel
import com.altercall.presentation.viewmodel.VaultViewModel
import com.altercall.R
import com.altercall.security.BiometricGate
import com.altercall.security.SecureScreen
import com.altercall.telecom.AppRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import com.altercall.presentation.ui.components.AppAlertDialog

private const val THREAD = "thread"
private const val THREAD_ROUTE = "$THREAD?key={key}&to={to}&body={body}"
private const val CONTACTS = "contacts"
private const val CONTACTS_ROUTE = "$CONTACTS?add={add}"
private const val CONTACT = "contact"
private const val CONTACT_ROUTE = "$CONTACT/{id}"
private const val CONTACT_NEW = "contact_new"
private const val CONTACT_NEW_ROUTE = "$CONTACT_NEW?number={number}"
private const val SETTINGS = "settings"
private const val SETTINGS_ROUTE = "$SETTINGS?page={page}"
private const val BLOCK_FILTER = "msg_block"
private const val TRASH = "msg_trash"
private const val CHECK = "check"
private const val CHECK_ROUTE = "$CHECK?text={text}"
private const val HELPLINES = "helplines"
private const val FAMILY = "family_safety"
private const val FAMILY_PICK = "family_pick/{${GuardianPickerViewModel.KIND}}"
private fun familyPick(kind: PickKind) = "family_pick/${kind.name}"
private const val SECRET_VAULT = "secret_vault"
private const val MONEY = "msg_money"
private const val AUTO_REPLIES = "msg_auto_replies"
private const val BACKUP = "msg_backup"

private fun threadRoute(key: String? = null, to: String? = null, body: String? = null) = buildString {
    append(THREAD).append('?')
    append(listOfNotNull(key?.let { "key=" + Uri.encode(it) }, to?.let { "to=" + Uri.encode(it) }, body?.let { "body=" + Uri.encode(it) }).joinToString("&"))
}

private fun checkRoute(text: String? = null) = if (text.isNullOrBlank()) CHECK else "$CHECK?text=" + Uri.encode(text)

private fun contactsRoute(add: String? = null) = if (add == null) CONTACTS else "$CONTACTS?add=" + Uri.encode(add)
private fun newContactRoute(number: String? = null) = if (number.isNullOrBlank()) CONTACT_NEW else "$CONTACT_NEW?number=" + Uri.encode(number)
private fun settingsRoute(page: SettingsPage = SettingsPage.MAIN) = "$SETTINGS?page=${page.name}"

/** Settings rows that open another page of the hub. */
private val PAGE_FOR = mapOf(
    SettingId.CALLER_ID to SettingsPage.CALLER_ID, SettingId.ACCESSIBILITY to SettingsPage.ACCESSIBILITY,
    SettingId.ASSISTED to SettingsPage.ASSISTED_DIALING, SettingId.RECORDING to SettingsPage.CALL_RECORDING,
    SettingId.DISPLAY to SettingsPage.DISPLAY, SettingId.QUICK to SettingsPage.QUICK_RESPONSES,
    SettingId.SOUNDS to SettingsPage.SOUNDS, SettingId.VOICEMAIL to SettingsPage.VOICEMAIL, SettingId.HELP to SettingsPage.HELP,
    SettingId.FONT_SIZE to SettingsPage.FONT_SIZE,
)

/**
 * Five state-preserving tabs, left to right: Messages · Shield · Dialer (centre, start) · Rules · Vault.
 * startDestination is DIALER and the selected-tab fallback is DIALER, so on cold launch the
 * bottom bar highlights Dialer on the very first frame (no Shield → Dialer flicker).
 * Sub-screens (a conversation, contacts, settings, Block & filter, Recently deleted) hide the bar.
 */
@Composable
fun AppNavHost(activity: MainActivity) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val current = when {
        route == null -> Tab.DIALER
        route.startsWith(THREAD) || route == BLOCK_FILTER || route == TRASH -> Tab.MESSAGES
        route.startsWith(SETTINGS) && entry?.arguments?.getString("page") == SettingsPage.MESSAGES.name -> Tab.MESSAGES
        route.startsWith(CHECK) || route == HELPLINES || route == FAMILY || route == FAMILY_PICK -> Tab.SHIELD
        else -> Tab.entries.firstOrNull { it.name == route } ?: Tab.DIALER
    }
    fun go(t: Tab) = nav.navigate(t.name) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true; restoreState = true
    }

    val snackbar = remember { SnackbarHostState() }
    // Toasts outlive the screen that sent them (e.g. "Moved to Recently deleted" while the thread closes).
    val appScope = rememberCoroutineScope()
    fun toast(text: String) { appScope.launch { snackbar.showSnackbar(text) } }

    val main: MainViewModel = hiltViewModel()
    val unread by main.unread.collectAsStateWithLifecycle()
    val requestRole = rememberRoleFlow(activity, main.roles, snackbar) { main.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { main.refresh() }
    // Callion went to the background (home, recents, another app, screen off): the secret vault locks.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { main.lockVault() }

    // One CALL_PHONE request for every "call this number" outside the keypad.
    var pendingCall by remember { mutableStateOf<String?>(null) }
    val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val n = pendingCall; pendingCall = null
        if (ok && n != null) main.call(n) else if (!ok) toast("Callion needs the phone permission to place calls")
    }
    fun call(number: String) { if (!main.call(number)) { pendingCall = number; callPermission.launch(Manifest.permission.CALL_PHONE) } }

    fun open(intent: Intent, fallback: Intent? = null) {
        try { activity.startActivity(intent) } catch (_: ActivityNotFoundException) {
            fallback?.let { runCatching { activity.startActivity(it) }.onFailure { toast("This phone has no screen for that") } } ?: toast("This phone has no screen for that")
        } catch (_: SecurityException) { toast("Android didn't allow opening that screen") }
    }
    fun share(text: String, title: String) = open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title))

    // Deep links from other apps / notifications.
    LaunchedEffect(activity.pendingDial) { if (activity.pendingDial != null) go(Tab.DIALER) }
    LaunchedEffect(activity.pendingCall) { if (activity.pendingCall != null) go(Tab.DIALER) }
    LaunchedEffect(activity.pendingContact) {
        val c = activity.pendingContact ?: return@LaunchedEffect
        activity.pendingContact = null
        go(Tab.DIALER)
        nav.navigate(c.contactId?.let { "$CONTACT/$it" } ?: newContactRoute(c.number))
    }
    LaunchedEffect(activity.pendingThread) {
        val key = activity.pendingThread ?: return@LaunchedEffect
        activity.pendingThread = null
        go(Tab.MESSAGES)
        if (key.isNotBlank()) nav.navigate(threadRoute(key = key))
    }
    LaunchedEffect(activity.pendingCheck) {
        val text = activity.pendingCheck ?: return@LaunchedEffect
        activity.pendingCheck = null
        go(Tab.SHIELD)
        nav.navigate(checkRoute(text))
    }
    /** One-tap report: 1909 opens a prefilled text here; Chakshu and 1930 copy the details and open their app or dialer. */
    fun report(target: ReportTarget, medium: ReportMedium, from: String, atMs: Long, body: String?, tactics: List<TacticHit>) =
        ReportLauncher.launch(activity, target, medium, from, atMs, body, tactics,
            openCompose = { to, text -> nav.navigate(threadRoute(to = to, body = text)) }, toast = ::toast)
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

    // Contact photos: decoded on demand from the contacts provider, cached in memory only.
    val photoLoader = remember {
        val cache = LruCache<String, ImageBitmap>(96)
        PhotoLoader { uri ->
            cache.get(uri) ?: withContext(Dispatchers.IO) {
                runCatching { activity.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
            }?.also { cache.put(uri, it) }
        }
    }

    CompositionLocalProvider(LocalPhotoLoader provides photoLoader) {
    MainScaffold(
        selected = current, onSelect = ::go, snackbarHostState = snackbar,
        showBottomBar = route == null || Tab.entries.any { it.name == route },
        badges = mapOf(Tab.MESSAGES to unread),
    ) { padding ->
        NavHost(nav, startDestination = Tab.DIALER.name) {
            composable(Tab.DIALER.name) {
                val dvm: DialerViewModel = hiltViewModel()
                val avm: ActivityViewModel = hiltViewModel()
                val keypad by dvm.state.collectAsStateWithLifecycle()
                val recents by avm.state.collectAsStateWithLifecycle()
                val search by avm.results.collectAsStateWithLifecycle()
                val needPerm by dvm.needsCallPermission.collectAsStateWithLifecycle()
                var keypadOpen by rememberSaveable { mutableStateOf(true) }
                var searching by rememberSaveable { mutableStateOf(false) }
                // Back closes the dialer's search (the keyboard, if open, takes the first Back itself).
                BackHandler(enabled = searching) { searching = false; avm.endSearch() }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { dvm.onShown() }
                var confirmClear by remember { mutableStateOf(false) }
                var reportCall by remember { mutableStateOf<com.altercall.presentation.ui.model.CallItemUi?>(null) }
                val svm: SettingsViewModel = hiltViewModel()
                val scope = rememberCoroutineScope()
                val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) dvm.call() }
                LaunchedEffect(needPerm) { if (needPerm) { dvm.needsCallPermission.value = false; callPerm.launch(Manifest.permission.CALL_PHONE) } }
                LaunchedEffect(activity.pendingDial) { activity.pendingDial?.let { dvm.prefill(it); keypadOpen = true; activity.pendingDial = null } }
                // A call summary notification: show that call, expanded, above the keypad.
                LaunchedEffect(activity.pendingCall) { activity.pendingCall?.let { avm.open(it); keypadOpen = false; activity.pendingCall = null } }
                LaunchedEffect(Unit) { avm.events.collect { toast(it) } }
                LaunchedEffect(Unit) { svm.events.collect { toast(it) } }
                // The secret code was dialled: the keypad is already cleared and nothing was called.
                LaunchedEffect(Unit) { dvm.openVault.collect { nav.navigate(SECRET_VAULT) { launchSingleTop = true } } }
                // A transcript is on screen only while a call is expanded: no screenshots / recents thumbnail then.
                if (recents.expandedId != null) SecureScreen()
                DialerHomeScreen(
                    keypadOpen = keypadOpen, onKeypadOpen = { keypadOpen = it },
                    searching = searching,
                    onSearchToggle = { searching = !searching; if (!searching) avm.endSearch() },
                    query = avm.query, search = search,
                    keypad = keypad,
                    keypadActions = KeypadActions(
                        onDigit = { dvm.digit(it) }, onLongZero = dvm::longZero, onBackspace = dvm::backspace, onClear = dvm::clear,
                        onCall = dvm::call, onPickContact = { dvm.pick(it); searching = false; avm.endSearch() },
                        onCreateContact = { nav.navigate(newContactRoute(it)) },
                        onAddToContact = { nav.navigate(contactsRoute(add = it)) },
                        onSendMessage = { nav.navigate(threadRoute(to = it)) },
                        onVoicemail = dvm::voicemail,
                        onOpenContacts = { nav.navigate(contactsRoute()) },
                    ),
                    recents = recents,
                    recentsActions = RecentsActions(
                        onFilter = avm::setFilter, onQuery = avm::search, onSearchScope = avm::setSearchScope,
                        onCallContact = { dvm.callNumber(it.number) }, onToggle = avm::toggle,
                        onUnlock = { scope.launch { if (!BiometricGate.isAvailable(activity) || BiometricGate.authenticate(activity)) avm.markUnlocked() } },
                        onAllow = { avm.allow(it) }, onBlock = { avm.block(it) },
                        onCallBack = { it.number?.let(dvm::callNumber) },
                        onMessage = { it.number?.let { n -> nav.navigate(threadRoute(to = n)) } },
                        onAddContact = { nav.navigate(newContactRoute(it.number)) },
                        onPlay = { avm.togglePlay(it) },
                        onPlayVoiceNote = { avm.toggleVoiceNote(it) }, onSeekVoiceNote = { c, ms -> avm.seekVoiceNote(c, ms) },
                        onReport = { reportCall = it },
                        // Copilot: hand an action item to the calendar app, or the summary to any notes app. Callion
                        // opens their editor with the text filled in; it syncs nothing itself.
                        onAddToCalendar = { item, action -> open(CopilotExport.calendar(item, action)) },
                        onShareSummary = { item -> recents.copilot?.let { share(it.asText("Call with ${item.title}"), "Save the summary to") } },
                    ),
                    menu = listOf(
                        HeaderAction("Contacts") { nav.navigate(contactsRoute()) },
                        HeaderAction("Settings") { nav.navigate(settingsRoute()) },
                        HeaderAction("Blocked numbers") { nav.navigate(BLOCK_FILTER) },
                        HeaderAction("Check anything") { nav.navigate(checkRoute()) },
                        HeaderAction("Real helplines") { nav.navigate(HELPLINES) },
                        HeaderAction("Family safety") { nav.navigate(FAMILY) },
                    ) + sharedMenu + HeaderAction("Test the AI screener") { go(Tab.VAULT) } +
                        HeaderAction("Clear call history", destructive = true) { confirmClear = true },
                    contentPadding = padding,
                )
                reportCall?.let { c ->
                    ReportSheet(c.title, 0, onPick = { t ->
                        reportCall = null
                        report(t, ReportMedium.CALL, c.number ?: c.title, c.startedAt, c.summary, recents.risk?.tactics.orEmpty())
                        avm.logReport(t, c)
                    }, onDismiss = { reportCall = null })
                }
                if (confirmClear) AppAlertDialog(
                    onDismissRequest = { confirmClear = false },
                    title = { Text("Clear call history?") },
                    text = { Text("Every call in Callion's history and its screening transcript is deleted from this phone.") },
                    confirmButton = { TextButton(onClick = { confirmClear = false; svm.action(SettingId.CLEAR_HISTORY) }) { Text("Clear") } },
                    dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
                )
            }
            composable(Tab.MESSAGES.name) {
                SecureScreen()
                val vm: MessagesViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                var confirmDelete by remember { mutableStateOf(false) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshRole() }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                BackHandler(enabled = state.selecting) { vm.exitSelection() }
                MessagesScreen(
                    state,
                    MessagesActions(
                        onFilter = vm::setFilter, onQuery = vm::setQuery, onSearchToggle = vm::toggleSearch,
                        onOpen = { nav.navigate(threadRoute(key = it.key)) }, onCompose = { nav.navigate(threadRoute()) },
                        onSetDefault = { requestRole(AppRole.SMS) }, onImport = { vm.importExisting() },
                        onLongPress = { vm.startSelection(it.key) }, onToggleSelect = vm::toggleSelected, onSelectAll = vm::selectAll,
                        onExitSelection = vm::exitSelection, onDeleteSelected = { confirmDelete = true },
                        onMarkReadSelected = { vm.markSelectedRead() }, onMarkUnreadSelected = { vm.markSelectedUnread() },
                        onFavouriteSelected = { vm.favouriteSelected() },
                        onOpenKey = { nav.navigate(threadRoute(key = it)) }, onDismissNudge = vm::dismissNudge,
                        onAutoReplies = { nav.navigate(AUTO_REPLIES) }, onMoney = { nav.navigate(MONEY) },
                    ),
                    menu = listOf(
                        HeaderAction("Money") { nav.navigate(MONEY) },
                        HeaderAction("Auto-replies & reminders") { nav.navigate(AUTO_REPLIES) },
                        HeaderAction("Backup & restore") { nav.navigate(BACKUP) },
                        HeaderAction("Edit / Manage") { vm.startSelection() },
                        HeaderAction("Favourites") {
                            if (state.favouriteCount == 0) toast("No favourites yet: touch and hold a conversation, then tap the star")
                            else vm.setFilter(MessagesFilterUi.FAVOURITES)
                        },
                        HeaderAction("Block & filter") { nav.navigate(BLOCK_FILTER) },
                        HeaderAction("Recently deleted") { nav.navigate(TRASH) },
                        HeaderAction("Settings") { nav.navigate(settingsRoute(SettingsPage.MESSAGES)) },
                        HeaderAction("Mark all as read") { vm.markAllRead() },
                    ),
                    contentPadding = padding,
                )
                if (confirmDelete) AppAlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text(if (state.selected.size == 1) "Delete conversation?" else "Delete ${state.selected.size} conversations?") },
                    text = { Text("They move to Recently deleted, where you can restore them for 30 days. Scheduled messages in them are cancelled.") },
                    confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteSelected() }) { Text("Delete") } },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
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
                            is ThreadViewModel.Event.Toast -> toast(e.text)
                            ThreadViewModel.Event.Closed -> nav.popBackStack()
                            ThreadViewModel.Event.PickCustomTime -> pickDateTime(activity) { vm.scheduleAt(it) }
                            is ThreadViewModel.Event.Report -> report(e.target, ReportMedium.SMS, e.from, e.atMs, e.body, e.tactics)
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
                        onRemoveRecipient = vm::removeRecipient, onAddRecipientText = vm::addRecipientText,
                        onPickerTab = vm::setPickerTab, onPickerToggle = vm::togglePicked, onPickerToggleGroup = vm::toggleGroup,
                        onPickerDone = vm::pickerDone, onCreateGroup = { vm.createGroup(it) }, onDeleteGroup = { vm.deleteGroup(it) },
                        onShareContact = vm::openSharePicker,
                        onQuickReply = vm::setDraft,
                        onReveal = vm::reveal,
                        onReport = { vm.report(it) },
                    ),
                    padding,
                    picker = picker,
                )
                if (confirmDelete) AppAlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete conversation?") },
                    text = { Text("It moves to Recently deleted, where you can restore it for 30 days. Scheduled messages in it are cancelled.") },
                    confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete") } },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
            composable(BLOCK_FILTER) {
                val vm: SettingsViewModel = hiltViewModel()
                val blocked by vm.blocked.collectAsStateWithLifecycle()
                val s by vm.state.collectAsStateWithLifecycle()
                var confirmSpam by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                BlockFilterScreen(
                    blocked, s.spamTexts, listOf("Strict", "Balanced", "Contacts only")[s.sensitivity.ordinal],
                    BlockFilterActions(
                        onBack = { nav.popBackStack() }, onBlock = { vm.block(it) }, onUnblock = { vm.unblock(it) },
                        onSensitivity = { nav.navigate(settingsRoute(SettingsPage.CALLER_ID)) },
                        onDeleteSpam = { confirmSpam = true },
                        onSystemBlocked = {
                            open(activity.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent() ?: Intent(Settings.ACTION_SETTINGS))
                        },
                    ),
                    padding,
                )
                if (confirmSpam) AppAlertDialog(
                    onDismissRequest = { confirmSpam = false },
                    title = { Text("Delete all spam?") },
                    text = { Text("Conversations filed as spam are permanently removed from the encrypted store. Threads you've replied to are kept.") },
                    confirmButton = { TextButton(onClick = { confirmSpam = false; vm.action(SettingId.DELETE_SPAM) }) { Text("Delete") } },
                    dismissButton = { TextButton(onClick = { confirmSpam = false }) { Text("Cancel") } },
                )
            }
            composable(MONEY) {
                SecureScreen() // amounts, balances and payees: keep them out of screenshots and Recents
                val vm: MoneyViewModel = hiltViewModel()
                val st by vm.state.collectAsStateWithLifecycle()
                MoneyScreen(st, MoneyActions(onBack = { nav.popBackStack() }, onMonth = vm::setMonth, onOpen = { nav.navigate(threadRoute(key = it)) }), padding)
            }
            composable(BACKUP) {
                val vm: BackupViewModel = hiltViewModel()
                val st by vm.state.collectAsStateWithLifecycle()
                val restoreUri by vm.restoreUri.collectAsStateWithLifecycle()
                val restoreError by vm.restoreError.collectAsStateWithLifecycle()
                val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(com.altercall.data.backup.BackupManager.MIME)) { uri ->
                    if (uri != null) vm.export(uri) else vm.cancelCreate()
                }
                val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pickedForRestore) }
                BackupScreen(
                    st,
                    BackupActions(
                        onBack = { nav.popBackStack() },
                        onCreate = { p -> vm.holdPassword(p); save.launch(vm.suggestedName()) },
                        onPickRestore = { open.launch(arrayOf("*/*")) },
                        onRestore = { vm.restore(it) }, onCancelRestore = vm::cancelRestore,
                    ),
                    padding, askRestorePassword = restoreUri != null, restoreError = restoreError,
                )
            }
            composable(AUTO_REPLIES) {
                val vm: AutoRepliesViewModel = hiltViewModel()
                val st by vm.state.collectAsStateWithLifecycle()
                val draft by vm.draft.collectAsStateWithLifecycle()
                val ctx = androidx.compose.ui.platform.LocalContext.current
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                AutoRepliesScreen(
                    st,
                    AutoRepliesActions(
                        onBack = { nav.popBackStack() }, onToggle = { id, on -> vm.toggle(id, on) }, onEdit = { vm.edit(it.id) },
                        onNew = vm::newRule, onPreset = vm::preset, onReminders = { vm.setReminders(it) },
                    ),
                    padding,
                )
                draft?.let { d ->
                    AutoReplyDialog(
                        d, onChange = vm::change,
                        onPickTime = { start ->
                            val m = if (start) d.startMinute else d.endMinute
                            android.app.TimePickerDialog(ctx, { _, h, min -> vm.setTime(start, h * 60 + min) }, m / 60, m % 60,
                                android.text.format.DateFormat.is24HourFormat(ctx)).show()
                        },
                        onSave = { vm.save() }, onDelete = { vm.delete() }, onDismiss = vm::dismiss,
                    )
                }
            }
            composable(TRASH) {
                SecureScreen()
                val vm: SettingsViewModel = hiltViewModel()
                val trash by vm.trash.collectAsStateWithLifecycle()
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                RecentlyDeletedScreen(
                    trash,
                    TrashActions(onBack = { nav.popBackStack() }, onRestore = { vm.restore(it) }, onDeleteForever = { vm.deleteForever(it) }, onEmpty = { vm.emptyTrash() }),
                    padding,
                )
            }
            composable(
                SETTINGS_ROUTE,
                arguments = listOf(navArgument("page") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                val page = e.arguments?.getString("page")?.let { p -> SettingsPage.entries.firstOrNull { it.name == p } } ?: SettingsPage.MAIN
                val vm: SettingsViewModel = hiltViewModel()
                val s by vm.state.collectAsStateWithLifecycle()
                val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) vm.callVoicemail() }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                SettingsScreen(
                    page, s,
                    SettingsActions(
                        onBack = { nav.popBackStack() },
                        onNav = { id ->
                            val sub = PAGE_FOR[id]
                            if (sub != null) nav.navigate(settingsRoute(sub)) else when (id) {
                                SettingId.BLOCKED, SettingId.BLOCK_FILTER -> nav.navigate(BLOCK_FILTER)
                                SettingId.TRASH -> nav.navigate(TRASH)
                                SettingId.SHIELD -> go(Tab.SHIELD)
                                SettingId.PRIVACY -> go(Tab.VAULT)
                                SettingId.CALLING_ACCOUNTS -> open(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
                                SettingId.TTY, SettingId.HEARING_AID ->
                                    open(Intent(TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                SettingId.RINGTONE -> open(Intent(Settings.ACTION_SOUND_SETTINGS))
                                SettingId.VOICEMAIL_SETTINGS ->
                                    open(Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL), Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS))
                                SettingId.SMS_DEFAULT -> if (!s.smsRoleHeld) requestRole(AppRole.SMS)
                                    else open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                                SettingId.SMS_NOTIFICATIONS ->
                                    open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName))
                            }
                        },
                        onToggle = { id, on -> vm.toggle(id, on) },
                        onChoice = { id, i -> vm.choose(id, i) },
                        onFontSize = { vm.setFontSize(it) },
                        onAction = { id ->
                            if (!vm.action(id)) when (id) {
                                SettingId.CALL_VOICEMAIL -> if (vm.canCall()) vm.callVoicemail() else callPerm.launch(Manifest.permission.CALL_PHONE)
                                SettingId.FEEDBACK -> share("Callion ${s.appVersion} (Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL})\n\nMy feedback:\n", "Send feedback")
                            }
                        },
                        onQuickResponses = { vm.setQuickResponses(it) },
                    ),
                    padding,
                )
            }
            composable(
                CONTACTS_ROUTE,
                arguments = listOf(navArgument("add") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                val add = e.arguments?.getString("add")
                val vm: ContactsViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val readPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.load() }
                val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onWritePermission(it) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
                LaunchedEffect(Unit) {
                    vm.events.collect { ev ->
                        when (ev) {
                            is ContactEvent.Toast -> toast(ev.text)
                            ContactEvent.NeedWrite -> writePerm.launch(Manifest.permission.WRITE_CONTACTS)
                            is ContactEvent.Saved -> { nav.popBackStack(); nav.navigate("$CONTACT/${ev.contactId}") }
                            ContactEvent.Done -> nav.popBackStack()
                        }
                    }
                }
                ContactsScreen(
                    state,
                    ContactsActions(
                        onBack = { nav.popBackStack() }, onQuery = vm::setQuery, onToggleFilter = vm::toggleFilter,
                        onOpen = { c -> if (add != null) vm.addNumber(c.id, add) else nav.navigate("$CONTACT/${c.id}") },
                        onCreate = { nav.navigate(newContactRoute(add)) },
                        onCall = { call(it) },
                        onGrant = { readPerm.launch(Manifest.permission.READ_CONTACTS) },
                    ),
                    padding,
                    addingNumber = add,
                )
            }
            composable(CONTACT_ROUTE, arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                val vm: ContactDetailViewModel = hiltViewModel()
                val c by vm.state.collectAsStateWithLifecycle()
                val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onWritePermission(it) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }
                LaunchedEffect(Unit) {
                    vm.events.collect { ev ->
                        when (ev) {
                            is ContactEvent.Toast -> toast(ev.text)
                            ContactEvent.NeedWrite -> writePerm.launch(Manifest.permission.WRITE_CONTACTS)
                            else -> Unit
                        }
                    }
                }
                ContactDetailScreen(
                    c,
                    ContactDetailActions(
                        onBack = { nav.popBackStack() },
                        onCall = { call(it) },
                        onMessage = { nav.navigate(threadRoute(to = it)) },
                        onShare = { share(vm.shareText(), "Share contact") },
                        onToggleFavourite = { vm.toggleFavourite() },
                        onViewContact = { vm.lookupUri()?.let { open(Intent(Intent.ACTION_VIEW, it)) } },
                        onEdit = { vm.lookupUri()?.let { open(Intent(Intent.ACTION_EDIT, it)) } },
                        onBlock = { vm.block(it) },
                        onEmail = { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(it)))) },
                    ),
                    padding,
                )
            }
            composable(
                CONTACT_NEW_ROUTE,
                arguments = listOf(navArgument("number") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) {
                val vm: NewContactViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onWritePermission(it) }
                LaunchedEffect(Unit) {
                    vm.events.collect { ev ->
                        when (ev) {
                            is ContactEvent.Toast -> toast(ev.text)
                            ContactEvent.NeedWrite -> writePerm.launch(Manifest.permission.WRITE_CONTACTS)
                            is ContactEvent.Saved -> { nav.popBackStack(); nav.navigate("$CONTACT/${ev.contactId}") }
                            ContactEvent.Done -> nav.popBackStack()
                        }
                    }
                }
                NewContactScreen(
                    state,
                    NewContactActions(onBack = { nav.popBackStack() }, onChange = vm::change, onAccount = vm::setAccount, onSave = { vm.save() }),
                    padding,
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
                    onToggleOtpGuard = vm::setOtpGuard,
                    onCheck = { nav.navigate(checkRoute()) },
                    onHelplines = { nav.navigate(HELPLINES) },
                    onToggleScreening = vm::setScreeningOn,
                    onFamily = { nav.navigate(FAMILY) },
                )
            }
            composable(FAMILY) {
                val vm: FamilyViewModel = hiltViewModel()
                val st by vm.state.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { vm.onResume(); onPauseOrDispose { } }
                FamilySafetyScreen(
                    st,
                    FamilyActions(
                        onBack = { nav.popBackStack() }, onElderMode = { vm.setElderMode(it) }, onGuardianAlerts = { vm.setGuardianAlerts(it) },
                        onPick = { nav.navigate(familyPick(PickKind.GUARDIAN)) },
                        onPickFamily = { nav.navigate(familyPick(PickKind.FAMILY)) }, onRemoveFamily = { vm.removeFamily(it) }, onRemove = { vm.remove(it) }, onTest = { vm.sendTest() },
                        onOwnerName = { vm.setOwnerName(it) }, onSetSmsApp = { requestRole(AppRole.SMS) },
                    ),
                    padding,
                )
            }
            composable(FAMILY_PICK) {
                val vm: GuardianPickerViewModel = hiltViewModel()
                val st by vm.state.collectAsStateWithLifecycle()
                // READ_CONTACTS just in time: asked when the picker opens, never at onboarding for this.
                var asked by rememberSaveable { mutableStateOf(false) }
                fun access(afterDenial: Boolean = false): ContactsAccess = when {
                    activity.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED -> ContactsAccess.GRANTED
                    activity.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) -> ContactsAccess.RATIONALE
                    // No rationale after the user has answered means "Don't ask again" (or a policy): only settings can help.
                    afterDenial || asked -> ContactsAccess.BLOCKED
                    else -> ContactsAccess.ASK
                }
                val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    asked = true
                    vm.onAccess(access(afterDenial = true))
                }
                androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
                    val a = access()
                    vm.onAccess(a)
                    if (a == ContactsAccess.ASK) { asked = true; contactsPerm.launch(Manifest.permission.READ_CONTACTS) }
                    onPauseOrDispose { }
                }
                LaunchedEffect(Unit) {
                    vm.events.collect { e ->
                        when (e) {
                            is GuardianPickerViewModel.Event.Message -> toast(e.text)
                            is GuardianPickerViewModel.Event.Done -> { toast(e.text); nav.popBackStack() }
                        }
                    }
                }
                GuardianPickerScreen(
                    st,
                    GuardianPickerActions(
                        onBack = { nav.popBackStack() }, onQuery = vm::setQuery, onToggle = vm::toggle, onAdd = { vm.add() },
                        onAllow = { asked = true; contactsPerm.launch(Manifest.permission.READ_CONTACTS) },
                        onOpenSettings = {
                            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)))
                        },
                        onManual = { n, num -> vm.addManual(n, num) },
                    ),
                    padding,
                )
            }
            composable(CHECK_ROUTE, arguments = listOf(navArgument("text") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                val vm: CheckViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                var reporting by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                CheckScreen(
                    state,
                    CheckActions(
                        onBack = { nav.popBackStack() }, onInput = vm::setInput, onCheck = { vm.check() },
                        onPaste = {
                            val clip = activity.getSystemService(ClipboardManager::class.java)?.primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString()
                            if (text.isNullOrBlank()) toast("Nothing to paste") else { vm.setInput(text); vm.check() }
                        },
                        onReport = { reporting = true },
                        onBlock = { vm.block() },
                    ),
                    padding,
                )
                if (reporting) {
                    val (subject, medium) = vm.reportSubject()
                    ReportSheet(subject.take(40), 0, onPick = { t ->
                        reporting = false
                        val r = state.result
                        report(t, medium, if (medium == ReportMedium.CALL) subject else "", System.currentTimeMillis(),
                            if (medium == ReportMedium.SMS) subject else null, r?.let { com.altercall.ai.guard.TacticDetector.detect(state.input, com.altercall.ai.guard.TextSource.PASTED) }.orEmpty())
                        vm.logReport(t)
                    }, onDismiss = { reporting = false })
                }
            }
            composable(HELPLINES) {
                HelplinesScreen(onBack = { nav.popBackStack() }, onCall = { call(it.number) }, contentPadding = padding)
            }
            composable(Tab.RULES.name) {
                val vm: RulesViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                RulesScreen(
                    state, { t, p, l -> vm.add(t, p, l) }, { vm.delete(it) },
                    { n, g -> vm.saveScript(n, g) }, { vm.setRetention(it) }, { vm.setBiometric(it) }, padding,
                    voiceActions = VoiceActions(
                        onVoice = { vm.setVoice(it) }, onSpeed = { vm.setSpeed(it) }, onPreview = vm::togglePreview,
                        onTestInSimulator = { go(Tab.VAULT) },
                        onImportModel = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    ),
                    onReceptionist = { vm.setReceptionist(it) },
                )
            }
            composable(Tab.VAULT.name) {
                SecureScreen()
                val vm: VaultViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                val codeVm: VaultCodeViewModel = hiltViewModel()
                val code by codeVm.state.collectAsStateWithLifecycle()
                val scope = rememberCoroutineScope()
                val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.setMicGranted(it) }
                LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                    vm.setMicGranted(activity.hasPermission(Manifest.permission.RECORD_AUDIO))
                    codeVm.setCanVerify(BiometricGate.isAvailable(activity))
                    codeVm.refresh()
                }
                LaunchedEffect(Unit) { codeVm.events.collect { toast(it) } }
                /** Biometrics / screen lock first; on a phone with neither, the current code (never for Forgot code). */
                fun verifyOwner(next: VaultSetupStep, allowCode: Boolean) {
                    if (!BiometricGate.isAvailable(activity)) {
                        if (allowCode) codeVm.askCurrentCode(forOff = next == VaultSetupStep.CONFIRM_OFF)
                        else toast(activity.getString(R.string.vault_verify_none))
                        return
                    }
                    scope.launch {
                        if (BiometricGate.authenticate(activity, R.string.vault_verify_title, R.string.vault_verify_subtitle)) codeVm.ownerVerified(next)
                        else toast(activity.getString(R.string.vault_verify_failed))
                    }
                }
                VaultScreen(
                    state, onStartSimulator = { vm.startSimulator() }, onStopSimulator = vm::stopSimulator,
                    onGrantMic = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }, onWipe = { vm.wipe() }, contentPadding = padding,
                    onReply = { t, end -> vm.reply(t, end) },
                    onPlayVoiceNote = vm::toggleVoiceNote, onSeekVoiceNote = vm::seekVoiceNote,
                    secretVault = {
                        SecretVaultSetupCard(
                            code,
                            VaultSetupActions(
                                onSetup = codeVm::startSetup,
                                onChange = { verifyOwner(VaultSetupStep.NEW_CODE, allowCode = true) },
                                onForgot = { verifyOwner(VaultSetupStep.NEW_CODE, allowCode = false) },
                                onTurnOff = { verifyOwner(VaultSetupStep.CONFIRM_OFF, allowCode = true) },
                                onSave = { d, c -> codeVm.save(d, c) },
                                onCheckCurrent = { codeVm.checkCurrent(it) },
                                onConfirmOff = { codeVm.turnOff() },
                                onDismiss = codeVm::dismiss,
                            ),
                        )
                    },
                )
            }
            composable(SECRET_VAULT) {
                SecureScreen() // FLAG_SECURE: no screenshots, screen recording or recents thumbnail
                val vm: SecretVaultViewModel = hiltViewModel()
                val unlocked by vm.unlocked.collectAsStateWithLifecycle()
                val st by vm.state.collectAsStateWithLifecycle()
                // Locked (left Callion, screen off, Lock tapped): leave at once; only the code opens it again.
                LaunchedEffect(unlocked) { if (!unlocked) nav.popBackStack(SECRET_VAULT, inclusive = true) }
                LaunchedEffect(Unit) { vm.events.collect { toast(it) } }
                BackHandler(enabled = st.conversation != null) { vm.closeThread() }
                if (unlocked) SecretVaultScreen(
                    st,
                    SecretVaultActions(
                        onBack = { vm.lock() }, onLock = { vm.lock() }, onSection = vm::setSection,
                        onAddContact = { n, num -> vm.addContact(n, num) }, onRemoveContact = { vm.removeContact(it) },
                        onSearchContacts = { vm.searchContacts(it) },
                        onOpenThread = vm::openThread, onCloseThread = vm::closeThread,
                        onSaveNote = { id, t, b -> vm.saveNote(id, t, b) }, onDeleteNote = { vm.deleteNote(it) },
                        onLoadApps = { vm.loadLaunchable() }, onAddApp = { vm.addApp(it) }, onRemoveApp = { vm.removeApp(it) },
                        onLaunchApp = vm::launch,
                        onPlayVoiceNote = { vm.toggleVoiceNote(it) }, onSeekVoiceNote = { id, ms -> vm.seekVoiceNote(id, ms) },
                    ),
                    padding,
                )
            }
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
