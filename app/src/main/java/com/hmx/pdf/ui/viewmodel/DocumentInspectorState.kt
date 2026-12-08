package com.hmx.pdf.ui.viewmodel

import android.net.Uri
import com.kyant.pdfcore.accessibility.PdfAccessibilityReport
import com.kyant.pdfcore.signature.PdfSignatureReport

/**
 * State for the document inspector (signatures, accessibility, redaction). Kept out of
 * [PdfViewerUiState] so the page-rendering state stays untouched and cheap to copy.
 */
data class DocumentInspectorState(
    val visible: Boolean = false,
    val busy: Boolean = false,
    val signatures: PdfSignatureReport? = null,
    val accessibility: PdfAccessibilityReport? = null,
    val redactionQuery: String = "",
    val redactionMatches: List<FindMatch> = emptyList(),
    val selectedRedaction: Set<Int> = emptySet(),
    val searching: Boolean = false,
    val redacting: Boolean = false,
    val outputUri: Uri? = null,
    val outputLabel: String? = null,
    val message: String? = null,
    val error: String? = null
)
