package com.altercall.presentation.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.SwitchDefaults

/** Pure Compose (no android.* imports) so screens can be rendered on the JVM for previews. */
object AlterColors {
    val Background = Color(0xFF0B0F14)
    val Card = Color(0xFF131922)
    val CardHigh = Color(0xFF1A2230)
    val Outline = Color(0xFF243042)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Crimson = Color(0xFFEF4444)
    val Sky = Color(0xFF38BDF8)
    val TextPrimary = Color(0xFFE6EDF3)
    val TextSecondary = Color(0xFF8B98A9)
    val TextMuted = Color(0xFF5B6878)
}

private val scheme = darkColorScheme(
    primary = AlterColors.Emerald,
    onPrimary = Color(0xFF00130C),
    primaryContainer = Color(0xFF0E3B2E),
    onPrimaryContainer = AlterColors.Emerald,
    secondary = AlterColors.Amber,
    onSecondary = Color(0xFF1F1300),
    tertiary = AlterColors.Sky,
    error = AlterColors.Crimson,
    onError = Color.White,
    background = AlterColors.Background,
    onBackground = AlterColors.TextPrimary,
    surface = AlterColors.Background,
    onSurface = AlterColors.TextPrimary,
    surfaceVariant = AlterColors.Card,
    onSurfaceVariant = AlterColors.TextSecondary,
    outline = AlterColors.Outline,
    outlineVariant = AlterColors.Outline,
)

private val base = Typography()
private val typography = Typography(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(letterSpacing = 0.8.sp, fontWeight = FontWeight.Medium),
)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)

@Composable
fun alterSwitchColors() = SwitchDefaults.colors(
    checkedTrackColor = AlterColors.Emerald, checkedThumbColor = Color.White,
    uncheckedTrackColor = AlterColors.CardHigh, uncheckedThumbColor = AlterColors.TextSecondary,
    uncheckedBorderColor = AlterColors.Outline,
)

@Composable
fun AlterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
