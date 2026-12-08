package com.hmx.pdf.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeEngineResourcePolicyTest {
    private val arm64 = OfficeEngineManifest.bundles.first { it.abi == "arm64-v8a" }
    private val arm32 = OfficeEngineManifest.bundles.first { it.abi == "armeabi-v7a" }

    @Test
    fun pinnedProfilesReflectTheVerifiedArchiveDecoderAndExtractionSizes() {
        assertEquals(257L * 1024 * 1024, arm64.xzMemoryBytes)
        assertEquals(193L * 1024 * 1024, arm32.xzMemoryBytes)
        assertEquals(238_840_832L, arm64.expandedTarBytes)
        assertEquals(180_452_352L, arm32.expandedTarBytes)
        assertEquals(237_430_557L, arm64.extractedFileBytes)
        assertEquals(179_042_213L, arm32.extractedFileBytes)
    }

    @Test
    fun heapBudgetIsSelectedPerArchiveInsteadOfAUniversal290MiBCutoff() {
        assertEquals(
            209L * 1024 * 1024,
            OfficeEngineResourcePolicy.requiredHeapBytes(arm32)
        )
        assertEquals(
            273L * 1024 * 1024,
            OfficeEngineResourcePolicy.requiredHeapBytes(arm64)
        )
        assertTrue(
            "A 256 MiB heap can satisfy ARMv7's verified 193 MiB decoder plus bounded headroom",
            OfficeEngineResourcePolicy.requiredHeapBytes(arm32) < 256L * 1024 * 1024
        )
        assertTrue(
            "ARM64 must retain a real heap safety limit for its verified 257 MiB dictionary",
            OfficeEngineResourcePolicy.requiredHeapBytes(arm64) > arm64.xzMemoryBytes
        )
    }

    @Test
    fun heapHeadroomUsesCurrentHeapCapacityNotOnlyTheConfiguredMaximum() {
        assertEquals(
            96L * 1024 * 1024,
            OfficeEngineResourcePolicy.heapHeadroomBytes(
                maxMemory = 256L * 1024 * 1024,
                totalMemory = 192L * 1024 * 1024,
                freeMemory = 32L * 1024 * 1024
            )
        )
    }

    @Test
    fun verifiedDecoderFitsBelowTheFormerUniversalCutoffWhenHeapHeadroomExists() {
        assertTrue(
            OfficeEngineResourcePolicy.hasSufficientHeap(
                arm64,
                maxMemory = 280L * 1024 * 1024,
                totalMemory = 140L * 1024 * 1024,
                freeMemory = 140L * 1024 * 1024
            )
        )
        assertTrue(
            OfficeEngineResourcePolicy.hasSufficientHeap(
                arm32,
                maxMemory = 256L * 1024 * 1024,
                totalMemory = 128L * 1024 * 1024,
                freeMemory = 128L * 1024 * 1024
            )
        )
    }

    @Test
    fun availableSystemRamBudgetIncludesVerifiedDecoderAndBoundedHeadroom() {
        assertEquals(
            arm64.xzMemoryBytes + 48L * 1024 * 1024,
            OfficeEngineResourcePolicy.requiredAvailableRamBytes(arm64)
        )
        assertEquals(
            arm32.xzMemoryBytes + 48L * 1024 * 1024,
            OfficeEngineResourcePolicy.requiredAvailableRamBytes(arm32)
        )
    }

    @Test
    fun lowAvailableRamIsRejectedButRecoveredRamCanRetry() {
        val required = OfficeEngineResourcePolicy.requiredAvailableRamBytes(arm32)
        assertFalse(OfficeEngineResourcePolicy.hasSufficientAvailableRam(arm32, required - 1L))
        assertTrue(OfficeEngineResourcePolicy.hasSufficientAvailableRam(arm32, required))
        assertTrue(OfficeEngineResourcePolicy.hasSufficientAvailableRam(arm32, required + 64L * 1024 * 1024))
    }

    @Test
    fun storageBudgetIncludesOnlyRemainingArchiveAndMeasuredExpandedFiles() {
        val partial = OfficeEngineResourcePolicy.requiredStorageBytes(
            bundle = arm32,
            alreadyDownloadedBytes = arm32.sizeBytes / 2,
            existingEngineBytes = 500L
        )
        val complete = OfficeEngineResourcePolicy.requiredStorageBytes(
            bundle = arm32,
            alreadyDownloadedBytes = arm32.sizeBytes,
            existingEngineBytes = 500L
        )
        assertEquals(arm32.sizeBytes / 2, partial - complete)
        assertEquals(
            arm32.extractedFileBytes + arm32.extractedFileBytes * 5 / 100 + 500L,
            complete
        )
    }
}
