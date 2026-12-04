package com.hmx.pdf.office

/**
 * Memory model for unpacking an engine archive. The requirement is package-specific: the
 * arm64-v8a bundle is one xz block compressed with a 256 MiB LZMA2 dictionary (257 MiB working
 * set), while armeabi-v7a uses a 192 MiB dictionary (193 MiB). Streaming avoids holding the
 * compressed archive or the whole output in RAM, but LZMA2 still has to keep the full dictionary
 * window.
 *
 * [Runtime.maxMemory] is this process's Java heap ceiling, not the device's free RAM. On a
 * normal-heap (non-largeHeap) process it is commonly 192-256 MiB even on phones with multiple
 * GB of RAM, which is why the old fixed `maxMemory < 290 MiB` check failed before unpacking
 * anything. Download-capable flavors request `largeHeap` so the ceiling can grow; the checks
 * here compare against the selected package's real decoder requirement, never a device name.
 */
object OfficeEngineMemory {

    /** Decoder/IO buffers around the dictionary; measured headroom, not a device-RAM estimate. */
    const val DECODER_HEADROOM_BYTES: Long = 7L * 1024 * 1024

    /** Peak working set of the pinned arm64-v8a bundle (`xz --list`). */
    const val DECODER_BYTES: Long = 257L * 1024 * 1024

    /** Minimum heap for the pinned arm64-v8a bundle. Kept below the old arbitrary 290 MiB. */
    const val MIN_HEAP_BYTES: Long = DECODER_BYTES + DECODER_HEADROOM_BYTES

    /** Smallest heap that can decode a package with [decoderBytes] working set. */
    fun minimumHeapBytes(decoderBytes: Long): Long = decoderBytes + DECODER_HEADROOM_BYTES

    /** arm64-v8a default (kept for callers/tests that do not have a bundle yet). */
    fun canAttempt(maxHeapBytes: Long): Boolean = maxHeapBytes >= MIN_HEAP_BYTES

    /** Package-aware gate used by the installer and compatibility evaluator. */
    fun canAttempt(maxHeapBytes: Long, decoderBytes: Long): Boolean =
        maxHeapBytes >= minimumHeapBytes(decoderBytes)
}
