package com.altercall.presentation.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.altercall.presentation.ui.components.AppHeader
import com.altercall.presentation.ui.components.FilterPills
import com.altercall.presentation.ui.components.SegmentedControl
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerMode
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.presentation.ui.model.HeaderAction

class KeypadActions(
    val onDigit: (String) -> Unit = {},
    val onLongZero: () -> Unit = {},
    val onBackspace: () -> Unit = {},
    val onCall: () -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onPickContact: (ContactUi) -> Unit = {},
)

class RecentsActions(
    val onFilter: (ActivityFilterUi) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    val onUnlock: () -> Unit = {},
    val onAllow: (CallItemUi) -> Unit = {},
    val onBlock: (CallItemUi) -> Unit = {},
)

/**
 * Dialer tab (start destination): header with search + overflow, Keypad | Recents switch.
 * Recents is the former Activity tab — call history with AI verdicts, pills All · Non-spam ·
 * Spam · Recordings (AI-screened calls with transcripts).
 */
@Composable
fun DialerHomeScreen(
    mode: DialerMode,
    onMode: (DialerMode) -> Unit,
    searching: Boolean,
    onSearchToggle: () -> Unit,
    keypad: DialerUiState,
    keypadActions: KeypadActions,
    recents: ActivityUiState,
    recentsActions: RecentsActions,
    menu: List<HeaderAction>,
    contentPadding: PaddingValues = PaddingValues(),
) {
    Column(Modifier.fillMaxSize().padding(contentPadding)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            AppHeader(
                title = "Dialer",
                subtitle = if (mode == DialerMode.KEYPAD) "Calls screened on-device" else "History · encrypted on this phone",
                searching = searching,
                query = if (mode == DialerMode.KEYPAD) keypad.query else recents.query,
                onQuery = if (mode == DialerMode.KEYPAD) keypadActions.onQuery else recentsActions.onQuery,
                onSearchToggle = onSearchToggle,
                actions = menu,
                searchHint = if (mode == DialerMode.KEYPAD) "Search contacts" else "Search calls",
            )
            SegmentedControl(DialerMode.entries.map { it to it.label }, mode, onMode)
            if (mode == DialerMode.RECENTS) {
                Spacer(Modifier.height(6.dp))
                FilterPills(ActivityFilterUi.entries, recents.filter, { it.label }, { recentsActions.onFilter(it); onMode(DialerMode.RECENTS) })
            }
        }
        Box(Modifier.weight(1f)) {
            when (mode) {
                DialerMode.KEYPAD -> DialerScreen(
                    keypad, keypadActions.onDigit, keypadActions.onLongZero, keypadActions.onBackspace, keypadActions.onCall,
                    keypadActions.onQuery, keypadActions.onPickContact, PaddingValues(), showSearchField = false,
                )
                DialerMode.RECENTS -> Box(Modifier.padding(horizontal = 16.dp)) {
                    RecentsList(
                        recents, recentsActions.onToggle, recentsActions.onUnlock, recentsActions.onAllow, recentsActions.onBlock,
                        PaddingValues(top = 6.dp, bottom = 12.dp),
                    )
                }
            }
        }
    }
}
