package com.hmx.pdf.office

/**
 * Memory model for unpacking the pinned engine archive.
 *
 * The archive is one xz block compressed with a 256 MiB LZMA2 dictionary (`xz --list` reports
 * "Memory needed: 257 MiB, --lzma2=dict=256MiB"). Streaming avoids holding the *compressed*
 * archive plus the whole output in RAM, but LZMA2 still has to keep the full dictionary window.
 *
 * [Runtime.maxMemory] is this process's Java heap ceiling, not the device's free RAM. On a
 * normal-heap (non-largeHeap) process it is commonly 192-256 MiB even on phones with multiple
 * GB of RAM, which is why the old `maxMemory < 290 MiB` check failed before unpacking anything.
 * Download-capable flavors request `largeHeap` so the ceiling can grow; [canAttempt] is only a
 * hard floor below which decoding cannot possibly succeed.
 */
object OfficeEngineMemory {

    /** Worst-case decoder working set reported by `xz --list` for the pinned bundle. */
    const val DECODER_BYTES: Long = 257L * 1024 * 1024

    /**
     * Smallest heap with any chance of success: the dictionary plus decoder/IO buffers. Kept
     * below the historical 290 MiB so a device whose large heap lands just under that value is
     * still attempted instead of being rejected by an arbitrary limit.
     */
    const val MIN_HEAP_BYTES: Long = 264L * 1024 * 1024

    fun canAttempt(maxHeapBytes: Long): Boolean = maxHeapBytes >= MIN_HEAP_BYTES
}
