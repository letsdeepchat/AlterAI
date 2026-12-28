package com.altercall.presentation.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonAddAlt1
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.components.AppHeader
import com.altercall.presentation.ui.components.ContactAvatar
import com.altercall.presentation.ui.components.FilterPills
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.model.ActivityFilterUi
import com.altercall.presentation.ui.model.ActivityUiState
import com.altercall.presentation.ui.model.CallItemUi
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerSearchUi
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.presentation.ui.model.HeaderAction
import com.altercall.presentation.ui.model.SearchScope
import com.altercall.presentation.ui.theme.AlterColors
import com.altercall.presentation.ui.components.cappedSp
import kotlin.math.abs

class KeypadActions(
    val onDigit: (String) -> Unit = {},
    val onLongZero: () -> Unit = {},
    val onBackspace: () -> Unit = {},
    val onClear: () -> Unit = {},
    val onCall: () -> Unit = {},
    val onPickContact: (ContactUi) -> Unit = {},
    /** Number actions shown as soon as digits are typed. */
    val onCreateContact: (String) -> Unit = {},
    val onAddToContact: (String) -> Unit = {},
    val onSendMessage: (String) -> Unit = {},
    /** Touch and hold 1. */
    val onVoicemail: () -> Unit = {},
    val onOpenContacts: () -> Unit = {},
)

class RecentsActions(
    val onFilter: (ActivityFilterUi) -> Unit = {},
    val onQuery: (String) -> Unit = {},
    /** Search › All, Contacts or Call history. */
    val onSearchScope: (SearchScope) -> Unit = {},
    /** Search › the call button of a contact: call that number now. */
    val onCallContact: (ContactUi) -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    val onUnlock: () -> Unit = {},
    val onAllow: (CallItemUi) -> Unit = {},
    val onBlock: (CallItemUi) -> Unit = {},
    val onCallBack: (CallItemUi) -> Unit = {},
    val onMessage: (CallItemUi) -> Unit = {},
    val onAddContact: (CallItemUi) -> Unit = {},
    /** Recordings: replay the screened conversation aloud (or stop the replay). */
    val onPlay: (CallItemUi) -> Unit = {},
    /** Voice note: play or pause what the caller recorded, and move to a point in it (ms). */
    val onPlayVoiceNote: (CallItemUi) -> Unit = {},
    val onSeekVoiceNote: (CallItemUi, Long) -> Unit = { _, _ -> },
    /** Scam Guard: report this caller to TRAI 1909, Chakshu or 1930. */
    val onReport: (CallItemUi) -> Unit = {},
    /** Copilot: put an action item in the calendar app (its editor opens, filled in). */
    val onAddToCalendar: (CallItemUi, com.altercall.ai.copilot.ActionItem) -> Unit = { _, _ -> },
    /** Copilot: send the summary to a notes app. */
    val onShareSummary: (CallItemUi) -> Unit = {},
)

private val KEYS = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF",
    "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    "*" to "", "0" to "+", "#" to "",
)

/**
 * Dialer tab (start destination), one unified screen: the call history (incoming, outgoing, missed,
 * screened) fills the background with its filter pills, and the keypad sits over it, open by default.
 * Typing a number shows matching contacts and the actions Create new contact · Add to a contact ·
 * Send a message. The keypad folds away (arrow, or as soon as the call history is scrolled) and comes
 * back from the dial-pad button.
 *
 * Searching takes over the whole screen below the field: the keypad is out of the way (it returns as it was when search
 * closes), and [search] is shown with All / Contacts / Call history instead of the call-log filters. [query] is the
 * field's own text, kept apart from the results so typing never waits for them.
 */
@Composable
fun DialerHomeScreen(
    keypadOpen: Boolean,
    onKeypadOpen: (Boolean) -> Unit,
    searching: Boolean,
    onSearchToggle: () -> Unit,
    keypad: DialerUiState,
    keypadActions: KeypadActions,
    recents: ActivityUiState,
    recentsActions: RecentsActions,
    menu: List<HeaderAction>,
    contentPadding: PaddingValues = PaddingValues(),
    query: String = "",
    search: DialerSearchUi = DialerSearchUi(),
) {
    // The keyboard is only ever up here for the search field: keep the last results above it.
    Column(Modifier.fillMaxSize().padding(contentPadding).then(if (searching) Modifier.consumeWindowInsets(contentPadding).imePadding() else Modifier)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            AppHeader(
                title = "Dialer",
                subtitle = when {
                    recents.missedCount > 0 -> "${recents.missedCount} missed · calls screened on-device"
                    else -> "Calls screened on-device"
                },
                searching = searching,
                query = query,
                onQuery = recentsActions.onQuery,
                onSearchToggle = onSearchToggle,
                actions = menu,
                searchHint = "Search calls & contacts",
                extra = { IconButton(onClick = keypadActions.onOpenContacts) { Icon(Icons.Filled.Contacts, "Contacts", tint = AlterColors.TextPrimary) } },
                fullWidthSearch = true,
            )
            if (searching) FilterPills(SearchScope.entries, search.scope, { it.label }, recentsActions.onSearchScope, count = search::count)
            else FilterPills(ActivityFilterUi.entries, recents.filter, { it.label }, recentsActions.onFilter,
                count = { f -> when (f) { ActivityFilterUi.MISSED -> recents.missedCount; ActivityFilterUi.VOICE_NOTES -> recents.newVoiceNotes; else -> 0 }.takeIf { it > 0 } })
        }
        if (searching) Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            SearchResults(search, recents, recentsActions, onPickContact = { keypadActions.onPickContact(it); onKeypadOpen(true) })
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
            // Background: the call history. Bottom padding keeps the last rows reachable above the keypad; it moves
            // with the keypad so the list doesn't jump when the keypad folds away or comes back.
            val listBottom by animateDpAsState(if (keypadOpen) 380.dp else 96.dp, tween(KEYPAD_ANIM_MS), label = "recentsBottom")
            val hideKeypadOnScroll = rememberHideOnScroll(keypadOpen) { onKeypadOpen(false) }
            Box(Modifier.padding(horizontal = 12.dp).nestedScroll(hideKeypadOnScroll)) {
                RecentsList(recents, recentsActions, PaddingValues(top = 4.dp, bottom = listBottom))
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = keypadOpen, modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(KEYPAD_ANIM_MS)) { it } + fadeIn(tween(KEYPAD_ANIM_MS)),
                exit = slideOutVertically(tween(KEYPAD_ANIM_MS)) { it } + fadeOut(tween(KEYPAD_ANIM_MS)),
            ) {
                KeypadPanel(keypad, keypadActions, onCollapse = { onKeypadOpen(false) })
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = !keypadOpen, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                enter = scaleIn(tween(KEYPAD_ANIM_MS)) + fadeIn(tween(KEYPAD_ANIM_MS)),
                exit = scaleOut(tween(KEYPAD_ANIM_MS)) + fadeOut(tween(KEYPAD_ANIM_MS)),
            ) {
                FloatingActionButton(
                    onClick = { onKeypadOpen(true) }, containerColor = AlterColors.Emerald, contentColor = AlterColors.Background,
                    shape = RoundedCornerShape(20.dp),
                ) { Icon(Icons.Filled.Dialpad, "Open keypad") }
            }
        }
    }
}

/** How long the keypad takes to fold away or come back; the call history's bottom padding moves with it. */
private const val KEYPAD_ANIM_MS = 250

/**
 * A nested-scroll hook for the call history: a vertical drag of the list while [open] calls [onHide] (calling it
 * twice before the keypad state updates is harmless). Only the user's finger counts, not a fling that is still
 * running or a scroll made by code, so a fling can't fold the keypad again right after the dial-pad button brought
 * it back; sideways drags never fold it. The hook holds no listener or job: it lives and dies with the composable
 * that attaches it with Modifier.nestedScroll, and it always reads the latest [open] and [onHide].
 */
@Composable
internal fun rememberHideOnScroll(open: Boolean, onHide: () -> Unit): NestedScrollConnection {
    val isOpen by rememberUpdatedState(open)
    val hide by rememberUpdatedState(onHide)
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (isOpen && source == NestedScrollSource.UserInput && available.y != 0f && abs(available.y) >= abs(available.x)) hide()
                return Offset.Zero
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeypadPanel(state: DialerUiState, actions: KeypadActions, onCollapse: () -> Unit) {
    val hasInput = state.input.isNotEmpty()
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .background(AlterColors.Card)
            .border(1.dp, AlterColors.Outline.copy(alpha = 0.7f), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (hasInput) {
            state.contacts.take(2).forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { actions.onPickContact(c) }.padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ContactAvatar(c.name, c.photoUri, 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(c.number, color = AlterColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
        // Number display
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(48.dp))
            Text(
                state.input.ifEmpty { " " }, fontSize = if (state.input.length > 13) 22.sp else 28.sp, fontWeight = FontWeight.Light,
                letterSpacing = 1.sp, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f),
            )
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                if (hasInput) Box(
                    Modifier.size(44.dp).clip(CircleShape).combinedClickable(onClick = actions.onBackspace, onLongClick = actions.onClear),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Backspace, "Delete", tint = AlterColors.TextSecondary) }
            }
        }
        if (state.isEmergency) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Pill("Emergency number — routed by Android", AlterColors.Crimson) }
            Spacer(Modifier.height(4.dp))
        }
        if (hasInput && !state.isEmergency) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NumberAction(Icons.Filled.PersonAdd, "Create new contact", Modifier.weight(1f)) { actions.onCreateContact(state.input) }
                if (state.inputContact == null) NumberAction(Icons.Filled.PersonAddAlt1, "Add to a contact", Modifier.weight(1f)) { actions.onAddToContact(state.input) }
                NumberAction(Icons.Filled.Message, "Send a message", Modifier.weight(1f)) { actions.onSendMessage(state.input) }
            }
        }
        KEYS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (d, letters) ->
                    Column(
                        Modifier.padding(4.dp).size(width = 92.dp, height = 52.dp).clip(RoundedCornerShape(26.dp))
                            .background(AlterColors.CardHigh)
                            .combinedClickable(
                                onClick = { actions.onDigit(d) },
                                onLongClick = when (d) { "0" -> actions.onLongZero; "1" -> actions.onVoicemail; else -> null },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(d, fontSize = 22.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp)
                        when {
                            d == "1" -> Icon(Icons.Filled.Voicemail, "Hold for voicemail", tint = AlterColors.TextMuted, modifier = Modifier.size(12.dp))
                            letters.isNotEmpty() -> Text(letters, fontSize = 9.sp, color = AlterColors.TextMuted, letterSpacing = 1.5.sp, lineHeight = 10.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = onCollapse) { Icon(Icons.Filled.KeyboardArrowDown, "Hide keypad", tint = AlterColors.TextSecondary) }
            }
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(if (hasInput) AlterColors.Emerald else AlterColors.Emerald.copy(alpha = 0.45f))
                    .clickable(enabled = hasInput) { actions.onCall() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Call, "Call", tint = AlterColors.Background, modifier = Modifier.size(28.dp)) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(onClick = actions.onOpenContacts) { Icon(Icons.Filled.Contacts, "Contacts", tint = AlterColors.TextSecondary) }
            }
        }
    }
}

@Composable
private fun NumberAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(AlterColors.Emerald.copy(alpha = 0.12f)).clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = AlterColors.Emerald, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = AlterColors.Emerald, style = MaterialTheme.typography.labelMedium, fontSize = cappedSp(12.sp), lineHeight = cappedSp(13.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
