package com.altercall.presentation.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.components.Pill
import com.altercall.presentation.ui.model.ContactUi
import com.altercall.presentation.ui.model.DialerUiState
import com.altercall.presentation.ui.theme.AlterColors

private val KEYS = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF",
    "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    "*" to "", "0" to "+", "#" to "",
)

@Composable
fun DialerScreen(
    state: DialerUiState,
    onDigit: (String) -> Unit,
    onLongZero: () -> Unit,
    onBackspace: () -> Unit,
    onCall: () -> Unit,
    onQuery: (String) -> Unit,
    onPickContact: (ContactUi) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    /** False when the screen header owns search (Dialer home). */
    showSearchField: Boolean = true,
) {
    Column(Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 16.dp)) {
        if (showSearchField) OutlinedTextField(
            value = state.query, onValueChange = onQuery, singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text("Search contacts (read on the fly, never stored)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = AlterColors.Card, focusedContainerColor = AlterColors.Card),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp)) {
            if (!state.contactsPermission) item {
                Text("Contacts permission not granted — dial numbers directly.", color = AlterColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(8.dp))
            }
            items(state.contacts, key = { "${it.id}-${it.number}" }) { c ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPickContact(c) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(AlterColors.Emerald.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        Text(c.name.take(1).uppercase(), color = AlterColors.Emerald, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column { Text(c.name, style = MaterialTheme.typography.bodyLarge); Text(c.number, color = AlterColors.TextSecondary, fontSize = 13.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                state.input.ifEmpty { " " }, fontSize = 32.sp, fontWeight = FontWeight.Light, letterSpacing = 1.sp,
                textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f),
            )
            if (state.input.isNotEmpty()) IconButton(onClick = onBackspace) { Icon(Icons.Filled.Backspace, "Delete", tint = AlterColors.TextSecondary) }
        }
        if (state.isEmergency) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Pill("Emergency number — routed by Android", AlterColors.Crimson) }
            Spacer(Modifier.height(6.dp))
        }
        KEYS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (d, letters) ->
                    Column(
                        Modifier.padding(5.dp).size(width = 92.dp, height = 60.dp).clip(RoundedCornerShape(30.dp))
                            .background(AlterColors.Card).clickable { onDigit(d) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(d, fontSize = 26.sp, fontWeight = FontWeight.Normal)
                        if (letters.isNotEmpty()) Text(letters, fontSize = 10.sp, color = AlterColors.TextMuted, letterSpacing = 1.5.sp)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(68.dp).aspectRatio(1f).clip(CircleShape).background(AlterColors.Emerald).clickable(enabled = state.input.isNotBlank()) { onCall() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Call, "Call", tint = AlterColors.Background, modifier = Modifier.size(30.dp)) }
        }
    }
}
