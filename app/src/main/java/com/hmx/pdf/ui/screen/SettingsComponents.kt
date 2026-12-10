package com.hmx.pdf.ui.screen

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import com.hmx.pdf.ui.utils.liquidPressGlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.ui.components.AccentIconTile
import com.hmx.pdf.ui.components.LiquidToggle
import com.hmx.pdf.ui.components.ToolInk
import com.hmx.pdf.ui.components.liquidGlassPanel
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.kyant.backdrop.Backdrop

/** One row of the Settings index: tinted icon tile, title, current value, chevron — iOS Settings. */
@Composable
internal fun SettingsNavRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    value: String?,
    ink: Color,
    sub: Color,
    onClick: () -> Unit
) {
    val isLight = !com.hmx.pdf.ui.theme.LocalIsDarkMode.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.97f else 1f,
        com.hmx.pdf.ui.components.GlassMotion.press(),
        label = "navRowPress"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(18.dp))
            .liquidPressGlow(interaction, onLight = isLight)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AccentIconTile(icon, accent, size = 34, iconSize = 18)
        BasicText(title, Modifier.weight(1f), style = TextStyle(ink, 16.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) BasicText(value, style = TextStyle(sub, 14.sp), maxLines = 1)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), sub.copy(alpha = 0.7f))
    }
}

/** Fade-only entrance for a glass section — translating a `liquidGlassPanel` re-samples its backdrop
 *  every frame of the slide, which is the jank this replaces (see ToolsScreen's own note). */
@Composable
internal fun Transition<Boolean>.sectionFade(index: Int): Modifier {
    val fadeAlpha by animateFloat(
        transitionSpec = { tween(durationMillis = 200, delayMillis = SettingsStaggerStepMs * index, easing = FastOutSlowInEasing) },
        label = "settingsFade$index"
    ) { if (it) 1f else 0f }
    return Modifier.graphicsLayer { alpha = fadeAlpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
}

/** One glass panel, built from [liquidGlassPanel] exactly like every tool screen's own sections. */
@Composable
internal fun SettingsSection(
    backdrop: Backdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    entranceModifier: Modifier,
    padding: androidx.compose.ui.unit.Dp = 20.dp,
    gap: androidx.compose.ui.unit.Dp = 16.dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(entranceModifier)
            .liquidGlassPanel(backdrop, uiSensor, withShadow = false)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(gap),
        horizontalAlignment = horizontalAlignment,
        content = content
    )
}

@Composable
internal fun SettingsSectionHeader(icon: ImageVector, title: String, tint: Color, bottomPad: androidx.compose.ui.unit.Dp = 0.dp) {
    Row(
        Modifier.padding(bottom = bottomPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint)
        BasicText(title, style = TextStyle(ToolInk.text(), 17.sp, FontWeight.SemiBold))
    }
}

@Composable
internal fun SettingsDivider(isLight: Boolean) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(if (isLight) Color.Black.copy(0.04f) else Color.White.copy(0.06f)))
}

/** A row's accent icon badge + title/description + [LiquidToggle] — the same icon-tile language
 *  [AccentIconTile] uses, just sized for a list row instead of a hero card. */
@Composable
internal fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    desc: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    backdrop: Backdrop,
    enabled: Boolean = true
) {
    val ink = ToolInk.text()
    val sub = ToolInk.secondary()
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AccentIconTile(icon, LiquidGlassColors.Blue, size = 34, iconSize = 17)
        Column(Modifier.weight(1f)) {
            BasicText(title, style = TextStyle(ink, 15.sp, FontWeight.Medium))
            BasicText(desc, style = TextStyle(sub, 12.sp))
        }
        LiquidToggle(
            selected = { checked },
            onSelect = { if (enabled) onCheckedChange(it) },
            backdrop = backdrop
        )
    }
}
