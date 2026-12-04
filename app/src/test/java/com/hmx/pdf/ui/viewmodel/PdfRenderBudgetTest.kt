package com.hmx.pdf.ui.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRenderBudgetTest {
    @Test fun boundsVeryTallAndWidePageBitmapsWithoutUpscaling() {
        val tallWidth = PdfRenderBudget.widthForPage(4096, 1000, 10_000)
        val wideWidth = PdfRenderBudget.widthForPage(4096, 10_000, 1000)
        assertTrue(tallWidth.toLong() * tallWidth * 10_000 / 1000 <= PdfRenderBudget.MAX_PAGE_PIXELS)
        assertTrue(wideWidth.toLong() * wideWidth * 1000 / 10_000 <= PdfRenderBudget.MAX_PAGE_PIXELS)
        assertEquals(1200, PdfRenderBudget.widthForPage(1200, 600, 900))
    }

    @Test fun evictsDistantPagesBeforeNearbyAndKeepsViewportPage() {
        val megabyte = 1024L * 1024L
        val evictions = PdfRenderBudget.evictions(
            currentPage = 10,
            allocations = mapOf(5 to 24 * megabyte, 9 to 24 * megabyte, 10 to 24 * megabyte, 11 to 24 * megabyte),
            radius = 5,
            byteBudget = 48 * megabyte
        )
        assertEquals(setOf(5, 9), evictions)
        assertTrue(10 !in evictions)
    }

    @Test fun cacheKeepsCurrentPageEvenWhenItExceedsBudgetAlone() {
        val evictions = PdfRenderBudget.evictions(
            currentPage = 3,
            allocations = mapOf(3 to PdfRenderBudget.CACHE_BYTES + 1),
            radius = 5
        )
        assertTrue(evictions.isEmpty())
    }
}
