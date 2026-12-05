package com.hmx.pdf.preview

import kotlin.math.sqrt

/**
 * Pure page-window rules for the multi-page preview. Kept out of Compose and Android so the
 * scroll/prefetch/eviction behavior can be unit-tested on the JVM.
 */
object PreviewPaging {
    /** Visible pages plus one above and below are kept; everything farther away is released. */
    const val RETAIN_RADIUS = 1

    /** A single page render is capped so an unusually tall scan cannot allocate a giant bitmap. */
    const val MAX_PAGE_PIXELS = 6L * 1024L * 1024L

    /** The renderer's natural width, reduced only when the requested raster would exceed the cap. */
    fun widthForPage(requestedWidth: Int, pageWidth: Int, pageHeight: Int): Int {
        val requested = requestedWidth.coerceAtLeast(1)
        if (pageWidth <= 0 || pageHeight <= 0) return requested
        val aspect = pageWidth.toDouble() / pageHeight.toDouble()
        val bounded = sqrt(MAX_PAGE_PIXELS.toDouble() * aspect).toInt().coerceAtLeast(1)
        return minOf(requested, bounded)
    }

    /** Zero-based pages to keep around a viewport, clamped to the document. */
    fun keepPages(
        firstVisible: Int,
        lastVisible: Int,
        pageCount: Int,
        radius: Int = RETAIN_RADIUS
    ): Set<Int> {
        if (pageCount <= 0) return emptySet()
        val first = firstVisible.coerceIn(0, pageCount - 1)
        val last = lastVisible.coerceIn(first, pageCount - 1)
        val start = (first - radius).coerceAtLeast(0)
        val end = (last + radius).coerceAtMost(pageCount - 1)
        return (start..end).toSet()
    }

    /** True when [page] is near enough to [firstVisible]…[lastVisible] to keep its bitmap. */
    fun isRetained(
        page: Int,
        firstVisible: Int,
        lastVisible: Int,
        radius: Int = RETAIN_RADIUS
    ): Boolean {
        if (page < 0) return false
        val first = firstVisible - radius
        val last = lastVisible + radius
        return page in first..last
    }

    /** Distance from the viewport, used to prefer visible pages before neighbors when prefetching. */
    fun distanceFromViewport(page: Int, firstVisible: Int, lastVisible: Int): Int = when {
        page < firstVisible -> firstVisible - page
        page > lastVisible -> page - lastVisible
        else -> 0
    }

    /** Document order, used by tests and by callers guarding render results. */
    fun orderedIndices(pageCount: Int): List<Int> =
        if (pageCount <= 0) emptyList() else (0 until pageCount).toList()
}
