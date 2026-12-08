package com.hmx.pdf.office

/**
 * Resource budgeting for the pinned engine archives.
 *
 * The XZ decoder allocates its dictionary on the Java heap. `Runtime.maxMemory()` alone is not
 * a capacity check: it is only the process heap ceiling and says nothing about currently free
 * heap or system RAM. Keep the verified per-archive decoder requirement separate from small
 * bounded headroom for the worker and streaming buffers.
 */
internal object OfficeEngineResourcePolicy {
    const val HEAP_HEADROOM_BYTES = 16L * 1024 * 1024
    const val SYSTEM_RAM_HEADROOM_BYTES = 48L * 1024 * 1024
    const val STORAGE_SLACK_PERCENT = 5L

    fun requiredHeapBytes(bundle: OfficeEngineManifest.Bundle): Long =
        bundle.xzMemoryBytes + HEAP_HEADROOM_BYTES

    fun heapHeadroomBytes(maxMemory: Long, totalMemory: Long, freeMemory: Long): Long =
        (maxMemory - totalMemory).coerceAtLeast(0L) + freeMemory.coerceAtLeast(0L)

    fun hasSufficientHeap(
        bundle: OfficeEngineManifest.Bundle,
        maxMemory: Long,
        totalMemory: Long,
        freeMemory: Long
    ): Boolean = heapHeadroomBytes(maxMemory, totalMemory, freeMemory) >= requiredHeapBytes(bundle)

    fun requiredAvailableRamBytes(bundle: OfficeEngineManifest.Bundle): Long =
        bundle.xzMemoryBytes + SYSTEM_RAM_HEADROOM_BYTES

    fun hasSufficientAvailableRam(bundle: OfficeEngineManifest.Bundle, availableRamBytes: Long): Boolean =
        availableRamBytes >= requiredAvailableRamBytes(bundle)

    fun requiredStorageBytes(
        bundle: OfficeEngineManifest.Bundle,
        alreadyDownloadedBytes: Long
    ): Long {
        val remainingArchive = (bundle.sizeBytes - alreadyDownloadedBytes).coerceAtLeast(0L)
        val extractionWithSlack = bundle.extractedFileBytes +
            (bundle.extractedFileBytes * STORAGE_SLACK_PERCENT / 100)
        // StatFs.availableBytes is measured after any installed engine already occupies disk.
        // Add only future writes: the remaining archive and the fresh extraction tree.
        return remainingArchive + extractionWithSlack
    }
}
