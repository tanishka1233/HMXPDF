package com.hmx.pdf.ui.screen

import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Lock
import com.hmx.pdf.ui.components.AccentIconTile
import com.hmx.pdf.ui.components.ToolPrimaryButton
import com.hmx.pdf.ui.theme.ToolAccents
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * The welcome card above recents: mark, on-device badge, tagline, and the two vivid primary
 * actions, each in its own screen accent (Open = blue, Scan = green).
 */
@Composable
internal fun HomeHeroCard(
    backdrop: LayerBackdrop,
    uiSensor: com.hmx.pdf.ui.utils.UISensor,
    onOpen: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalIsDarkMode.current
    Column(
        modifier
            .fillMaxWidth()
            .liquidGlassPanel(backdrop, uiSensor, withShadow = false)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AccentIconTile(Icons.Rounded.Description, ToolAccents.Open, size = 52, iconSize = 28)
        Spacer(Modifier.height(10.dp))
        OnDeviceBadge()
        Spacer(Modifier.height(10.dp))
        BasicText(
            stringResource(R.string.home_tagline),
            style = TextStyle(
                color = LiquidGlassColors.text(isDark),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = BrandFontFamily,
                textAlign = TextAlign.Center
            )
        )
        Spacer(Modifier.height(6.dp))
        BasicText(
            stringResource(R.string.home_subtitle),
            style = TextStyle(LiquidGlassColors.secondary(isDark), 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToolPrimaryButton(
                text = stringResource(R.string.home_open_pdf),
                onClick = onOpen,
                backdrop = backdrop,
                accent = ToolAccents.Open,
                icon = Icons.Rounded.FileOpen,
                modifier = Modifier.weight(1f)
            )
            ToolPrimaryButton(
                text = stringResource(R.string.home_scan),
                onClick = onScan,
                backdrop = backdrop,
                accent = ToolAccents.Scan,
                icon = Icons.Rounded.DocumentScanner,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun OnDeviceBadge() {
    val isDark = LocalIsDarkMode.current
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(ToolAccents.Open.copy(alpha = if (isDark) 0.20f else 0.12f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(Icons.Rounded.Lock, null, Modifier.size(11.dp), ToolAccents.Open)
        BasicText(
            stringResource(R.string.home_on_device),
            style = TextStyle(ToolAccents.Open, 10.sp, FontWeight.Bold, letterSpacing = 0.6.sp)
        )
    }
}
