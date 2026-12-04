package com.hmx.pdf.ui.viewmodel

import kotlin.math.sqrt

/**
 * Bounds the decoded page bitmaps held by the continuous PDF viewer.
 *
 * The page closest to the viewport is retained even when it alone exceeds the budget; the budget
 * is a target for reusable neighbors, not a reason to make the document disappear.
 */
internal object PdfRenderBudget {
    const val CACHE_BYTES = 72L * 1024L * 1024L
    const val MAX_PAGE_PIXELS = 8L * 1024L * 1024L

    fun widthForPage(requestedWidth: Int, pageWidth: Int, pageHeight: Int): Int {
        val requested = requestedWidth.coerceAtLeast(1)
        if (pageWidth <= 0 || pageHeight <= 0) return requested
        val aspect = pageWidth.toDouble() / pageHeight.toDouble()
        val pixelBoundWidth = sqrt(MAX_PAGE_PIXELS.toDouble() * aspect).toInt().coerceAtLeast(1)
        return minOf(requested, pixelBoundWidth)
    }

    /**
     * Select evictions outside the retention radius first, then the farthest cached neighbors until
     * the remaining allocation fits [CACHE_BYTES]. The viewport page is never selected.
     */
    fun evictions(
        currentPage: Int,
        allocations: Map<Int, Long>,
        radius: Int,
        byteBudget: Long = CACHE_BYTES
    ): Set<Int> {
        val evicted = allocations.keys
            .filter { it != currentPage && kotlin.math.abs(it - currentPage) > radius }
            .toMutableSet()
        var retainedBytes = allocations
            .filterKeys { it !in evicted }
            .values
            .sumOf { it.coerceAtLeast(0L) }
        if (retainedBytes <= byteBudget) return evicted

        allocations.keys
            .asSequence()
            .filter { it != currentPage && it !in evicted }
            .sortedByDescending { kotlin.math.abs(it - currentPage) }
            .forEach { page ->
                if (retainedBytes <= byteBudget) return@forEach
                evicted += page
                retainedBytes -= allocations[page]?.coerceAtLeast(0L) ?: 0L
            }
        return evicted
    }
}
