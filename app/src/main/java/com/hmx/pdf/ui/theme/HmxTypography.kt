package com.hmx.pdf.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.hmx.pdf.R

/**
 * HMXPDF's display face, used for the Home wordmark and the app-lock brand line.
 *
 * Phase 5: one shared token instead of two private copies (`SourGummyFontFamily` in HomeScreen and
 * `LockBrandFont` in AppLockGate). Same resources, same weights, same rendered output.
 */
internal val BrandFontFamily = FontFamily(
    Font(R.font.sour_gummy_regular, FontWeight.Normal),
    Font(R.font.sour_gummy_bold, FontWeight.Bold)
)
