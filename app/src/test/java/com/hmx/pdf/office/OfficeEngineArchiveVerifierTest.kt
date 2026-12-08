package com.hmx.pdf.office

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeEngineArchiveVerifierTest {
    private val bundle = OfficeEngineManifest.Bundle(
        abi = "arm64-v8a",
        url = "https://example.invalid/engine.tar.xz",
        sizeBytes = 3L,
        sha256 = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        xzMemoryBytes = 257L * 1024 * 1024,
        expandedTarBytes = 1024L,
        extractedFileBytes = 512L
    )

    @Test
    fun acceptsOnlyExactSizeAndPinnedDigest() {
        assertTrue(OfficeEngineArchiveVerifier.matches(3L, bundle.sha256, bundle))
        assertFalse(OfficeEngineArchiveVerifier.matches(4L, bundle.sha256, bundle))
        assertFalse(OfficeEngineArchiveVerifier.matches(3L, "00".repeat(32), bundle))
        assertFalse(OfficeEngineArchiveVerifier.matches(3L, "", bundle))
    }

    @Test
    fun streamingDigestMatchesKnownContentAndDetectsCorruption() {
        val valid = OfficeEngineArchiveVerifier.sha256(ByteArrayInputStream("abc".toByteArray()))
        val corrupt = OfficeEngineArchiveVerifier.sha256(ByteArrayInputStream("abd".toByteArray()))
        assertEquals(bundle.sha256, valid)
        assertTrue(OfficeEngineArchiveVerifier.matches(3L, valid, bundle))
        assertFalse(OfficeEngineArchiveVerifier.matches(3L, corrupt, bundle))

        val resumedDigest = MessageDigest.getInstance("SHA-256")
        OfficeEngineArchiveVerifier.update(resumedDigest, ByteArrayInputStream("a".toByteArray()))
        OfficeEngineArchiveVerifier.update(resumedDigest, ByteArrayInputStream("bc".toByteArray()))
        assertEquals(
            valid,
            resumedDigest.digest().joinToString("") { "%02x".format(it) }
        )
    }
}
