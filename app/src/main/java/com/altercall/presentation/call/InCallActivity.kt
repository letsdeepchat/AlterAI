package com.altercall.presentation.call

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.altercall.presentation.ui.model.InCallPhase
import com.altercall.presentation.ui.screens.InCallScreen
import com.altercall.presentation.ui.theme.AlterTheme
import com.altercall.presentation.viewmodel.InCallViewModel
import com.altercall.security.SecureScreen
import dagger.hilt.android.AndroidEntryPoint

/** Lock-screen capable in-call / Live Screening Takeover activity. */
@AndroidEntryPoint
class InCallActivity : ComponentActivity() {

    private val vm: InCallViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            AlterTheme {
                SecureScreen() // live transcript must never appear in screenshots / recents
                val state by vm.state.collectAsStateWithLifecycle()
                LaunchedEffect(state.phase) { if (state.phase == InCallPhase.ENDED && state.label.isNotEmpty()) finish() }
                InCallScreen(
                    state = state,
                    onAnswer = vm::answer, onDecline = vm::decline, onHangUp = vm::hangUp, onTakeOver = vm::takeOver,
                    onMute = vm::mute, onSpeaker = vm::speaker, onHold = vm::hold, onKeypad = {},
                )
            }
        }
    }
}
