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

    /**
     * Explicit ceiling on cached page bitmaps. The viewport window can be larger than this when the
     * user zooms out; the limit is independent of the viewer and always keeps the pages on screen.
     */
    const val MAX_CACHED_PAGES = 6

    /**
     * Explicit ceiling on the total heap used by cached page bitmaps. ARGB_8888 is four bytes per
     * pixel, so [MAX_PAGE_PIXELS] is roughly 24 MiB for one page; two pages already fill this
     * budget. Visible pages are never dropped to satisfy it.
     */
    const val MAX_CACHE_BYTES = 48L * 1024L * 1024L

    /** The renderer's natural width, reduced only when the requested raster would exceed the cap. */
    fun widthForPage(requestedWidth: Int, pageWidth: Int, pageHeight: Int): Int {
        val requested = requestedWidth.coerceAtLeast(1)
        if (pageWidth <= 0 || pageHeight <= 0) return requested
        val aspect = pageWidth.toDouble() / pageHeight.toDouble()
        val bounded = sqrt(MAX_PAGE_PIXELS.toDouble() * aspect).toInt().coerceAtLeast(1)
        return minOf(requested, bounded)
    }

    /**
     * Pages the cache must release to obey the explicit page-count and byte ceilings.
     *
     * Visible pages are never returned: the card is drawing them right now. Neighbours are kept
     * closest-first until either limit would be exceeded; the remainder is evicted farthest-first.
     * The result is deterministic so the policy can be unit-tested on the JVM.
     */
    fun cacheEvictions(
        cachedPages: Collection<Int>,
        firstVisible: Int,
        lastVisible: Int,
        pageCount: Int,
        allocations: Map<Int, Long> = emptyMap(),
        maxPages: Int = MAX_CACHED_PAGES,
        maxBytes: Long = MAX_CACHE_BYTES
    ): Set<Int> {
        if (cachedPages.isEmpty()) return emptySet()
        if (pageCount <= 0) return cachedPages.toSet()

        val lastIndex = pageCount - 1
        val first = firstVisible.coerceIn(0, lastIndex)
        val last = lastVisible.coerceIn(first, lastIndex)
        val visible = (first..last).toSet()

        val nearestFirst = cachedPages
            .asSequence()
            .filter { it in 0..lastIndex }
            .distinct()
            .sortedWith(compareBy({ distanceFromViewport(it, first, last) }, { it }))
            .toList()

        val kept = visible.toMutableSet()
        var bytes = visible.sumOf { allocations[it] ?: 0L }
        val pageLimit = maxPages.coerceAtLeast(1)
        for (page in nearestFirst) {
            if (page in kept) continue
            val allocation = allocations[page] ?: 0L
            if (kept.size >= pageLimit || bytes + allocation > maxBytes) continue
            kept.add(page)
            bytes += allocation
        }
        return cachedPages.filterTo(mutableSetOf()) { it !in kept }
    }

    /**
     * Pages to keep when the process reports memory pressure. The visible window is kept; when no
     * viewport has been reported yet the first page is kept so the card still has a preview.
     */
    fun memoryPressureKeepPages(
        firstVisible: Int?,
        lastVisible: Int?,
        pageCount: Int
    ): Set<Int> {
        if (pageCount <= 0) return emptySet()
        if (firstVisible == null || lastVisible == null) return setOf(0)
        val first = firstVisible.coerceIn(0, pageCount - 1)
        val last = lastVisible.coerceIn(first, pageCount - 1)
        return (first..last).toSet()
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
