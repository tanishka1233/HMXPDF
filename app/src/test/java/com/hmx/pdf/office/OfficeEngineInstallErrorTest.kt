package com.hmx.pdf.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class OfficeEngineInstallErrorTest {

    @Test
    fun outOfMemoryIsMemoryNotStorage() {
        assertEquals(OfficeEngineFailure.MEMORY, OfficeEngineErrors.classify(OutOfMemoryError("heap")))
    }

    @Test
    fun diskFullIsStorage() {
        assertEquals(
            OfficeEngineFailure.STORAGE,
            OfficeEngineErrors.classify(IOException("ENOSPC: No space left on device")),
        )
        assertEquals(
            OfficeEngineFailure.STORAGE,
            OfficeEngineErrors.classify(IOException("write failed: No space left")),
        )
    }

    @Test
    fun permissionErrorsArePermission() {
        assertEquals(OfficeEngineFailure.PERMISSION, OfficeEngineErrors.classify(SecurityException("denied")))
        assertEquals(
            OfficeEngineFailure.PERMISSION,
            OfficeEngineErrors.classify(IOException("open failed: EACCES (Permission denied)")),
        )
    }

    @Test
    fun networkErrorsAreNetwork() {
        assertEquals(OfficeEngineFailure.NETWORK, OfficeEngineErrors.classify(UnknownHostException("host")))
        assertEquals(OfficeEngineFailure.NETWORK, OfficeEngineErrors.classify(ConnectException("refused")))
        assertEquals(OfficeEngineFailure.NETWORK, OfficeEngineErrors.classify(SocketTimeoutException("timeout")))
    }

    @Test
    fun interruptedOrTruncatedDownloadIsIncomplete() {
        assertEquals(OfficeEngineFailure.DOWNLOAD_INCOMPLETE, OfficeEngineErrors.classify(EOFException()))
    }

    @Test
    fun missingFileIsExtraction() {
        assertEquals(OfficeEngineFailure.EXTRACTION, OfficeEngineErrors.classify(FileNotFoundException("gone")))
        assertEquals(OfficeEngineFailure.EXTRACTION, OfficeEngineErrors.classify(IOException("bad entry")))
    }

    @Test
    fun explicitClassificationWins() {
        assertEquals(
            OfficeEngineFailure.CHECKSUM,
            OfficeEngineErrors.classify(OfficeEngineInstallException(OfficeEngineFailure.CHECKSUM, "x")),
        )
        assertEquals(
            OfficeEngineFailure.UNSUPPORTED_ARCHIVE,
            OfficeEngineErrors.classify(IOException("Truncated archive")),
        )
        assertEquals(
            OfficeEngineFailure.UNSUPPORTED_ARCHIVE,
            OfficeEngineErrors.classify(IOException("Unsafe archive entry: ../x")),
        )
        assertEquals(
            OfficeEngineFailure.WRONG_ARCHITECTURE,
            OfficeEngineErrors.classify(IOException("Engine library architecture mismatch")),
        )
    }

    @Test
    fun unknownFailureIsNotExposedAsAnExceptionMessage() {
        assertEquals(OfficeEngineFailure.UNKNOWN, OfficeEngineErrors.classify(IllegalStateException("/data/private")))
    }

    @Test
    fun wireKeyRoundTrips() {
        for (failure in OfficeEngineFailure.values()) {
            assertEquals(failure, OfficeEngineFailure.fromKey(failure.name))
        }
        assertNull(OfficeEngineFailure.fromKey("not-a-failure"))
        assertNull(OfficeEngineFailure.fromKey(null))
    }

    @Test
    fun verifierDistinguishesIncompleteAndChecksumMismatch() {
        val error = runCatching {
            OfficeEngineArchiveVerifier.verify(10, 20, "a", "a")
        }.exceptionOrNull()
        assertTrue(error is OfficeEngineInstallException)
        assertEquals(OfficeEngineFailure.DOWNLOAD_INCOMPLETE, (error as OfficeEngineInstallException).failure)

        val badChecksum = runCatching {
            OfficeEngineArchiveVerifier.verify(20, 20, "aaa", "bbb")
        }.exceptionOrNull()
        assertEquals(OfficeEngineFailure.CHECKSUM, (badChecksum as OfficeEngineInstallException).failure)

        OfficeEngineArchiveVerifier.verify(20, 20, "AAAA", "aaaa")
    }

    @Test
    fun memoryFloorSeparatesHeapFromFreeRam() {
        // 256 MiB is a common normal-heap ceiling even with multiple GB of free device RAM.
        assertEquals(false, OfficeEngineMemory.canAttempt(256L * 1024 * 1024))
        assertEquals(true, OfficeEngineMemory.canAttempt(OfficeEngineMemory.MIN_HEAP_BYTES))
        assertTrue(OfficeEngineMemory.MIN_HEAP_BYTES < OfficeEngineMemory.DECODER_BYTES + 16L * 1024 * 1024)
    }
}
