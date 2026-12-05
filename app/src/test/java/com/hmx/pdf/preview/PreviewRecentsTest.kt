package com.hmx.pdf.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the bridge from a successful Quick Preview to the existing Recents row. Android
 * storage itself is exercised by the app's compile/lint gates and device checks; the mapping,
 * display-name normalization and MIME fallback are pure.
 */
class PreviewRecentsTest {

    private fun request(uri: String, mime: String? = null) = PreviewRequest(
        uri = uri,
        mimeType = mime,
        nameHint = null,
        sourceAction = "android.intent.action.VIEW"
    )

    private fun ready(
        name: String,
        mime: String? = null,
        sizeBytes: Long = 1234L,
        pageCount: Int? = 3
    ) = PreviewState.Ready(
        name = name,
        sizeBytes = sizeBytes,
        kind = PreviewKindResolver.kindOf(name, mime),
        mimeType = mime,
        pageCount = pageCount
    )

    @Test fun pdfPreviewBecomesAnOrdinaryRecentEntry() {
        val entry = quickPreviewRecent(
            request("content://com.example.documents/document/42", "application/pdf"),
            ready("report.pdf", "application/pdf", pageCount = 12),
            timestamp = 900L
        )
        assertEquals("report.pdf", entry.name)
        assertEquals("content://com.example.documents/document/42", entry.uriString)
        assertEquals(900L, entry.timestamp)
        assertEquals(12, entry.pageCount)
        assertEquals(1234L, entry.sizeBytes)
        assertEquals("application/pdf", entry.mimeType)
    }

    @Test fun extensionlessProviderNameGainsTheResolvedSuffix() {
        assertEquals(
            "Quarterly report.docx",
            quickPreviewRecentName(
                "Quarterly report",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            )
        )
        assertEquals(
            "Budget.xlsx",
            quickPreviewRecentName(
                "Budget",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            )
        )
        assertEquals(
            "Deck.pptx",
            quickPreviewRecentName(
                "Deck",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            )
        )
        assertEquals("scan.png", quickPreviewRecentName("scan", "image/png"))
        assertEquals("notes.txt", quickPreviewRecentName("notes", "text/plain"))
    }

    @Test fun existingKnownExtensionIsKeptVerbatim() {
        assertEquals("report.pdf", quickPreviewRecentName("report.pdf", "application/pdf"))
        assertEquals("photo.jpeg", quickPreviewRecentName("photo.jpeg", "image/jpeg"))
        // Legacy/Office formats recognised by the preview resolver are not rewritten to .docx.
        assertEquals(
            "macro.docm",
            quickPreviewRecentName(
                "macro.docm",
                "application/vnd.ms-word.document.macroEnabled.12"
            )
        )
    }

    @Test fun unknownSuffixIsCompletedFromTheType() {
        assertEquals("report.final.pdf", quickPreviewRecentName("report.final", "application/pdf"))
        assertEquals("photo.2024.png", quickPreviewRecentName("photo.2024", "image/png"))
    }

    @Test fun genericTypeFallsBackToTheName() {
        val entry = quickPreviewRecent(
            request("content://provider/1"),
            ready("notes.txt", "application/octet-stream"),
            timestamp = 1L
        )
        assertEquals("notes.txt", entry.name)
        assertEquals("text/plain", entry.mimeType)
    }

    @Test fun documentWithoutAnyHintIsStillRecorded() {
        val entry = quickPreviewRecent(
            request("content://provider/opaque"),
            ready("document", null, sizeBytes = -1L, pageCount = null),
            timestamp = 2L
        )
        assertEquals("document", entry.name)
        assertEquals(-1, entry.pageCount)
        assertEquals(-1L, entry.sizeBytes)
        assertNull(entry.mimeType)
    }
}
