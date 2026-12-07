package com.hmx.pdf.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
@Composable
internal fun TypeGlyph(icon: ImageVector, color: Color, isDark: Boolean) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = if (isDark) 0.22f else 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
    }
}

internal data class Glyph(val icon: ImageVector, val color: Color)

internal fun glyphFor(state: PreviewState): Glyph = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> Glyph(Icons.Rounded.PictureAsPdf, LiquidGlassColors.Red)
        PreviewKind.IMAGE -> Glyph(Icons.Rounded.Photo, LiquidGlassColors.Purple)
        PreviewKind.TEXT -> Glyph(Icons.Rounded.TextSnippet, LiquidGlassColors.Teal)
        PreviewKind.OFFICE -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
        PreviewKind.UNSUPPORTED -> Glyph(Icons.Rounded.InsertDriveFile, LiquidGlassColors.Orange)
    }
    is PreviewState.Problem -> when (state.kind) {
        PreviewFailureKind.PASSWORD -> Glyph(Icons.Rounded.Lock, LiquidGlassColors.Orange)
        PreviewFailureKind.ACCESS -> Glyph(Icons.Rounded.FolderOff, LiquidGlassColors.Orange)
        PreviewFailureKind.TOO_LARGE -> Glyph(Icons.Rounded.Memory, LiquidGlassColors.Purple)
        PreviewFailureKind.UNSUPPORTED -> Glyph(Icons.Rounded.VisibilityOff, LiquidGlassColors.Orange)
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER -> Glyph(Icons.Rounded.ErrorOutline, LiquidGlassColors.Red)
    }
    is PreviewState.Loading -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
}

@Composable
internal fun typeLabelFor(state: PreviewState): String = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> stringResource(R.string.quick_preview_type_pdf)
        PreviewKind.IMAGE -> stringResource(R.string.quick_preview_type_image)
        PreviewKind.TEXT -> stringResource(R.string.quick_preview_type_text)
        PreviewKind.OFFICE, PreviewKind.UNSUPPORTED -> stringResource(R.string.quick_preview_type_document)
    }
    is PreviewState.Problem -> stringResource(R.string.quick_preview_type_document)
    is PreviewState.Loading -> stringResource(R.string.quick_preview_loading)
}

@Composable
internal fun metaLine(state: PreviewState, typeLabel: String, sizeLabel: String?): String {
    val parts = ArrayList<String>(3)
    parts += typeLabel
    if (state is PreviewState.Ready) {
        state.pageCount?.takeIf { it > 0 }?.let { parts += stringResource(R.string.quick_preview_pages, it) }
        if (state.kind == PreviewKind.IMAGE && state.imageWidth > 0 && state.imageHeight > 0) parts += "${state.imageWidth} × ${state.imageHeight}"
    }
    parts += sizeLabel ?: stringResource(R.string.quick_preview_size_unknown)
    return parts.joinToString(" • ")
}

/** A downsampled bitmap read for adaptive tint; tiny and bounded even for a maximum-size image. */
internal object BitmapLuminance {
    fun sample(bitmap: android.graphics.Bitmap): Float = runCatching {
        val w = 12
        val h = 16
        val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()
        PreviewGlassTint.luminanceOf(pixels)
    }.getOrDefault(0.5f)

    /**
     * Samples the pixels actually visible beneath the fixed header/footer after the current zoom
     * and pan. Points outside the fitted page use the page's paper fallback, matching what the
     * backdrop layer really contains there. A tiny grid is enough for the ink/wash decision.
     */
    fun sampleUnderBands(
        bitmap: android.graphics.Bitmap,
        transform: PageTransform,
        viewportWidth: Float,
        viewportHeight: Float,
        fittedWidth: Float,
        fittedHeight: Float,
        headerHeight: Float,
        footerHeight: Float,
        fallback: Float
    ): Float = runCatching {
        val pixels = IntArray(40)
        val cx = viewportWidth / 2f
        val cy = viewportHeight / 2f
        var index = 0
        for (row in 0 until 2) {
            val top = if (row == 0) 0f else viewportHeight - footerHeight
            val bandHeight = if (row == 0) headerHeight else footerHeight
            for (yStep in 0 until 4) {
                for (xStep in 0 until 5) {
                    val x = viewportWidth * (xStep + 0.5f) / 5f
                    val y = top + bandHeight * (yStep + 0.5f) / 4f
                    val contentX = (x - cx - transform.offsetX) / transform.scale + fittedWidth / 2f
                    val contentY = (y - cy - transform.offsetY) / transform.scale + fittedHeight / 2f
                    val inside = contentX >= 0f && contentX < fittedWidth &&
                        contentY >= 0f && contentY < fittedHeight
                    pixels[index++] = if (inside) {
                        val bx = (contentX / fittedWidth * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                        val by = (contentY / fittedHeight * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                        bitmap.getPixel(bx, by)
                    } else {
                        val channel = (fallback * 255f).toInt().coerceIn(0, 255)
                        (0xFF shl 24) or (channel shl 16) or (channel shl 8) or channel
                    }
                }
            }
        }
        PreviewGlassTint.luminanceOf(pixels)
    }.getOrDefault(fallback)
}
