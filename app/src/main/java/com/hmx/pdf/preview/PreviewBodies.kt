package com.hmx.pdf.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
@Composable
internal fun LoadingBody(sub: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CircularProgressIndicator(Modifier.size(30.dp), color = LiquidGlassColors.Blue, strokeWidth = 3.dp)
        BasicText(stringResource(R.string.quick_preview_loading), style = TextStyle(sub, 13.sp, FontWeight.Medium))
    }
}

@Composable
internal fun TextBody(text: String, truncated: Boolean, isDark: Boolean, ink: Color, sub: Color) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxSize().clip(shape).background(if (isDark) Color(0xFF0E0E10) else Color.White)
            .border(1.dp, Color.Black.copy(if (isDark) 0f else 0.08f), shape)
            .verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        BasicText(text, style = TextStyle(color = ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace))
        if (truncated) {
            Spacer(Modifier.height(14.dp))
            BasicText(stringResource(R.string.quick_preview_text_truncated), style = TextStyle(sub, 11.sp, FontWeight.Medium))
        }
    }
}

@Composable
internal fun ProblemBody(kind: PreviewFailureKind, ink: Color, sub: Color) {
    val icon = when (kind) {
        PreviewFailureKind.PASSWORD -> Icons.Rounded.Lock
        PreviewFailureKind.ACCESS -> Icons.Rounded.FolderOff
        PreviewFailureKind.TOO_LARGE -> Icons.Rounded.Memory
        PreviewFailureKind.UNSUPPORTED -> Icons.Rounded.VisibilityOff
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER -> Icons.Rounded.ErrorOutline
    }
    val title = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_title)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_title)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_title)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_title)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_title)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_title)
    }
    val body = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_body)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_body)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_body)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_body)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_body)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_body)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = sub, modifier = Modifier.size(38.dp))
        BasicText(title, style = TextStyle(ink, 16.sp, FontWeight.SemiBold, textAlign = TextAlign.Center))
        BasicText(body, style = TextStyle(sub, 13.sp, textAlign = TextAlign.Center))
    }
}
