package com.hmx.pdf.preview

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for everything Quick Preview decides before or without touching Android: intent
 * parsing, kind/MIME resolution, safe names, size formatting, drag thresholds, failure mapping,
 * bounded text peeking, temp cleanup and resource release. The Activity, ViewModel and Compose
 * card are compiled by the project's build/lint gates and exercised on device by
 * `QuickPreviewInstrumentationTest`; the test evidence is recorded in
 * docs/HMXPDF_QUICK_PREVIEW_TEST_REPORT.md.
 */
class PreviewContractTest {

    // ── Layered composition and page transform ───────────────────────────────

    @Test fun fixedChromeLeavesPositivePageViewport() {
        val cardHeight = 680f
        val density = 2f
        assertTrue(PreviewLayout.fitsInside(cardHeight, density))
        assertEquals(
            cardHeight - (PreviewLayout.HEADER_HEIGHT_DP + PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP) * density,
            PreviewLayout.safeViewportHeightPx(cardHeight, density), 0.001f
        )
    }

    @Test fun initialPreviewUsesAtLeastEightyPercentOfAvailableHeight() {
        assertTrue(PreviewLayout.CARD_HEIGHT_FRACTION >= 0.80f)
        assertTrue(PreviewLayout.CARD_HEIGHT_FRACTION <= 1f)
        assertEquals(0.90f, PreviewLayout.CARD_HEIGHT_FRACTION, 0f)
    }

    @Test fun previewWidthIsSlightlyWiderButNeverEdgeToEdge() {
        assertEquals(0.96f, PreviewLayout.CARD_WIDTH_FRACTION, 0f)
        assertTrue(PreviewLayout.CARD_WIDTH_FRACTION > 0.94f)
        assertTrue(PreviewLayout.CARD_WIDTH_FRACTION < 1f)
        assertTrue(PreviewLayout.CARD_SIDE_MARGIN_DP > 0f)
        assertTrue(PreviewLayout.CARD_MAX_WIDTH_DP >= 640f)
        assertTrue(PreviewLayout.CARD_MAX_WIDTH_DP <= 720f)
    }

    @Test fun floatingOpenActionSitsInsideTheCardBelowTheHeader() {
        val width = 500f
        val height = 900f
        val density = 2f
        val header = PreviewLayout.headerBandPx(width, density)
        val top = PreviewLayout.floatingActionTopPx(height, density)
        val bottom = top + PreviewLayout.FLOATING_ACTION_HEIGHT_DP * density
        assertTrue(header[3] < top)
        assertEquals(width, header[2], 0f)
        assertTrue(bottom <= height)
        assertTrue(height - bottom >= PreviewLayout.FLOATING_ACTION_BOTTOM_GAP_DP * density)
    }

    @Test fun pinchZoomKeepsTheFocalPointAnchored() {
        val start = PageTransform()
        val zoomed = start.withScale(2f, 400f, 600f, 300f, 200f)
        // The content point beneath the fingers (100 px right, 100 px above centre) is fixed.
        val oldContentX = 200f + (300f - 200f) / start.scale
        val oldContentY = 300f + (200f - 300f) / start.scale
        val newFocusX = 200f + (oldContentX - 200f) * zoomed.scale + zoomed.offsetX
        val newFocusY = 300f + (oldContentY - 300f) * zoomed.scale + zoomed.offsetY
        assertEquals(300f, newFocusX, 0.001f)
        assertEquals(200f, newFocusY, 0.001f)
    }

    @Test fun panIsBoundedByFittedPageAspectRatio() {
        val page = PageTransform(scale = 3f, offsetX = 100_000f, offsetY = -100_000f)
            .bounded(viewportWidth = 400f, viewportHeight = 600f, pageWidth = 300f, pageHeight = 600f)
        assertEquals(250f, page.offsetX, 0f) // (300 * 3 - 400) / 2
        assertEquals(-600f, page.offsetY, 0f) // (600 * 3 - 600) / 2
    }

    @Test fun panningAtFitDoesNotCreateBlankSpace() {
        val page = PageTransform().pannedBy(200f, -120f, 400f, 600f)
        assertEquals(PageTransform(), page)
    }

    @Test fun oneFingerPanMovesBothAxesWhenZoomed() {
        val panned = PageTransform(scale = 2f)
            .pannedBy(40f, -60f, 400f, 600f, pageWidth = 300f, pageHeight = 500f)
        assertEquals(40f, panned.offsetX, 0f)
        assertEquals(-60f, panned.offsetY, 0f)
        // The same drag can be diagonal and still preserve the scale.
        assertEquals(2f, panned.scale, 0f)
    }

    @Test fun zoomedPageCanReachAllFourEdges() {
        val start = PageTransform(scale = 2f)
        val right = start.pannedBy(10_000f, 0f, 400f, 600f, 300f, 500f)
        val left = start.pannedBy(-10_000f, 0f, 400f, 600f, 300f, 500f)
        val bottom = start.pannedBy(0f, 10_000f, 400f, 600f, 300f, 500f)
        val top = start.pannedBy(0f, -10_000f, 400f, 600f, 300f, 500f)
        assertEquals(100f, right.offsetX, 0f)   // (300 * 2 - 400) / 2
        assertEquals(-100f, left.offsetX, 0f)
        assertEquals(200f, bottom.offsetY, 0f)  // (500 * 2 - 600) / 2
        assertEquals(-200f, top.offsetY, 0f)
        // No movement can push the page far enough to leave a blank viewport.
        assertTrue(right.offsetX <= 100f)
        assertTrue(top.offsetY >= -200f)
    }

    @Test fun portraitAndLandscapePagesBothPanVerticallyWhenEnlarged() {
        val viewportW = 400f
        val viewportH = 500f
        for ((contentW, contentH) in listOf(600 to 1200, 1600 to 900)) {
            val pageW = PageTransform.fittedWidth(viewportW, viewportH, contentW, contentH)
            val pageH = PageTransform.fittedHeight(viewportW, viewportH, contentW, contentH)
            val zoomed = PageTransform().withScale(3f, viewportW, viewportH, 200f, 250f, pageW, pageH)
            val pannedDown = zoomed.pannedBy(0f, 4_000f, viewportW, viewportH, pageW, pageH)
            val pannedUp = zoomed.pannedBy(0f, -4_000f, viewportW, viewportH, pageW, pageH)
            assertTrue(pannedDown.offsetY > zoomed.offsetY)
            assertTrue(pannedUp.offsetY < zoomed.offsetY)
        }
    }

    @Test fun zoomOutClampsToTheMinimumAndKeepsThePageCentred() {
        val zoomed = PageTransform().withScale(3f, 400f, 600f, 180f, 240f)
        val zoomedOut = zoomed.withScale(0.01f, 400f, 600f, 180f, 240f)
        assertEquals(PageTransform.MIN_SCALE, zoomedOut.scale, 0f)
        assertEquals(0f, zoomedOut.offsetX, 0f)
        assertEquals(0f, zoomedOut.offsetY, 0f)
        assertFalse(zoomedOut.isZoomed)
        assertTrue(zoomedOut.isZoomedOut)
        // Zooming back to fit always restores the exact centred page.
        assertEquals(PageTransform(), zoomedOut.withScale(1f, 400f, 600f, 180f, 240f))
    }

    @Test fun zoomOutActuallyShrinksTheLaidOutPage() {
        val half = PageTransform().withScale(0.5f, 400f, 600f, 200f, 300f)
        assertEquals(0.5f, half.scale, 0f)
        assertEquals(0.5f, half.layoutScale, 0f)
        assertEquals(0.5f, PreviewLayout.pageWidthFraction(half.scale), 0f)
        // Zoom-in keeps the existing full-width plane; the transform handles the enlargement.
        assertEquals(1f, PreviewLayout.pageWidthFraction(2.5f), 0f)
    }

    @Test fun panningWhileZoomedOutDoesNotCreateOffsets() {
        val panned = PageTransform(scale = 0.5f, offsetX = 12f, offsetY = -8f)
            .pannedBy(120f, -90f, 400f, 600f)
        assertEquals(0f, panned.offsetX, 0f)
        assertEquals(0f, panned.offsetY, 0f)
        assertEquals(0.5f, panned.scale, 0f)
    }

    @Test fun zoomingInFromZoomedOutStartsCentredWithoutAJump() {
        val zoomedOut = PageTransform().withScale(0.35f, 400f, 600f, 390f, 10f)
        val zoomedIn = zoomedOut.withScale(2f, 400f, 600f, 390f, 10f)
        assertEquals(2f, zoomedIn.scale, 0f)
        assertTrue(zoomedIn.isZoomed)
        assertTrue(zoomedIn.offsetX <= 200f)
        assertTrue(zoomedIn.offsetY <= 300f)
    }

    @Test fun doubleTapFromZoomedOutReturnsToFit() {
        val zoomedOut = PageTransform().withScale(0.5f, 400f, 600f, 200f, 300f)
        assertEquals(PageTransform(), zoomedOut.toggledAt(200f, 300f, 400f, 600f))
    }

    @Test fun doubleTapZoomsAtTappedPointAndSecondTapFits() {
        val zoomed = PageTransform().toggledAt(250f, 220f, 400f, 600f)
        assertEquals(PageTransform.DOUBLE_TAP_SCALE, zoomed.scale, 0f)
        assertTrue(zoomed.isZoomed)
        assertEquals(PageTransform(), zoomed.toggledAt(250f, 220f, 400f, 600f))
    }

    @Test fun fittedPagePreservesPortraitAndLandscapeAspectRatios() {
        val portraitW = PageTransform.fittedWidth(400f, 500f, 600, 1200)
        val portraitH = PageTransform.fittedHeight(400f, 500f, 600, 1200)
        assertEquals(0.5f, portraitW / portraitH, 0.001f)
        val landscapeW = PageTransform.fittedWidth(400f, 500f, 1600, 900)
        val landscapeH = PageTransform.fittedHeight(400f, 500f, 1600, 900)
        assertEquals(16f / 9f, landscapeW / landscapeH, 0.001f)
    }

    @Test fun zoomedPageOwnsDragInsteadOfCardDismissal() {
        assertFalse(PreviewGesture.dragMovesPage(PageTransform()))
        assertTrue(PreviewGesture.dragMovesPage(PageTransform(scale = 1.5f)))
        assertFalse(PreviewGesture.isHorizontal(4f, 30f, 1f))
        assertTrue(PreviewGesture.isHorizontal(30f, 4f, 1f))
        assertFalse(PreviewGesture.shouldDismiss(30f, 4f, 1f))
        assertTrue(PreviewGesture.shouldDismiss(2f, 30f, 1f))
    }

    @Test fun adaptiveGlassInkFollowsPageLuminanceWithHysteresis() {
        assertTrue(PreviewGlassTint.isLightBackdrop(0.9f))
        assertFalse(PreviewGlassTint.isLightBackdrop(0.1f, previous = true))
        assertTrue(PreviewGlassTint.isLightBackdrop(0.56f, previous = true))
        assertFalse(PreviewGlassTint.isLightBackdrop(0.56f, previous = false))
        assertTrue(PreviewGlassTint.isLightBackdrop(0.1f, previous = true, measured = false))
    }

    @Test fun bitmapLuminanceIgnoresTransparentPixels() {
        val pixels = intArrayOf(0x00FFFFFF, 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        assertEquals(0.5f, PreviewGlassTint.luminanceOf(pixels), 0.001f)
    }

    @Test fun oneMenuAnchorIsKeptInsideRightEdge() {
        val (x, y) = PreviewMenuAnchor.topLeftPx(cardWidthPx = 500f, headerTopPx = 18f, density = 2f)
        assertTrue(x >= 0f)
        assertTrue(x + PreviewLayout.MENU_WIDTH_DP * 2f <= 500f)
        assertTrue(y > 0f)
    }

    @Test fun defaultQuickPreviewPreferenceRemainsEnabled() {
        assertTrue(PreviewSetting.enabledOrDefault(null))
        assertFalse(PreviewSetting.enabledOrDefault(false))
    }

    // ── Intent parsing ────────────────────────────────────────────────────────

    @Test fun viewContentUriIsAcceptedVerbatim() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.VIEW",
            data = "content://com.example.provider/document/42",
            stream = null,
            streams = null,
            mimeType = "application/pdf"
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("content://com.example.provider/document/42", request.uri)
        assertEquals("application/pdf", request.mimeType)
        assertNull(request.nameHint)
        assertEquals(1, request.itemCount)
    }

    @Test fun fileUriProvidesADecodedNameHint() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.VIEW",
            data = "file:///storage/emulated/0/Download/My%20Report.pdf",
            stream = null,
            streams = null,
            mimeType = null
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("My Report.pdf", request.nameHint)
    }

    @Test fun sendUsesTheStreamExtra() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND",
            data = null,
            stream = "content://share/123",
            streams = null,
            mimeType = "application/pdf"
        )
        assertEquals("content://share/123", (result as PreviewIntentResult.Accepted).request.uri)
    }

    @Test fun sendFallsBackToDataWhenTheCallerPutItThere() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND",
            data = "content://share/legacy",
            stream = null,
            streams = null,
            mimeType = null
        )
        assertEquals("content://share/legacy", (result as PreviewIntentResult.Accepted).request.uri)
    }

    @Test fun sendMultipleTakesTheFirstStreamAndCountsThem() {
        val result = PreviewIntentParser.parse(
            action = "android.intent.action.SEND_MULTIPLE",
            data = null,
            stream = null,
            streams = listOf("content://share/1", "", "content://share/2"),
            mimeType = "image/png"
        )
        val request = (result as PreviewIntentResult.Accepted).request
        assertEquals("content://share/1", request.uri)
        assertEquals(2, request.itemCount)
    }

    @Test fun missingBlankAndForeignSchemesAreRejected() {
        assertEquals(
            PreviewRejection.NO_URI,
            (PreviewIntentParser.parse("android.intent.action.VIEW", null, null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.EMPTY_URI,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "   ", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.UNSUPPORTED_SCHEME,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "https://example.com/a.pdf", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
        assertEquals(
            PreviewRejection.UNSUPPORTED_SCHEME,
            (PreviewIntentParser.parse("android.intent.action.VIEW", "javascript:alert(1)", null, null, null)
                as PreviewIntentResult.Rejected).reason
        )
    }

    @Test fun genericMimeIsDropped() {
        val request = (PreviewIntentParser.parse(
            "android.intent.action.VIEW",
            "content://x/1",
            null,
            null,
            "*/*"
        ) as PreviewIntentResult.Accepted).request
        assertNull(request.mimeType)
    }

    @Test fun schemeParsingRejectsMalformedPrefixes() {
        assertEquals("content", PreviewUri.schemeOf("content://a/b"))
        assertEquals("file", PreviewUri.schemeOf("file:///a"))
        assertEquals("hmxpdf", PreviewUri.schemeOf("HMXPDF://open"))
        assertNull(PreviewUri.schemeOf("no-colon"))
        assertNull(PreviewUri.schemeOf(":leading"))
        assertNull(PreviewUri.schemeOf("1abc://x"))
        assertTrue(PreviewUri.isDocumentScheme("content"))
        assertTrue(PreviewUri.isDocumentScheme("file"))
        assertFalse(PreviewUri.isDocumentScheme("http"))
        assertFalse(PreviewUri.isDocumentScheme(null))
    }

    @Test fun extensionParsingIsConservative() {
        assertEquals("pdf", PreviewUri.extensionOf("Report.PDF"))
        assertEquals("docx", PreviewUri.extensionOf("a.b.docx"))
        assertNull(PreviewUri.extensionOf("no-extension"))
        assertNull(PreviewUri.extensionOf("trailing."))
        assertNull(PreviewUri.extensionOf(".hidden"))
    }

    // ── Kind / MIME resolution ────────────────────────────────────────────────

    @Test fun kindResolutionCoversTheSupportedFamilies() {
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf("a.pdf", "application/pdf"))
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf(null, "application/pdf"))
        assertEquals(PreviewKind.IMAGE, PreviewKindResolver.kindOf("a.jpg", null))
        assertEquals(PreviewKind.IMAGE, PreviewKindResolver.kindOf(null, "image/webp"))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("notes.txt", null))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("data.csv", "text/csv"))
        assertEquals(PreviewKind.TEXT, PreviewKindResolver.kindOf("readme.md", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.docx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.xlsx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.pptx", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.odt", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.rtf", null))
        // ODF/legacy formats can work through the optional Office engine; when it is absent they
        // fail honestly instead of being advertised as text.
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.ods", null))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("a.odp", null))
        assertEquals(PreviewKind.UNSUPPORTED, PreviewKindResolver.kindOf("archive.zip", "application/zip"))
        assertEquals(PreviewKind.UNSUPPORTED, PreviewKindResolver.kindOf(null, null))
    }

    @Test fun previewKindUsesTheSameConflictPolicyAsTheViewer() {
        // A provider can pair any MIME with any name. A concrete extension now wins everywhere.
        assertEquals(PreviewKind.IMAGE, PreviewKindResolver.kindOf("photo.jpg", "application/pdf"))
        assertEquals(PreviewKind.OFFICE, PreviewKindResolver.kindOf("report.docx", "application/pdf"))
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf("report.pdf", "image/png"))
        // An opaque name has no extension, so MIME supplies the answer.
        assertEquals(PreviewKind.PDF, PreviewKindResolver.kindOf("document/1234", "application/pdf"))
        // A known binary stays unsupported even when a sender calls it text.
        assertEquals(PreviewKind.UNSUPPORTED, PreviewKindResolver.kindOf("archive.zip", "text/plain"))
    }

    @Test fun officePreviewIsGatedBySize() {
        assertTrue(PreviewLimits.officePreviewAllowed(0L))
        assertTrue(PreviewLimits.officePreviewAllowed(-1L))
        assertTrue(PreviewLimits.officePreviewAllowed(PreviewLimits.MAX_OFFICE_PREVIEW_BYTES))
        assertFalse(PreviewLimits.officePreviewAllowed(PreviewLimits.MAX_OFFICE_PREVIEW_BYTES + 1))
    }

    @Test fun sizeFormattingIsReadableAndHonest() {
        assertNull(formatPreviewSize(-1L))
        assertEquals("0 B", formatPreviewSize(0L))
        assertEquals("512 B", formatPreviewSize(512L))
        assertEquals("1.0 KB", formatPreviewSize(1024L))
        assertEquals("1.5 KB", formatPreviewSize(1536L))
        assertEquals("10 KB", formatPreviewSize(10L * 1024L))
        assertEquals("1.0 MB", formatPreviewSize(1024L * 1024L))
        assertEquals("2.5 GB", formatPreviewSize((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    // ── Names / MIME ──────────────────────────────────────────────────────────

    @Test fun sanitizeStripsPathsControlCharactersAndReservedNames() {
        assertEquals("evil.pdf", PreviewFileNames.sanitize("../../evil.pdf"))
        assertEquals("evil.pdf", PreviewFileNames.sanitize("C:\\temp\\evil.pdf"))
        assertEquals("a_b.pdf", PreviewFileNames.sanitize("a:b.pdf"))
        assertEquals("a_b.pdf", PreviewFileNames.sanitize("a\u0000b.pdf"))
        assertEquals("_CON", PreviewFileNames.sanitize("CON"))
        assertEquals("document", PreviewFileNames.sanitize("   "))
        assertEquals("document", PreviewFileNames.sanitize(".."))
        assertEquals("document", PreviewFileNames.sanitize(null))
        assertFalse(PreviewFileNames.sanitize("a/b/c").contains('/'))
    }

    @Test fun longNamesAreClampedButKeepTheirExtension() {
        val name = "x".repeat(300) + ".pdf"
        val sanitized = PreviewFileNames.sanitize(name)
        assertEquals(PreviewLimits.MAX_NAME_CHARS, sanitized.length)
        assertTrue(sanitized.endsWith(".pdf"))
    }

    @Test fun duplicateNamesAlwaysGetANewSuffix() {
        assertEquals("a (1).pdf", PreviewFileNames.unique("a.pdf", setOf("A.PDF")))
        assertEquals("a (2).pdf", PreviewFileNames.unique("a.pdf", setOf("a.pdf", "a (1).pdf")))
        assertEquals("fresh.pdf", PreviewFileNames.unique("fresh.pdf", emptySet()))
    }

    @Test fun extensionAndMimeHelpersAgree() {
        assertEquals("pdf", PreviewFileNames.extensionOf("A.PDF"))
        assertEquals("application/pdf", PreviewFileNames.mimeForExtension("PDF"))
        assertEquals("image/jpeg", PreviewFileNames.mimeForName("photo.JPG", null))
        assertEquals("application/pdf", PreviewFileNames.mimeForName("x.bin", "application/pdf"))
        assertNull(PreviewFileNames.mimeForExtension("nope"))
        assertEquals("report.pdf", PreviewFileNames.withExtension("report", "pdf"))
        assertEquals("report.pdf", PreviewFileNames.withExtension("report.pdf", "pdf"))
        assertEquals("report", PreviewFileNames.withExtension("report", null))
    }

    // ── Gestures / failures / settings ────────────────────────────────────────

    @Test fun dragOutcomeUsesDensityAwareThresholds() {
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(0f, 2f))
        assertEquals(PreviewDragOutcome.CLOSE, PreviewDrag.outcome(220f, 2f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(219f, 2f))
        assertEquals(PreviewDragOutcome.OPEN, PreviewDrag.outcome(-176f, 2f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(-175f, 2f))
        assertEquals(PreviewDragOutcome.CLOSE, PreviewDrag.outcome(0f, 2f, velocityY = 2000f))
        assertEquals(PreviewDragOutcome.OPEN, PreviewDrag.outcome(0f, 2f, velocityY = -2000f))
        assertEquals(PreviewDragOutcome.NONE, PreviewDrag.outcome(500f, 0f))
    }

    @Test fun failuresMapToHonestStates() {
        assertEquals(PreviewFailureKind.ACCESS, PreviewErrors.classify(SecurityException("denied")))
        assertEquals(PreviewFailureKind.PASSWORD, PreviewErrors.classify(Exception("Password required")))
        assertEquals(PreviewFailureKind.PASSWORD, PreviewErrors.classify(Exception("encrypted document")))
        assertEquals(PreviewFailureKind.CORRUPT, PreviewErrors.classify(IOException("not a pdf")))
        assertEquals(PreviewFailureKind.CORRUPT, PreviewErrors.classify(IllegalArgumentException("corrupt")))
        assertEquals(
            PreviewFailureKind.UNSUPPORTED,
            PreviewErrors.classify("com.hmx.pdf.utils.UniversalDocumentConverter\$UnsupportedDocumentException", "zip")
        )
        assertEquals(PreviewFailureKind.TOO_LARGE, PreviewErrors.classify(OutOfMemoryError()))
        assertEquals(PreviewFailureKind.TOO_LARGE, PreviewErrors.classify(PreviewTooLargeException()))
        assertEquals(PreviewFailureKind.OTHER, PreviewErrors.classify(RuntimeException("boom")))
    }

    @Test fun settingDefaultsToEnabledOnlyWhenNeverChosen() {
        assertTrue(PreviewSetting.enabledOrDefault(null))
        assertTrue(PreviewSetting.enabledOrDefault(null, default = true))
        assertFalse(PreviewSetting.enabledOrDefault(null, default = false))
        assertFalse(PreviewSetting.enabledOrDefault(false))
        assertTrue(PreviewSetting.enabledOrDefault(true))
    }

    // ── Bounded text ──────────────────────────────────────────────────────────

    @Test fun binarySniffRejectsNulAndControlHeavyPayloads() {
        assertTrue(PreviewText.isProbablyBinary(byteArrayOf(0, 1, 2, 3)))
        assertFalse(PreviewText.isProbablyBinary("hello world".toByteArray()))
        assertFalse(PreviewText.isProbablyBinary(ByteArray(0)))
        assertTrue(PreviewText.isProbablyBinary(ByteArray(100) { 0x01 }))
    }

    @Test fun textPeekIsBoundedAndFlagsTruncation() {
        val short = PreviewText.decode("hello".toByteArray(), 5)
        assertEquals("hello", short.text)
        assertFalse(short.truncated)
        assertFalse(short.looksBinary)

        val partial = PreviewText.decode("hello world".toByteArray(), 5)
        assertEquals("hello", partial.text)
        assertTrue(partial.truncated)

        val long = "a".repeat(PreviewText.MAX_RENDER_CHARS + 500)
        val clipped = PreviewText.decode(long.toByteArray(), long.length)
        assertEquals(PreviewText.MAX_RENDER_CHARS, clipped.text.length)
        assertTrue(clipped.truncated)
    }

    // ── Temp files / cleanup ──────────────────────────────────────────────────

    @Test fun stalenessCoversUnknownAndOldFiles() {
        val day = 24L * 60L * 60L * 1000L
        assertTrue(PreviewTempFiles.isStale(nowMs = 10_000L, modifiedMs = 0L))
        assertTrue(PreviewTempFiles.isStale(nowMs = 3 * day, modifiedMs = day, maxAgeMs = day))
        assertFalse(PreviewTempFiles.isStale(nowMs = day + 1_000L, modifiedMs = day, maxAgeMs = day))
    }

    @Test fun staleTempDirectoriesAreDeleted() {
        val root = Files.createTempDirectory("preview-temp").toFile()
        try {
            val old = File(root, "old").apply { mkdirs() }
            File(old, "a.pdf").writeText("a")
            val fresh = File(root, "fresh").apply { mkdirs() }
            File(fresh, "b.pdf").writeText("b")
            val now = System.currentTimeMillis()
            old.setLastModified(now - 2L * 24 * 60 * 60 * 1000)
            fresh.setLastModified(now)

            val removed = PreviewTempFiles.deleteStale(root, nowMs = now)
            assertEquals(1, removed)
            assertFalse(old.exists())
            assertTrue(fresh.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun shareCopyIsStreamedBoundedAndSafelyNamed() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            val file = PreviewShare.copyToCache(
                cache,
                "hello".byteInputStream(),
                "../../My Report.pdf"
            )
            assertNotNull(file)
            assertTrue(file!!.isFile)
            assertEquals("My Report.pdf", file.name)
            assertEquals("hello", file.readText())
            assertTrue(file.canonicalPath.contains("shared"))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun emptyShareCopyIsDiscarded() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            assertNull(PreviewShare.copyToCache(cache, ByteArray(0).inputStream(), "empty.pdf"))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun shareCopyClosesItsInput() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        var closed = false
        val source = object : java.io.ByteArrayInputStream("data".toByteArray()) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        try {
            assertNotNull(PreviewShare.copyToCache(cache, source, "report.pdf"))
            assertTrue(closed)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test fun shareCopyUsesAUniqueSessionPerCall() {
        val cache = Files.createTempDirectory("preview-cache").toFile()
        try {
            val first = PreviewShare.copyToCache(cache, "one".byteInputStream(), "a.pdf")
            Thread.sleep(2L)
            val second = PreviewShare.copyToCache(cache, "two".byteInputStream(), "a.pdf")
            assertNotNull(first)
            assertNotNull(second)
            assertTrue(first!!.absolutePath != second!!.absolutePath)
            assertEquals("one", first.readText())
            assertEquals("two", second.readText())
        } finally {
            cache.deleteRecursively()
        }
    }
}
