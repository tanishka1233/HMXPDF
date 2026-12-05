package com.hmx.pdf.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the multi-page preview rules: page ordering, the visible window that keeps bitmaps
 * alive, neighbour prefetching, the per-page raster cap and the reserved page aspect ratio. These are
 * the decisions that keep a 68-page PDF scrollable without ever holding 68 bitmaps.
 */
class PreviewPagingTest {

    @Test fun pageSizesKeepDocumentOrderAndAspect() {
        val sizes = listOf(
            PreviewPageSize(595, 842),   // A4 portrait
            PreviewPageSize(842, 595),   // A4 landscape
            PreviewPageSize(300, 300)    // square
        )
        assertEquals(3, sizes.size)
        assertEquals(595f / 842f, sizes[0].aspect, 0.0001f)
        assertEquals(842f / 595f, sizes[1].aspect, 0.0001f)
        assertEquals(1f, sizes[2].aspect, 0.0001f)
    }

    @Test fun unknownPageSizeFallsBackToPortraitPaper() {
        assertEquals(1f / 1.414f, PreviewPageSize(0, 0).aspect, 0.0001f)
        assertEquals(1f / 1.414f, PreviewPageSize(-1, 800).aspect, 0.0001f)
    }

    @Test fun onePageDocumentKeepsTheOnlyPage() {
        assertEquals(setOf(0), PreviewPaging.keepPages(0, 0, pageCount = 1))
    }

    @Test fun tenPageDocumentKeepsVisiblePagesAndOneNeighbourEachSide() {
        val keep = PreviewPaging.keepPages(firstVisible = 4, lastVisible = 5, pageCount = 10)
        assertEquals(setOf(3, 4, 5, 6), keep)
        assertFalse(keep.contains(0))
        assertFalse(keep.contains(9))
    }

    @Test fun sixtyEightPageDocumentNeverKeepsTheWholeDocument() {
        val keep = PreviewPaging.keepPages(firstVisible = 30, lastVisible = 33, pageCount = 68)
        assertEquals(setOf(29, 30, 31, 32, 33, 34), keep)
        assertTrue(keep.size < 68)
        assertFalse(keep.contains(0))
        assertFalse(keep.contains(67))
    }

    @Test fun windowClampsAtBothEndsOfTheDocument() {
        assertEquals(setOf(0, 1), PreviewPaging.keepPages(0, 0, pageCount = 68))
        assertEquals(setOf(66, 67), PreviewPaging.keepPages(67, 67, pageCount = 68))
        assertEquals(emptySet<Int>(), PreviewPaging.keepPages(0, 0, pageCount = 0))
    }

    @Test fun outOfRangeViewportIsClampedRatherThanCrashing() {
        assertEquals(setOf(66, 67), PreviewPaging.keepPages(999, 999, pageCount = 68))
        assertEquals(setOf(0, 1), PreviewPaging.keepPages(-5, -1, pageCount = 68))
    }

    @Test fun retentionFollowsTheSameWindow() {
        assertTrue(PreviewPaging.isRetained(3, firstVisible = 4, lastVisible = 5))
        assertTrue(PreviewPaging.isRetained(6, firstVisible = 4, lastVisible = 5))
        assertFalse(PreviewPaging.isRetained(2, firstVisible = 4, lastVisible = 5))
        assertFalse(PreviewPaging.isRetained(7, firstVisible = 4, lastVisible = 5))
        assertFalse(PreviewPaging.isRetained(-1, firstVisible = 0, lastVisible = 0))
    }

    @Test fun visiblePagesArePrefetchedBeforeNeighbours() {
        assertEquals(0, PreviewPaging.distanceFromViewport(4, 4, 5))
        assertEquals(1, PreviewPaging.distanceFromViewport(3, 4, 5))
        assertEquals(1, PreviewPaging.distanceFromViewport(6, 4, 5))
        assertEquals(4, PreviewPaging.distanceFromViewport(0, 4, 5))
    }

    @Test fun pageOrderIsStableForSmallAndLargeDocuments() {
        assertEquals(listOf(0), PreviewPaging.orderedIndices(1))
        assertEquals((0 until 10).toList(), PreviewPaging.orderedIndices(10))
        assertEquals((0 until 68).toList(), PreviewPaging.orderedIndices(68))
        assertEquals(emptyList<Int>(), PreviewPaging.orderedIndices(0))
        assertEquals(emptyList<Int>(), PreviewPaging.orderedIndices(-3))
    }

    @Test fun ordinaryPagesRenderAtTheRequestedWidth() {
        assertEquals(1080, PreviewPaging.widthForPage(1080, 595, 842))
        assertEquals(1080, PreviewPaging.widthForPage(1080, 0, 0))
    }

    @Test fun tallScansAreCappedToAFiniteRaster() {
        val width = PreviewPaging.widthForPage(requestedWidth = 1080, pageWidth = 595, pageHeight = 50_000)
        assertTrue(width in 1 until 1080)
        val pixels = width.toLong() * (width.toLong() * 50_000L / 595L)
        assertTrue(pixels <= PreviewPaging.MAX_PAGE_PIXELS)
    }

    @Test fun rasterCapNeverDropsBelowOnePixel() {
        assertEquals(1, PreviewPaging.widthForPage(0, 595, 842).coerceAtLeast(1))
        assertEquals(1, PreviewPaging.widthForPage(1, 1, 100_000_000))
    }

    @Test fun readyStateCarriesOrderedPageMetadataWithoutAndroidBitmaps() {
        val ready = PreviewState.Ready(
            name = "manual.pdf",
            sizeBytes = 1024L,
            kind = PreviewKind.PDF,
            mimeType = "application/pdf",
            pageCount = 68,
            pageSizes = (0 until 68).map { PreviewPageSize(595, 842) }
        )
        assertEquals(68, ready.pageCount)
        assertEquals(68, ready.pageSizes.size)
        assertTrue(ready.pageBitmaps.isEmpty())
        assertTrue(ready.pageSizes.all { it.aspect == 595f / 842f })
    }

    @Test fun initialHeightIsAtLeastEightyPercentOfUsableSpaceAndNeverFullScreen() {
        assertTrue(PreviewLayout.CARD_HEIGHT_FRACTION >= 0.80f)
        assertTrue(PreviewLayout.CARD_HEIGHT_FRACTION <= 1f)
        assertEquals(0.90f, PreviewLayout.CARD_HEIGHT_FRACTION, 0f)
    }

    @Test fun previewHeightTracksEveryUsableScreenHeightWithoutAFixedCap() {
        val density = 2.75f
        for (usableDp in listOf(560f, 640f, 720f, 800f, 900f, 1200f)) {
            val usablePx = usableDp * density
            val card = PreviewLayout.cardHeightPx(usablePx)
            assertEquals(0.90f, card / usablePx, 0.0001f)
            assertTrue(PreviewLayout.fitsInside(card, density))
        }
        // A tablet-height screen is not clamped to the removed 720 dp maximum.
        val tallCard = PreviewLayout.cardHeightPx(1200f * density)
        assertTrue(tallCard > 720f * density)
    }

    @Test fun zoomedOutPagesOccupyLessWidthSoMoreFitInTheViewport() {
        assertEquals(1f, PreviewLayout.pageWidthFraction(1f), 0f)
        assertEquals(1f, PreviewLayout.pageWidthFraction(2.5f), 0f)
        assertEquals(0.5f, PreviewLayout.pageWidthFraction(0.5f), 0f)
        assertEquals(PageTransform.MIN_SCALE, PreviewLayout.pageWidthFraction(0.01f), 0f)

        // The same portrait page is shorter at 50 %, so the vertical list shows more pages.
        val pageAspect = 595f / 842f
        val viewportWidth = 360f
        val pageHeightAtFit = viewportWidth / pageAspect
        val pageHeightAtHalf = viewportWidth * 0.5f / pageAspect
        assertTrue(pageHeightAtHalf * 2f <= pageHeightAtFit + 0.001f)
    }

    @Test fun zoomedInPagesRequestASharperRasterButStayBounded() {
        assertEquals(1f, PreviewLayout.renderScale(0.5f), 0f)
        assertEquals(1f, PreviewLayout.renderScale(1f), 0f)
        assertEquals(2.5f, PreviewLayout.renderScale(2.5f), 0f)
        assertEquals(PreviewLayout.MAX_ZOOM_RENDER_SCALE, PreviewLayout.renderScale(6f), 0f)
    }

    @Test fun fixedChromeAlwaysLeavesRoomForPages() {
        val density = 2.75f
        val usable = 800f * density
        val card = usable * PreviewLayout.CARD_HEIGHT_FRACTION
        assertTrue(PreviewLayout.fitsInside(card, density))
        assertTrue(PreviewLayout.safeViewportHeightPx(card, density) > 0f)
        assertTrue(
            PreviewLayout.safeViewportHeightPx(card, density) >=
                usable * 0.5f -
                (PreviewLayout.HEADER_HEIGHT_DP + PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP) * density
        )
    }
}
