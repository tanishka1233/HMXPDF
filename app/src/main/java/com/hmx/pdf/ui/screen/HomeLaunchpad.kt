package com.hmx.pdf.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.DocumentScanner
import com.hmx.pdf.ui.components.AccentIconTile
import com.hmx.pdf.ui.components.ToolPrimaryButton
import com.hmx.pdf.ui.theme.ToolAccents
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.liquidGlassPanel
import com.hmx.pdf.ui.theme.BrandFontFamily
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.hmx.pdf.ui.theme.LocalIsDarkMode
import com.kyant.backdrop.backdrops.LayerBackdrop

/**
 * Home when "Remember recent files" is off. There is no list to anchor the screen, so instead of a
 * lone card stranded at the top it becomes a launchpad: one glass card, optically centred between
 * the header and the tab bar, with the two actions full-width and a "works with" strip of the
 * formats Open accepts, so the space reads as designed rather than left over.
 *
 * Centred when it fits; when it doesn't (small phone, large font) it simply scrolls.
 */
@Composable
internal fun HomeLaunchpad(
    contentPadding: PaddingValues,
    backdrop: LayerBackdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    entrance: Transition<Boolean>,
    onOpen: () -> Unit,
    onScan: () -> Unit
) {
    val isDark = LocalIsDarkMode.current
    val text = LiquidGlassColors.text(isDark)
    val sub = LiquidGlassColors.secondary(isDark)
    // The mark lands with a small pop once the card has faded in. Flat content (not glass), so it
    // is free to scale.
    val markScale by entrance.animateFloat(
        transitionSpec = { spring(dampingRatio = 0.55f, stiffness = 380f) },
        label = "launchpadMark"
    ) { if (it) 1f else 0.72f }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val top = contentPadding.calculateTopPadding()
        val bottom = contentPadding.calculateBottomPadding() + TabBarClearance
        val visibleHeight = (maxHeight - top - bottom).coerceAtLeast(0.dp)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = top, bottom = bottom)
                .heightIn(min = visibleHeight),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .then(entrance.glassFade(1))
                    .liquidGlassPanel(backdrop, uiSensor, withShadow = false)
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.graphicsLayer { scaleX = markScale; scaleY = markScale }) {
                    AccentIconTile(Icons.Rounded.Description, ToolAccents.Open, size = 72, iconSize = 38)
                }
                Spacer(Modifier.height(16.dp))
                OnDeviceBadge()
                Spacer(Modifier.height(14.dp))
                BasicText(
                    stringResource(R.string.home_tagline),
                    style = TextStyle(
                        color = text,
                        fontSize = 25.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = BrandFontFamily,
                        textAlign = TextAlign.Center
                    )
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    stringResource(R.string.home_subtitle),
                    style = TextStyle(sub, 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center),
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(26.dp))
                ToolPrimaryButton(
                    text = stringResource(R.string.home_open_pdf),
                    onClick = onOpen,
                    backdrop = backdrop,
                    accent = ToolAccents.Open,
                    icon = Icons.Rounded.FileOpen,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                ToolPrimaryButton(
                    text = stringResource(R.string.home_scan),
                    onClick = onScan,
                    backdrop = backdrop,
                    accent = ToolAccents.Scan,
                    icon = Icons.Rounded.DocumentScanner,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(26.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(if (isDark) Color.White.copy(0.10f) else Color.Black.copy(0.07f))
                )
                Spacer(Modifier.height(16.dp))
                BasicText(
                    stringResource(R.string.home_works_with).uppercase(),
                    style = TextStyle(sub, 11.sp, FontWeight.SemiBold, letterSpacing = 0.8.sp)
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FormatMark(R.drawable.ic_format_pdf, "PDF", sub)
                    FormatMark(R.drawable.ic_format_word, "DOC", sub)
                    FormatMark(R.drawable.ic_format_excel, "XLS", sub)
                    FormatMark(R.drawable.ic_format_ppt, "PPT", sub)
                    FormatMark(R.drawable.ic_format_image, "IMG", sub)
                }
            }
        }
    }
}

@Composable
private fun FormatMark(@androidx.annotation.DrawableRes icon: Int, label: String, labelColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Image(painterResource(icon), contentDescription = label, modifier = Modifier.size(30.dp))
        BasicText(label, style = TextStyle(labelColor, 10.sp, FontWeight.Bold, letterSpacing = 0.4.sp))
    }
}
