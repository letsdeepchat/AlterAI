package com.altercall.presentation.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.presentation.ui.theme.AlterColors

/** Loads a contact photo (content:// URI) off the main thread. Provided by the app; absent in previews. */
fun interface PhotoLoader { suspend fun load(uri: String): ImageBitmap? }

val LocalPhotoLoader = staticCompositionLocalOf<PhotoLoader?> { null }

private val PALETTE = listOf(AlterColors.Emerald, AlterColors.Sky, AlterColors.Amber, Color(0xFFB388FF), Color(0xFFFF8A80), Color(0xFF80CBC4))

/** Stable colour per name so a contact keeps its colour everywhere. */
fun avatarColor(seed: String): Color = PALETTE[(seed.hashCode() and 0x7fffffff) % PALETTE.size]

/** Contact photo if there is one, else a coloured initial. */
@Composable
fun ContactAvatar(name: String, photoUri: String?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val loader = LocalPhotoLoader.current
    val photo by produceState<ImageBitmap?>(null, photoUri, loader) { value = photoUri?.let { loader?.load(it) } }
    val tint = avatarColor(name)
    Box(modifier.size(size).clip(CircleShape).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        val p = photo
        if (p != null) Image(p, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Text(
            name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#", color = tint, fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}
