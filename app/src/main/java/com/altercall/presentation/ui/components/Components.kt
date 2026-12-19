package com.altercall.presentation.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.altercall.domain.CallOutcome
import com.altercall.domain.CallerIntent
import com.altercall.domain.Speaker
import com.altercall.presentation.ui.model.Check
import com.altercall.presentation.ui.theme.AlterColors

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AlterColors.Card)
            .border(1.dp, AlterColors.Outline.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title.uppercase(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp), color = AlterColors.TextSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

/**
 * Font size for a short label inside a fixed-size control (icon button, swipe track, action chip). It follows the
 * user's font size up to [max] times, then stops, so the label never breaks mid-word; the icon and its content
 * description carry the meaning at any size. Body text never uses this.
 */
@Composable
fun cappedSp(size: TextUnit, max: Float = 1.3f): TextUnit {
    val scale = LocalDensity.current.fontScale
    return if (scale <= max) size else (size.value * max / scale).sp
}

/** True at the largest font sizes (150 % and up), where rows drop secondary tags to keep names readable. */
@Composable
fun largeFont(): Boolean = LocalDensity.current.fontScale >= 1.5f

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
        // One line always: at large font sizes a wrapped pill turns into a tall oval that pushes the row apart.
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

fun riskColor(score: Double): Color = when {
    score >= 0.85 -> AlterColors.Crimson
    score >= 0.35 -> AlterColors.Amber
    else -> AlterColors.Emerald
}

@Composable
fun RiskBadge(score: Double, modifier: Modifier = Modifier) =
    Pill("${(score * 100).toInt()}% risk", riskColor(score), modifier)

fun outcomeColor(o: CallOutcome): Color = when (o) {
    CallOutcome.BLOCKED, CallOutcome.AI_REJECTED -> AlterColors.Crimson
    CallOutcome.AI_ESCALATED, CallOutcome.USER_TOOK_OVER, CallOutcome.ALLOWED -> AlterColors.Emerald
    CallOutcome.MESSAGE_TAKEN, CallOutcome.FAILED_OPEN -> AlterColors.Amber
    CallOutcome.MISSED, CallOutcome.DECLINED -> AlterColors.Crimson
    CallOutcome.AI_REPLIED -> AlterColors.Sky
}

fun outcomeLabel(o: CallOutcome): String = when (o) {
    CallOutcome.ALLOWED -> "Allowed"
    CallOutcome.BLOCKED -> "Blocked"
    CallOutcome.AI_REJECTED -> "AI rejected"
    CallOutcome.AI_ESCALATED -> "AI → you"
    CallOutcome.USER_TOOK_OVER -> "You took over"
    CallOutcome.MESSAGE_TAKEN -> "Message"
    CallOutcome.MISSED -> "Missed"
    CallOutcome.FAILED_OPEN -> "Rang normally"
    CallOutcome.DECLINED -> "Declined"
    CallOutcome.AI_REPLIED -> "AI replied"
}

fun intentLabel(i: CallerIntent): String = when (i) {
    CallerIntent.DELIVERY -> "Delivery"
    CallerIntent.BANK_VERIFIED -> "Bank / Institution"
    CallerIntent.PERSONAL -> "Personal"
    CallerIntent.TELEMARKETING -> "Telemarketing"
    CallerIntent.SCAM_URGENCY -> "Scam urgency"
    CallerIntent.SILENCE -> "Silence"
    CallerIntent.UNKNOWN -> "Unclear"
}

fun intentColor(i: CallerIntent): Color = when (i) {
    CallerIntent.DELIVERY, CallerIntent.PERSONAL, CallerIntent.BANK_VERIFIED -> AlterColors.Sky
    CallerIntent.TELEMARKETING -> AlterColors.Amber
    CallerIntent.SCAM_URGENCY -> AlterColors.Crimson
    CallerIntent.SILENCE, CallerIntent.UNKNOWN -> AlterColors.TextSecondary
}

@Composable
fun IntentChip(i: CallerIntent, modifier: Modifier = Modifier) = Pill(intentLabel(i), intentColor(i), modifier)

@Composable
fun CheckRow(label: String, detail: String, check: Check) {
    val (icon, color) = when (check) {
        Check.OK -> Icons.Filled.CheckCircle to AlterColors.Emerald
        Check.WARN -> Icons.Filled.Warning to AlterColors.Amber
        Check.FAIL -> Icons.Filled.Error to AlterColors.Crimson
        Check.PENDING -> Icons.Filled.HourglassTop to AlterColors.TextMuted
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AlterColors.TextSecondary)
        }
    }
}

@Composable
fun PulsingDot(color: Color, size: Dp = 10.dp) {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = a)))
}

@Composable
fun TranscriptBubble(speaker: Speaker, text: String, meta: String?, intent: CallerIntent? = null) {
    val isAi = speaker == Speaker.AI
    val isSystem = speaker == Speaker.SYSTEM
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = if (isAi) Arrangement.Start else Arrangement.End,
    ) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = if (isAi) 4.dp else 16.dp, bottomEnd = if (isAi) 16.dp else 4.dp))
                .background(
                    when {
                        isSystem -> AlterColors.Amber.copy(alpha = 0.12f)
                        isAi -> AlterColors.Emerald.copy(alpha = 0.12f)
                        else -> AlterColors.CardHigh
                    },
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                when (speaker) { Speaker.AI -> "AI assistant"; Speaker.CALLER -> "Caller"; Speaker.SYSTEM -> "System" },
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = when { isSystem -> AlterColors.Amber; isAi -> AlterColors.Emerald; else -> AlterColors.Sky },
            )
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (meta != null || intent != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (intent != null) { IntentChip(intent); Spacer(Modifier.width(6.dp)) }
                    if (meta != null) Text(meta, fontSize = 10.sp, color = AlterColors.TextMuted)
                }
            }
        }
    }
}

@Composable
fun LevelMeter(level: Float, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        val bars = 16
        repeat(bars) { i ->
            val center = 1f - kotlin.math.abs(i - bars / 2f) / (bars / 2f)
            val h = (4 + 20 * (level * (0.4f + 0.6f * center))).coerceIn(4f, 24f)
            Box(Modifier.width(4.dp).height(h.dp).clip(RoundedCornerShape(2.dp)).background(color.copy(alpha = 0.4f + 0.6f * level)))
        }
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AlterColors.TextSecondary)
        }
        trailing?.invoke()
    }
}

/** Segmented single-choice control (custom, so it renders identically on every Material3 version). */
@Composable
fun <T> SegmentedControl(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AlterColors.Background)
            .border(1.dp, AlterColors.Outline, RoundedCornerShape(14.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                    .background(if (on) AlterColors.Emerald.copy(alpha = 0.18f) else Color.Transparent)
                    // selectable, not just clickable: TalkBack (and tests) can tell which option is the active one.
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onSelect(value) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, maxLines = 1, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) AlterColors.Emerald else AlterColors.TextSecondary)
            }
        }
    }
}

/** Elder mode (1.3.0): text this much larger than the phone's own setting, capped so layouts still fit. */
const val ELDER_FONT_BOOST = com.altercall.domain.TextScale.ELDER_BOOST

/**
 * Elder mode's bigger text for everything inside [content]. It scales on top of the phone's font size and stops at
 * 2x, the largest size every Callion screen is checked at.
 */
@Composable
fun ElderScale(enabled: Boolean, content: @Composable () -> Unit) =
    AppTextScale(com.altercall.domain.FontSizePreset.DEFAULT, enabled, content)

/**
 * Settings › Font size (1.4.0) and elder mode, for everything inside [content]: the phone's font scale × the preset ×
 * elder mode, clamped by [com.altercall.domain.TextScale.effective]. Changing the preset rescales text at once, with
 * no restart, because only LocalDensity's fontScale changes.
 */
@Composable
fun AppTextScale(preset: com.altercall.domain.FontSizePreset, elder: Boolean, content: @Composable () -> Unit) {
    // Always the same provider, so switching the size only rescales text. Branching here would make Compose
    // rebuild everything inside, which resets navigation back to the start screen.
    val d = LocalDensity.current
    val scaled = androidx.compose.ui.unit.Density(d.density, com.altercall.domain.TextScale.effective(d.fontScale, preset, elder))
    androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides scaled, content = content)
}
