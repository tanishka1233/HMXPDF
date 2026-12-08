package com.hmx.pdf.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The open contract's pure-JVM tests. They pin the one precedence policy every caller now shares:
 * a concrete extension wins, MIME fills only genuine gaps, generic metadata is ignored, and known
 * archive/binary extensions are rejected instead of being guessed into a viewer.
 */
class DocumentResolverTest {

    private fun resolve(name: String?, mime: String? = null): ResolvedDocument =
        DocumentResolver.resolve(
            DocumentOpenRequest(
                uri = "content://provider/document/1",
                mimeType = mime,
                nameHint = name
            )
        )

    @Test
    fun everySupportedFamilyResolvesAndAgreementHasNoConflict() {
        val pdf = resolve("report.pdf", "application/pdf")
        assertEquals(DocumentFormat.PDF, pdf.format)
        assertNull(pdf.conflict)
        assertEquals(DocumentFormat.DOCX, resolve("report.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document").format)
        assertEquals(DocumentFormat.DOC, resolve("legacy.doc", "application/msword").format)
        assertEquals(DocumentFormat.ODT, resolve("paper.odt", "application/vnd.oasis.opendocument.text").format)
        assertEquals(DocumentFormat.RTF, resolve("notes.rtf", "application/rtf").format)
        assertEquals(DocumentFormat.XLSX, resolve("book.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").format)
        assertEquals(DocumentFormat.XLS, resolve("legacy.xls", "application/vnd.ms-excel").format)
        assertEquals(DocumentFormat.PPTX, resolve("deck.pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation").format)
        assertEquals(DocumentFormat.PPT, resolve("legacy.ppt", "application/vnd.ms-powerpoint").format)
        assertEquals(DocumentFormat.IMAGE, resolve("photo.jpg", "image/jpeg").format)
        assertEquals(DocumentFormat.TEXT, resolve("notes.txt", "text/plain").format)
    }

    @Test
    fun aConcreteExtensionWinsAndTheConflictIsExposed() {
        val image = resolve("scan.jpg", "application/pdf")
        assertEquals(DocumentFormat.IMAGE, image.format)
        assertEquals(DocumentBasis.EXTENSION, image.basis)
        assertEquals(DocumentStatus.SUPPORTED, image.status)
        assertEquals(
            DocumentConflict(DocumentFormat.IMAGE, DocumentFormat.PDF),
            image.conflict
        )
        assertEquals("image/jpeg", image.mimeType)

        val docx = resolve("report.docx", "application/pdf")
        assertEquals(DocumentFormat.DOCX, docx.format)
        assertEquals(DocumentRoute.DOCX_EDITOR, docx.route)
        assertEquals(
            DocumentConflict(DocumentFormat.DOCX, DocumentFormat.PDF),
            docx.conflict
        )
        assertEquals(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            docx.mimeType
        )

        val pdf = resolve("report.pdf", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        assertEquals(DocumentFormat.PDF, pdf.format)
        assertEquals(DocumentRoute.PDF_VIEWER, pdf.route)
        assertEquals("application/pdf", pdf.mimeType)
    }

    @Test
    fun anOpaqueUriFallsBackToTheSenderMime() {
        val resolved = resolve(null, "application/pdf")
        assertEquals(DocumentFormat.PDF, resolved.format)
        assertEquals(DocumentBasis.MIME, resolved.basis)
        assertEquals(DocumentStatus.SUPPORTED, resolved.status)
        assertNull(resolved.conflict)
    }

    @Test
    fun aMissingOrGenericMimeNeverOverridesTheExtension() {
        assertEquals(DocumentFormat.PDF, resolve("report.pdf", null).format)
        assertEquals(DocumentFormat.XLSX, resolve("budget.xlsx", "application/octet-stream").format)
        assertEquals(DocumentFormat.DOCX, resolve("report.docx", "*/*").format)
        assertEquals(DocumentFormat.IMAGE, resolve("photo.png", "BINARY/OCTET-STREAM").format)
        assertNull(DocumentResolver.normalizeMimeType("application/octet-stream; charset=binary"))
    }

    @Test
    fun mimeParametersAndCaseAreNormalised() {
        assertEquals(
            "application/pdf",
            DocumentResolver.normalizeMimeType(" Application/PDF ; charset=binary ")
        )
        assertEquals("image/png", DocumentResolver.normalizeMimeType("image/png"))
        assertNull(DocumentResolver.normalizeMimeType("  "))
        assertEquals(DocumentFormat.PDF, resolve("x", "APPLICATION/PDF").format)
    }

    @Test
    fun anUnknownExtensionWithASpecificMimeUsesTheMime() {
        val resolved = resolve("blob.dat", "image/png")
        assertEquals(DocumentFormat.IMAGE, resolved.format)
        assertEquals(DocumentBasis.MIME, resolved.basis)
        assertEquals(DocumentRoute.IMAGE_EDITOR, resolved.route)
        assertEquals("image/png", resolved.mimeType)
    }

    @Test
    fun missingOrUnknownMetadataIsHonestlyUnknown() {
        val missing = resolve("blob.dat", null)
        assertNull(missing.format)
        assertEquals(DocumentStatus.UNKNOWN, missing.status)
        assertEquals(DocumentBasis.NONE, missing.basis)
        assertNull(missing.route)

        val unknown = resolve("blob.dat", "application/x-made-up")
        assertNull(unknown.format)
        assertEquals(DocumentStatus.UNKNOWN, unknown.status)
        // No format was chosen, so the sender's own description is preserved rather than invented.
        assertEquals("application/x-made-up", unknown.mimeType)
    }

    @Test
    fun knownBinariesCannotBeTurnedIntoDocumentsByAMislabelledMime() {
        val zip = resolve("archive.zip", "text/plain")
        assertNull(zip.format)
        assertEquals(DocumentStatus.UNSUPPORTED, zip.status)
        assertEquals(DocumentBasis.NONE, zip.basis)
        assertEquals(DocumentConflict(null, DocumentFormat.TEXT), zip.conflict)
        assertNull(zip.mimeType)

        val apk = resolve("app.apk", "application/pdf")
        assertNull(apk.format)
        assertEquals(DocumentStatus.UNSUPPORTED, apk.status)
        assertEquals(DocumentConflict(null, DocumentFormat.PDF), apk.conflict)

        val epub = resolve("book.epub", "application/epub+zip")
        assertNull(epub.format)
        assertEquals(DocumentStatus.UNSUPPORTED, epub.status)
    }

    @Test
    fun aKnownUnsupportedMimeIsRejectedWhenTheNameSaysNothing() {
        val resolved = resolve("blob.dat", "application/zip")
        assertNull(resolved.format)
        assertEquals(DocumentStatus.UNSUPPORTED, resolved.status)
    }

    @Test
    fun recognisedOfficeVariantsKeepAnHonestRoute() {
        val docm = resolve("macro.docm", null)
        assertEquals(DocumentFormat.WORD_OTHER, docm.format)
        assertEquals(DocKind.Other, docm.docKind)
        assertEquals(DocumentRoute.PDF_VIEWER, docm.route)

        val ods = resolve("budget.ods", null)
        assertEquals(DocumentFormat.EXCEL_OTHER, ods.format)
        assertEquals(DocumentRoute.PDF_VIEWER, ods.route)

        val odp = resolve("talk.odp", null)
        assertEquals(DocumentFormat.PRESENTATION_OTHER, odp.format)
        assertEquals(DocumentRoute.PDF_VIEWER, odp.route)

        val odg = resolve("drawing.odg", null)
        assertEquals(DocumentFormat.PRESENTATION_OTHER, odg.format)
        assertEquals(DocumentRoute.PDF_VIEWER, odg.route)
        assertEquals(
            DocumentFormat.PRESENTATION_OTHER,
            resolve("drawing.bin", "application/vnd.oasis.opendocument.graphics").format
        )
    }

    @Test
    fun viewerRoutesFollowTheResolvedFormat() {
        assertEquals(DocumentRoute.PDF_VIEWER, resolve("a.pdf").route)
        assertEquals(DocumentRoute.DOCX_EDITOR, resolve("a.docx").route)
        assertEquals(DocumentRoute.PDF_VIEWER, resolve("a.doc").route)
        assertEquals(DocumentRoute.SPREADSHEET_VIEWER, resolve("a.xlsx").route)
        assertEquals(DocumentRoute.SPREADSHEET_VIEWER, resolve("a.xls").route)
        assertEquals(DocumentRoute.IMAGE_EDITOR, resolve("a.jpg").route)
        assertEquals(DocumentRoute.PDF_VIEWER, resolve("a.txt").route)
        assertEquals(DocumentRoute.PDF_VIEWER, resolve("a.odt").route)
        assertEquals(DocumentRoute.PDF_VIEWER, resolve("a.rtf").route)
    }

    @Test
    fun aCaseInsensitiveAndSuffixedNameResolves() {
        assertEquals(DocumentFormat.XLSX, resolve("BUDGET.XLSX", null).format)
        assertEquals(DocumentFormat.PDF, resolve("Report.PDF", null).format)
        assertEquals("pdf", DocumentResolver.extensionOf("Report.PDF"))
        assertNull(DocumentResolver.extensionOf("no-extension"))
        assertNull(DocumentResolver.extensionOf("trailing."))
        assertNull(DocumentResolver.extensionOf(".hidden"))
    }

    @Test
    fun genericMimeWithoutANameIsNotGuessed() {
        val resolved = resolve(null, "application/octet-stream")
        assertNull(resolved.format)
        assertEquals(DocumentStatus.UNKNOWN, resolved.status)
        assertNull(resolved.mimeType)
    }

    @Test
    fun docKindMatchesTheResolvedFormatForUiFilters() {
        assertEquals(DocKind.Pdf, resolve("a.pdf").docKind)
        assertEquals(DocKind.Word, resolve("a.docx").docKind)
        assertEquals(DocKind.Excel, resolve("a.xlsx").docKind)
        assertEquals(DocKind.Ppt, resolve("a.pptx").docKind)
        assertEquals(DocKind.Image, resolve("a.gif").docKind)
        assertEquals(DocKind.Other, resolve("a.txt").docKind)
        assertEquals(DocKind.Other, resolve("archive.zip").docKind)
    }

    @Test
    fun existingDocKindHelpersDelegateToTheSamePolicy() {
        assertEquals(DocKind.Excel, docKindOf("budget.xlsx", "application/octet-stream"))
        assertEquals(DocKind.Word, docKindOf("report.docx", "application/octet-stream"))
        assertEquals(DocKind.Excel, docKindOf("content://provider/document/1234", "application/vnd.ms-excel"))
        assertEquals(DocKind.Image, docKindOf("content://provider/document/1234", "image/jpeg"))
        assertTrue(isDocxDocument("report.docx", "application/octet-stream"))
        assertTrue(
            isDocxDocument(
                "content://provider/document/1234",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            )
        )
    }
}
