package com.hmx.pdf.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.utils.DocKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun InfoRow(
    label: String,
    value: String,
    textColor: Color,
    secondaryColor: Color,
    maxLines: Int = 1
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BasicText(label.uppercase(), style = TextStyle(secondaryColor, 10.sp, FontWeight.Bold, letterSpacing = 0.8.sp))
        BasicText(
            value,
            style = TextStyle(textColor, 13.sp, FontWeight.Medium),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun formatTimestamp(ts: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - ts
    return when {
        diff < 60_000 -> stringResource(R.string.recents_just_now)
        diff < 3_600_000 -> stringResource(R.string.recents_minutes_ago, diff / 60_000)
        diff < 86_400_000 -> stringResource(R.string.recents_hours_ago, diff / 3_600_000)
        diff < 172_800_000 -> stringResource(R.string.recents_yesterday)
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(ts))
    }
}

@Composable
internal fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> stringResource(R.string.recents_size_bytes, bytes)
    bytes < 1024 * 1024 -> stringResource(R.string.recents_size_kb, bytes / 1024)
    else -> stringResource(R.string.recents_size_mb, bytes / (1024.0 * 1024.0))
}

/** Icon, accent colour, and short badge for a document kind (used by the recents rows). */
internal fun kindVisual(kind: DocKind): Triple<ImageVector, Color, String> = when (kind) {
    DocKind.Pdf   -> Triple(Icons.Rounded.PictureAsPdf, Color(0xFFE53935), "PDF")
    DocKind.Word  -> Triple(Icons.Rounded.Description,  Color(0xFF2B77E5), "DOC")
    DocKind.Excel -> Triple(Icons.Rounded.GridOn,       Color(0xFF1E8E5A), "XLS")
    DocKind.Ppt   -> Triple(Icons.Rounded.Slideshow,    Color(0xFFE8722B), "PPT")
    DocKind.Image -> Triple(Icons.Rounded.Image,        Color(0xFF8E5AF2), "IMG")
    DocKind.Other -> Triple(Icons.Rounded.Description,  Color(0xFF8E8E93), "FILE")
}
