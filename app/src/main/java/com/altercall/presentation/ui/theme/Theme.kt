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

/**
 * Callion's type scale (rebalanced in 1.4.0). Material's defaults are sized for tablets and sparse screens; on a phone
 * full of messages, call rows and cards they crowded everything (28 sp screen titles, 16 sp list text). Settings ›
 * Font size multiplies the scale below (see FontSizePreset and TextScale in :core): Large draws it as written,
 * Standard at 0.92×, Compact (the default) at 0.85× so lists sit in proportion with menus and Android's own screens.
 * The sizes listed are as written (Large); at Compact, list titles are ≈12.8 sp and screen titles 17 sp.
 *
 *  - Screen titles (headlineMedium) 20 sp SemiBold; sub-screen and dialog titles (titleLarge) 18 sp.
 *  - List primary labels: contact name, rule and card titles (titleMedium) 15 sp SemiBold.
 *  - Message bubbles and body text (bodyLarge / bodyMedium) 15 / 14 sp, line height ≈1.4×.
 *  - Secondary text: previews, helper subtitles (bodySmall) 12.5 sp.
 *  - Section headers (labelMedium, upper case in SectionCard) 12 sp Medium; timestamps, badges, chips 11–12 sp.
 */
private val typography = Typography(
    displaySmall = base.displaySmall.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    headlineSmall = base.headlineSmall.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    titleSmall = base.titleSmall.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.15.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.5.sp, letterSpacing = 0.15.sp),
    bodySmall = base.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp),
    labelLarge = base.labelLarge.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    labelMedium = base.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = base.labelSmall.copy(fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.6.sp, fontWeight = FontWeight.Medium),
)

val MonoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 17.sp)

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
