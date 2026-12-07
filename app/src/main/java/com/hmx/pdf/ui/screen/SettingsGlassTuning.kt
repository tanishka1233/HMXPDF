package com.hmx.pdf.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.GlassChoiceChip
import com.hmx.pdf.ui.components.LiquidButton
import com.hmx.pdf.ui.components.LiquidSlider
import com.hmx.pdf.ui.components.ToolPrimaryButton
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.material.icons.rounded.Layers

/**
 * Settings -> Liquid Glass: kyant's Glass Playground knobs, app-wide. A live preview chip sits over a
 * busy swatch (the wallpaper is usually flat, which would hide blur and refraction), presets on top,
 * then every parameter. Changes apply to every glass surface instantly and persist.
 */
@Composable
internal fun GlassTuningPage(
    backdrop: Backdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    ink: Color,
    sub: Color
) {
    val context = LocalContext.current
    val style = com.hmx.pdf.ui.components.GlassSettings.style
    fun set(s: com.hmx.pdf.ui.components.GlassStyle) =
        com.hmx.pdf.ui.components.GlassSettings.update(context, s)
    val isLight = !com.hmx.pdf.ui.theme.LocalIsDarkMode.current

    // Preview: a glass chip over a vivid, detailed strip so every knob is visible.
    val previewBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    Box(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(28.dp)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .matchParentSize()
                .layerBackdrop(previewBackdrop)
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(Color(0xFF0A84FF), Color(0xFFBF5AF2), Color(0xFFFF375F), Color(0xFFFF9F0A), Color(0xFF30D158))
                    )
                )
        ) {
            Column(Modifier.matchParentSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                repeat(4) {
                    BasicText("HMX PDF  •  Aa Bb Cc  •  0123456789", style = TextStyle(Color.White.copy(0.9f), 13.sp, FontWeight.Bold), maxLines = 1)
                }
            }
        }
        LiquidButton(onClick = {}, backdrop = previewBackdrop, surfaceColor = if (isLight) Color(0xFFFAFAFA).copy(0.35f) else Color(0xFF1E1E1E).copy(0.35f)) {
            BasicText(stringResource(R.string.glass_preview), style = TextStyle(ink, 16.sp, FontWeight.SemiBold))
        }
    }

    SettingsSection(backdrop, uiSensor, Modifier, gap = 12.dp) {
        val presets = listOf(
            com.hmx.pdf.ui.components.GlassStyle.Default to stringResource(R.string.glass_preset_default),
            com.hmx.pdf.ui.components.GlassStyle.Readable to stringResource(R.string.glass_preset_readable),
            com.hmx.pdf.ui.components.GlassStyle.Crystal to stringResource(R.string.glass_preset_crystal),
            com.hmx.pdf.ui.components.GlassStyle.Performance to stringResource(R.string.glass_preset_performance)
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { (p, label) ->
                GlassChoiceChip(label = label, selected = style == p, onClick = { set(p) }, backdrop = backdrop, accent = LiquidGlassColors.Blue)
            }
        }
    }

    SettingsSection(backdrop, uiSensor, Modifier, gap = 6.dp) {
        @Composable
        fun knob(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(label, style = TextStyle(ink, 14.sp, FontWeight.Medium))
                BasicText("%.2f".format(value), style = TextStyle(sub, 13.sp))
            }
            LiquidSlider(
                value = { value },
                onValueChange = onChange,
                valueRange = range,
                visibilityThreshold = 0.005f,
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth()
            )
        }
        knob(stringResource(R.string.glass_blur), style.blur, 0f..3f) { set(style.copy(blur = it)) }
        knob(stringResource(R.string.glass_refraction_height), style.refractionHeight, 0f..2f) { set(style.copy(refractionHeight = it)) }
        knob(stringResource(R.string.glass_refraction_amount), style.refractionAmount, 0f..2f) { set(style.copy(refractionAmount = it)) }
        knob(stringResource(R.string.glass_tint), style.tint, 0f..2.5f) { set(style.copy(tint = it)) }
        knob(stringResource(R.string.glass_vibrancy), style.saturation, 0.5f..2.5f) { set(style.copy(saturation = it)) }
        knob(stringResource(R.string.glass_brightness), style.brightness, -0.3f..0.3f) { set(style.copy(brightness = it)) }
        knob(stringResource(R.string.glass_highlight), style.highlight, 0f..1f) { set(style.copy(highlight = it)) }
        knob(stringResource(R.string.glass_corners), style.corners, 0.4f..1.4f) { set(style.copy(corners = it)) }
        SettingsDivider(isLight)
        SettingsToggleRow(
            icon = Icons.Rounded.Layers,
            title = stringResource(R.string.glass_depth),
            desc = stringResource(R.string.glass_depth_desc),
            checked = style.depthEffect,
            onCheckedChange = { set(style.copy(depthEffect = it)) },
            backdrop = backdrop
        )
        SettingsDivider(isLight)
        SettingsToggleRow(
            icon = Icons.Rounded.AutoAwesome,
            title = stringResource(R.string.glass_chromatic),
            desc = stringResource(R.string.glass_chromatic_desc),
            checked = style.chromaticAberration,
            onCheckedChange = { set(style.copy(chromaticAberration = it)) },
            backdrop = backdrop
        )
        Spacer(Modifier.height(8.dp))
        ToolPrimaryButton(
            text = stringResource(R.string.glass_reset),
            onClick = { set(com.hmx.pdf.ui.components.GlassStyle.Default) },
            backdrop = backdrop,
            accent = LiquidGlassColors.Blue,
            icon = Icons.Rounded.Refresh,
            modifier = Modifier.fillMaxWidth()
        )
    }

    MotionTuningSection(backdrop, uiSensor, ink, sub)
}

/**
 * Settings -> Liquid Glass -> Motion: the spring physics every glass control shares (press swell,
 * release jiggle, drag stretch, long-press bloom, bounce and speed), with profiles and a button to
 * feel the result. Values are multipliers on the designed motion; Normal is the design.
 */
@Composable
private fun MotionTuningSection(
    backdrop: Backdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    ink: Color,
    sub: Color
) {
    val context = LocalContext.current
    val motion = com.hmx.pdf.ui.components.MotionSettings.style
    fun set(m: com.hmx.pdf.ui.components.MotionStyle) =
        com.hmx.pdf.ui.components.MotionSettings.update(context, m)
    val presets = listOf(
        com.hmx.pdf.ui.components.MotionStyle.Normal to stringResource(R.string.motion_preset_normal),
        com.hmx.pdf.ui.components.MotionStyle.Performance to stringResource(R.string.motion_preset_performance),
        com.hmx.pdf.ui.components.MotionStyle.Bouncy to stringResource(R.string.motion_preset_bouncy),
        com.hmx.pdf.ui.components.MotionStyle.SuperSpringy to stringResource(R.string.motion_preset_super)
    )
    SettingsSection(backdrop, uiSensor, Modifier, gap = 10.dp) {
        BasicText(stringResource(R.string.glass_motion), style = TextStyle(ink, 17.sp, FontWeight.SemiBold))
        BasicText(stringResource(R.string.glass_motion_desc), style = TextStyle(sub, 13.sp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { (m, label) ->
                GlassChoiceChip(label = label, selected = motion == m, onClick = { set(m) }, backdrop = backdrop, accent = LiquidGlassColors.Purple)
            }
            if (presets.none { it.first == motion }) {
                GlassChoiceChip(label = stringResource(R.string.glass_preset_custom), selected = true, onClick = {}, backdrop = backdrop, accent = LiquidGlassColors.Purple)
            }
        }
        // Press it to feel the current physics.
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
            LiquidButton(onClick = {}, backdrop = backdrop, tint = LiquidGlassColors.Purple) {
                BasicText(
                    stringResource(R.string.motion_try),
                    style = TextStyle(Color.White, 15.sp, FontWeight.SemiBold),
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }
        }
    }
    SettingsSection(backdrop, uiSensor, Modifier, gap = 6.dp) {
        @Composable
        fun knob(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(label, style = TextStyle(ink, 14.sp, FontWeight.Medium))
                BasicText("%.2f".format(value), style = TextStyle(sub, 13.sp))
            }
            LiquidSlider(
                value = { value },
                onValueChange = onChange,
                valueRange = range,
                visibilityThreshold = 0.005f,
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth()
            )
        }
        knob(stringResource(R.string.motion_bounce), motion.bounce, 0f..1f) { set(motion.copy(bounce = it)) }
        knob(stringResource(R.string.motion_speed), motion.speed, 0.5f..2f) { set(motion.copy(speed = it)) }
        knob(stringResource(R.string.motion_press), motion.press, 0f..2.5f) { set(motion.copy(press = it)) }
        knob(stringResource(R.string.motion_wobble), motion.wobble, 0f..3f) { set(motion.copy(wobble = it)) }
        knob(stringResource(R.string.motion_stretch), motion.stretch, 0f..2.5f) { set(motion.copy(stretch = it)) }
        knob(stringResource(R.string.motion_bloom), motion.bloom, 0f..2.5f) { set(motion.copy(bloom = it)) }
        Spacer(Modifier.height(8.dp))
        ToolPrimaryButton(
            text = stringResource(R.string.motion_reset),
            onClick = { set(com.hmx.pdf.ui.components.MotionStyle.Default) },
            backdrop = backdrop,
            accent = LiquidGlassColors.Purple,
            icon = Icons.Rounded.Refresh,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
