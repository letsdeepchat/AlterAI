package com.altercall.presentation.call

import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.altercall.presentation.ui.screens.InCallScreen
import com.altercall.telecom.CallActionReceiver
import com.altercall.telecom.CallCleanup
import com.altercall.telecom.CallManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.altercall.presentation.ui.theme.AlterTheme
import com.altercall.presentation.viewmodel.InCallViewModel
import com.altercall.security.SecureScreen
import dagger.hilt.android.AndroidEntryPoint

/**
 * Lock-screen capable in-call / Live Screening Takeover activity.
 *
 * It closes itself (finishAndRemoveTask) as soon as CallManager has no call or a DISCONNECTED one.
 * This is watched from CREATED, not STARTED, so a call that ends while the screen is off or the
 * activity is behind the lock screen still closes it: before 1.0.3 the screen only closed if it
 * happened to observe the short-lived DISCONNECTED state, and otherwise stayed with an End button.
 */
@AndroidEntryPoint
class InCallActivity : ComponentActivity() {

    private val vm: InCallViewModel by viewModels()
    @Inject lateinit var callManager: CallManager
    @Inject lateinit var settings: com.altercall.data.prefs.SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) actOnNotificationButton(intent)
        if (vm.noLiveCall()) {
            // Opened from a notification whose call is already gone: clear it and leave.
            CallCleanup.clearAll(this, callManager)
            finishAndRemoveTask()
            return
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                vm.callGone.first { it }
                finishAndRemoveTask()
            }
        }
        setContent {
            // Settings › Font size applies to the call screen too.
            val fontSize by androidx.compose.runtime.remember { settings.settings.map { it.fontSize } }
                .collectAsStateWithLifecycle(com.altercall.domain.FontSizePreset.DEFAULT)
            AlterTheme { com.altercall.presentation.ui.components.AppTextScale(fontSize) {
                SecureScreen() // live transcript must never appear in screenshots / recents
                val state by vm.state.collectAsStateWithLifecycle()
                val recentNotes by vm.recentNotes.collectAsStateWithLifecycle()
                // More › Note: Back closes the note first, and earlier notes load only while it is open.
                val noteOpen = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                val locked by phoneLocked.collectAsStateWithLifecycle()
                BackHandler(enabled = noteOpen.value) { noteOpen.value = false }
                LaunchedEffect(noteOpen.value, locked) { vm.notesPanel(noteOpen.value, locked) }
                InCallScreen(
                    state = state,
                    onAnswer = vm::answer, onDecline = vm::decline, onHangUp = vm::hangUp, onTakeOver = vm::takeOver,
                    onMute = vm::mute, onSpeaker = vm::speaker, onHold = vm::hold, onKeypad = {},
                    onReply = { vm.reply(it) }, onDtmf = { vm.dtmf(it) },
                    onSwap = { vm.swap() }, onMerge = { vm.merge() },
                    // Add call: our own keypad; placing the call there holds this one and brings this screen back.
                    onAddCall = { runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL).setPackage(packageName)) } },
                    onAnswerWaiting = { vm.answerWaiting(it) },
                    onSeparate = { vm.separate(it) }, onEndParticipant = { vm.endParticipant(it) },
                    onSelectSim = { vm.selectSim(it) },
                    onBluetooth = vm::bluetooth,
                    onBluetoothSettings = { runCatching { startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) } },
                    onContact = { openContact(state.number) },
                    onBlock = { vm.block(state.number) },
                    onNote = vm::saveNote,
                    noteOpen = noteOpen, recentNotes = recentNotes,
                    onUnlockNotes = { afterUnlock { } }, onOpenCall = ::openCall,
                    onSayForMe = { text, end -> vm.sayForMe(text, end) },
                )
            } }
        }
    }

    /**
     * ⋮ › View contact / Add to contacts. Opens Callion's own contact page (or a new contact with the number filled in)
     * over the call; the call keeps going and its notification brings this screen back.
     */
    private fun openContact(number: String?) {
        vm.contactFor(number) { id ->
            val open = {
                runCatching {
                    startActivity(Intent(this, com.altercall.presentation.MainActivity::class.java)
                        .setAction(com.altercall.presentation.MainActivity.ACTION_OPEN_CONTACT)
                        .putExtra(com.altercall.presentation.MainActivity.EXTRA_CONTACT_ID, id ?: -1L)
                        .putExtra(com.altercall.presentation.MainActivity.EXTRA_NUMBER, number)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
            // This screen shows over the lock screen; contacts don't, so unlock first rather than open them unseen.
            afterUnlock { open() }
        }
    }

    /** ⋮ › Note › an earlier note › Open call: that call in Callion's history. The call going on isn't touched. */
    private fun openCall(id: Long) = afterUnlock {
        runCatching {
            startActivity(Intent(this, com.altercall.presentation.MainActivity::class.java)
                .setAction(com.altercall.presentation.MainActivity.ACTION_OPEN_CALL)
                .putExtra(com.altercall.presentation.MainActivity.EXTRA_CALL_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }

    private val phoneLocked = MutableStateFlow(true)
    private fun isLocked() = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** Asks for the PIN or fingerprint if the phone is locked, then runs [then]. */
    private fun afterUnlock(then: () -> Unit) {
        if (!isLocked()) { phoneLocked.value = false; then(); return }
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { phoneLocked.value = false; then() }
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        phoneLocked.value = isLocked()
    }

    /**
     * Coming back to this screen (recents, the lock screen, a notification) after the call ended
     * while it was stopped: close it rather than show a dead call.
     */
    override fun onResume() {
        super.onResume()
        phoneLocked.value = isLocked()
        if (vm.noLiveCall() && callManager.call.value.let { it == null || it.state == com.altercall.telecom.CallUiState.DISCONNECTED }) {
            CallCleanup.clearAll(this, callManager)
            finishAndRemoveTask()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        actOnNotificationButton(intent)
    }

    /**
     * Answer / Take over tapped in the call notification opens this screen (Android 12+ won't let a
     * broadcast open it), and the call is answered here. The action is cleared first so a
     * re-created activity never answers twice. A stale tap clears the call UI (see CallActionReceiver).
     */
    private fun actOnNotificationButton(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != CallActionReceiver.ACTION_ANSWER && action != CallActionReceiver.ACTION_TAKE_OVER) return
        setIntent(Intent(intent).setAction(null))
        CallActionReceiver.handle(this, callManager, action, intent.getLongExtra(CallActionReceiver.EXTRA_CALL_KEY, -1L))
    }
}
