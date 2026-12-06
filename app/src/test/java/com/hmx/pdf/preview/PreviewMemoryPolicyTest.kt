package com.hmx.pdf.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the explicit Quick Preview cache ceiling and the memory-pressure keep set. These
 * decide how many page bitmaps a large document may hold, so they must stay deterministic and
 * independent of the Android renderer.
 */
class PreviewMemoryPolicyTest {

    @Test
    fun explicitPageLimitKeepsTheVisibleWindowAndEvictsFarthestPages() {
        val evictions = PreviewPaging.cacheEvictions(
            cachedPages = (0..9).toSet(),
            firstVisible = 4,
            lastVisible = 5,
            pageCount = 10,
            maxPages = 6,
            maxBytes = Long.MAX_VALUE
        )

        // Visible pages 4 and 5, then the nearest neighbours 3 and 6, then 2 and 7.
        assertEquals(setOf(0, 1, 8, 9), evictions)
        assertTrue(evictions.none { it == 4 || it == 5 })
    }

    @Test
    fun nearestNeighbourIsKeptBeforeADistantOne() {
        val evictions = PreviewPaging.cacheEvictions(
            cachedPages = setOf(0, 1, 2, 4, 6, 7),
            firstVisible = 4,
            lastVisible = 4,
            pageCount = 8,
            maxPages = 3
        )

        assertEquals(setOf(0, 1, 7), evictions)
    }

    @Test
    fun byteBudgetEvictsTheFarthestNeighboursFirst() {
        val allocations = (0..6).associateWith { 10L }
        val evictions = PreviewPaging.cacheEvictions(
            cachedPages = (0..6).toSet(),
            firstVisible = 3,
            lastVisible = 3,
            pageCount = 7,
            allocations = allocations,
            maxPages = 10,
            maxBytes = 50L
        )

        // Visible 3, then 2 and 4, then 1 and 5 reach the 50-byte budget; 0 and 6 are evicted.
        assertEquals(setOf(0, 6), evictions)
    }

    @Test
    fun visiblePagesAreNeverEvictedEvenWhenTheyExceedTheBudget() {
        val evictions = PreviewPaging.cacheEvictions(
            cachedPages = (0..5).toSet(),
            firstVisible = 1,
            lastVisible = 4,
            pageCount = 10,
            allocations = (0..5).associateWith { 20L },
            maxPages = 2,
            maxBytes = 20L
        )

        assertEquals(setOf(0, 5), evictions)
        assertTrue(evictions.none { it in 1..4 })
    }

    @Test
    fun emptyOrOutOfRangeCachesAreHandledSafely() {
        assertEquals(
            emptySet<Int>(),
            PreviewPaging.cacheEvictions(emptySet(), firstVisible = 0, lastVisible = 0, pageCount = 0)
        )
        assertEquals(
            setOf(9),
            PreviewPaging.cacheEvictions(
                cachedPages = setOf(0, 9),
                firstVisible = 0,
                lastVisible = 0,
                pageCount = 3
            )
        )
    }

    @Test
    fun memoryPressureKeepsOnlyTheVisiblePages() {
        assertEquals(
            setOf(3, 4),
            PreviewPaging.memoryPressureKeepPages(
                firstVisible = 3,
                lastVisible = 4,
                pageCount = 10
            )
        )
        assertEquals(
            setOf(0),
            PreviewPaging.memoryPressureKeepPages(
                firstVisible = null,
                lastVisible = null,
                pageCount = 10
            )
        )
        assertEquals(
            emptySet<Int>(),
            PreviewPaging.memoryPressureKeepPages(
                firstVisible = 0,
                lastVisible = 0,
                pageCount = 0
            )
        )
    }

    @Test
    fun cacheLimitsAreExplicitAndIndependentOfViewerPageCount() {
        assertTrue(PreviewPaging.MAX_CACHED_PAGES > 0)
        assertTrue(PreviewPaging.MAX_CACHE_BYTES > 0)
        assertTrue(PreviewPaging.MAX_CACHED_PAGES < 68)
        assertTrue(PreviewPaging.MAX_CACHE_BYTES < Long.MAX_VALUE)
    }
}
