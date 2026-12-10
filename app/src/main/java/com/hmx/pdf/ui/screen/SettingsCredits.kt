package com.hmx.pdf.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors

internal fun openExternalLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }
}

internal class Credit(val name: String, val author: String, val license: String, val url: String)

/**
 * Ordered roughly by how much of the app each one carries.
 *
 * Note what is *not* here: the .xlsx reader and the PowerPoint slide renderer are written in this
 * repo against the published OOXML layout, not borrowed. That was a size decision — the libraries
 * that read Office formats properly on Android (POI's OOXML half plus XmlBeans at ~17 MB, or
 * OpenDocument.core's 100 MB AAR) are far more than this app can carry for a viewer. POI appears
 * below only for the *legacy* binary .doc/.xls/.ppt formats, which are not XML and cannot be read
 * this way. Word layout is the one place a library won on merit: docx-preview delegates to the
 * browser engine the phone already has, so it costs ~48 KB rather than tens of megabytes.
 */
internal val OpenSourceCredits = listOf(
    Credit("AndroidLiquidGlass", "Kyant", "Apache License 2.0", "https://github.com/Kyant0/AndroidLiquidGlass"),
    Credit("PdfBox-Android", "Tom Roush", "Apache License 2.0 — PDF text, forms and annotation export", "https://github.com/TomRoush/PdfBox-Android"),
    Credit("Apache POI", "The Apache Software Foundation", "Apache License 2.0 — legacy .doc / .xls / .ppt reading", "https://poi.apache.org"),
    Credit("Carlito", "The Carlito Project Authors", "SIL Open Font License 1.1 — Calibri-metric font for spreadsheets", "https://github.com/googlefonts/carlito"),
    Credit("ML Kit Text Recognition", "Google", "Apache License 2.0 — bundled on-device OCR, no network", "https://developers.google.com/ml-kit/vision/text-recognition"),
    Credit("Tesseract4Android", "Adaptech s.r.o.", "Apache License 2.0 — offline OCR fallback", "https://github.com/adaptech-cz/Tesseract4Android"),
    Credit("Tesseract OCR", "Google / Tesseract contributors", "Apache License 2.0", "https://github.com/tesseract-ocr/tesseract"),
    Credit("Leptonica", "Dan Bloomberg", "BSD 2-Clause — image processing behind Tesseract", "https://github.com/DanBloomberg/leptonica"),
    Credit("docx-preview", "Volodymyr Baydalka", "Apache License 2.0 — Word document layout", "https://github.com/VolodymyrBaydalka/docxjs"),
    Credit("JSZip", "Stuart Knightley", "MIT License (used under MIT of its MIT/GPLv3 dual licence)", "https://github.com/Stuk/jszip"),
    Credit("Gander", "Arjun Maniyani", "MIT License — night reading (hue-keeping colours, photos left as printed) and Word page ideas", "https://github.com/mokshablr/gander"),
    Credit("ImageToolbox", "T8RIN (Malik Mukhametzyanov)", "Apache License 2.0 — image editor cropper, perspective crop and draw engine (adapted)", "https://github.com/T8RIN/ImageToolbox"),
    Credit("GPUImage for Android", "CyberAgent, Inc.", "Apache License 2.0 — image editor adjustments and filters", "https://github.com/cats-oss/android-gpuimage"),
    Credit("ML Kit Subject Segmentation", "Google", "Google APIs Terms — optional background removal via Play services", "https://developers.google.com/ml-kit/vision/subject-segmentation"),
    Credit("LibreOffice", "The Document Foundation", "Mozilla Public License 2.0 — optional Office engine (downloaded on request, not bundled)", "https://www.libreoffice.org/about-us/licenses/"),
    Credit("Pdf_Tools", "Karna14314", "PDF viewer zoom/pan reference", "https://github.com/Karna14314/Pdf_Tools")
)

@Composable
internal fun LicenseItem(name: String, author: String, license: String, url: String, labelColor: Color, subColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(name, style = TextStyle(labelColor, 14.sp, FontWeight.Medium))
            BasicText(stringResource(R.string.settings_license_author, author), style = TextStyle(subColor, 12.sp))
        }
        BasicText(license, style = TextStyle(subColor, 11.sp))
        val context = LocalContext.current
        BasicText(
            url,
            style = TextStyle(LiquidGlassColors.Blue, 11.sp),
            modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { openExternalLink(context, url) }
        )
    }
}
