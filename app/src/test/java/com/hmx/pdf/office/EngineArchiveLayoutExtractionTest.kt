package com.hmx.pdf.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZInputStream
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Exercises the real streaming tar extractor with a real xz stream (small, low-memory preset).
 * This is the same decompressor used by the install worker; only the archive is synthetic.
 */
class EngineArchiveLayoutExtractionTest {

    private fun tempDir(): File = Files.createTempDirectory("hmx-engine-extract").toFile()

    @Test
    fun extractsMappedEntriesAndIgnoresOtherAbis() {
        val root = tempDir()
        val payload = tar(
            listOf(
                "arm64-v8a/" to ByteArray(0),
                "arm64-v8a/liba.so" to "library".toByteArray(),
                "program/fundamentalrc" to "rc".toByteArray(),
                "share/config/registry.xcd" to "share".toByteArray(),
                "unpack/etc/fonts/fonts.conf" to "fonts".toByteArray(),
                "x86/libskip.so" to "skip".toByteArray(),
                "unknown/file" to "ignored".toByteArray(),
            )
        )
        val result = OfficeEngineStore.resetStaging(root).let { staging ->
            XZInputStream(xz(payload).inputStream()).use { input ->
                EngineArchiveLayout.extractTar(input, staging, "arm64-v8a")
            }
        }
        assertEquals(4, result.files)
        assertEquals(("library".length + "rc".length + "share".length + "fonts".length).toLong(), result.bytes)
        assertTrue(File(root, "staging/lib/liba.so").isFile)
        assertTrue(File(root, "staging/program/fundamentalrc").isFile)
        assertTrue(File(root, "staging/share/config/registry.xcd").isFile)
        assertTrue(File(root, "staging/etc/fonts/fonts.conf").isFile)
        assertFalse(File(root, "staging/lib/libskip.so").exists())
        assertFalse(File(root, "staging/unknown/file").exists())
        root.deleteRecursively()
    }

    @Test
    fun rejectsPathTraversalInsteadOfWritingOutsideRoot() {
        val root = tempDir()
        val payload = tar(listOf("program/../../escape.txt" to "x".toByteArray()))
        val error = runCatching {
            val staging = OfficeEngineStore.resetStaging(root)
            XZInputStream(xz(payload).inputStream()).use { EngineArchiveLayout.extractTar(it, staging, "arm64-v8a") }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertFalse(File(root, "escape.txt").exists())
        assertFalse(File(root.parentFile, "escape.txt").exists())
        root.deleteRecursively()
    }

    @Test
    fun rejectsTreeLargerThanBudget() {
        val root = tempDir()
        val payload = tar(listOf("arm64-v8a/libbig.so" to ByteArray(64)))
        val error = runCatching {
            val staging = OfficeEngineStore.resetStaging(root)
            XZInputStream(xz(payload).inputStream()).use {
                EngineArchiveLayout.extractTar(it, staging, "arm64-v8a", maxBytes = 32)
            }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        root.deleteRecursively()
    }

    @Test
    fun rejectsTruncatedStream() {
        val root = tempDir()
        val payload = tar(listOf("arm64-v8a/liba.so" to "library".toByteArray()))
        val compressed = xz(payload)
        val truncated = compressed.copyOf(compressed.size / 2)
        val error = runCatching {
            val staging = OfficeEngineStore.resetStaging(root)
            XZInputStream(truncated.inputStream()).use {
                EngineArchiveLayout.extractTar(it, staging, "arm64-v8a")
            }
        }.exceptionOrNull()
        assertNotNull(error)
        root.deleteRecursively()
    }

    @Test
    fun emptyArchiveWritesNothing() {
        val root = tempDir()
        val result = runCatching {
            val staging = OfficeEngineStore.resetStaging(root)
            xz(ByteArray(0)).inputStream().use { EngineArchiveLayout.extractTar(it, staging, "arm64-v8a") }
        }.getOrNull()
        assertNotNull(result)
        assertEquals(0, result!!.files)
        assertEquals(0L, result.bytes)
        root.deleteRecursively()
    }

    @Test
    fun pinnedExtractSizeMatchesMeasuredBudget() {
        // Measured from the pinned arm64 bundle; guards the preflight constant from drifting.
        assertEquals(237_430_557L, OfficeEngineStateMapper.EXTRACTED_ENGINE_BYTES)
        assertTrue(OfficeEngineStateMapper.EXTRACTION_WORKING_BYTES > OfficeEngineStateMapper.EXTRACTED_ENGINE_BYTES)
    }

    @Test
    fun architectureCheckAcceptsThePackagesRealElfBeforeExtraction() {
        val payload = tar(
            listOf(
                "arm64-v8a/libc++_shared.so" to elf(EngineAbi.ARM64_V8A),
                "arm64-v8a/liblo-native-code.so" to elf(EngineAbi.ARM64_V8A),
            )
        )
        XZInputStream(xz(payload).inputStream()).use {
            EngineArchiveLayout.verifyArchitecture(it, "arm64-v8a")
        }
        Unit
    }

    @Test
    fun architectureCheckRejectsACompatibleDirectoryWithWrongElf() {
        val payload = tar(
            listOf(
                "arm64-v8a/libc++_shared.so" to elf(EngineAbi.ARM64_V8A),
                "arm64-v8a/liblo-native-code.so" to elf(EngineAbi.ARMEABI_V7A),
            )
        )
        val error = runCatching {
            XZInputStream(xz(payload).inputStream()).use {
                EngineArchiveLayout.verifyArchitecture(it, "arm64-v8a")
            }
        }.exceptionOrNull()
        assertTrue(error is OfficeEngineInstallException)
        assertEquals(
            OfficeEngineFailure.WRONG_ARCHITECTURE,
            (error as OfficeEngineInstallException).failure,
        )
    }

    @Test
    fun architectureCheckRejectsAPackageMissingRequiredLibraries() {
        val payload = tar(listOf("arm64-v8a/liblo-native-code.so" to elf(EngineAbi.ARM64_V8A)))
        val error = runCatching {
            XZInputStream(xz(payload).inputStream()).use {
                EngineArchiveLayout.verifyArchitecture(it, "arm64-v8a")
            }
        }.exceptionOrNull()
        assertTrue(error is OfficeEngineInstallException)
        assertEquals(
            OfficeEngineFailure.VERIFICATION,
            (error as OfficeEngineInstallException).failure,
        )
    }

    private fun elf(abi: EngineAbi, size: Int = 64): ByteArray {
        val b = ByteArray(size)
        b[0] = 0x7F
        b[1] = 'E'.code.toByte()
        b[2] = 'L'.code.toByte()
        b[3] = 'F'.code.toByte()
        b[4] = abi.elfClass.toByte()
        b[5] = 1
        b[18] = (abi.elfMachine and 0xFF).toByte()
        b[19] = ((abi.elfMachine shr 8) and 0xFF).toByte()
        return b
    }

    private fun xz(tar: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        XZOutputStream(out, LZMA2Options(0)).use { it.write(tar) }
        return out.toByteArray()
    }

    /** Minimal ustar writer; the extractor only needs name, size and type. */
    private fun tar(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, data) in entries) {
            val header = ByteArray(512)
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
            val size = "%011o".format(data.size).toByteArray(Charsets.US_ASCII)
            System.arraycopy(size, 0, header, 124, size.size)
            header[156] = '0'.code.toByte()
            "ustar".toByteArray(Charsets.US_ASCII).copyInto(header, 257)
            "00".toByteArray(Charsets.US_ASCII).copyInto(header, 263)
            out.write(header)
            out.write(data)
            val pad = (512 - (data.size % 512)) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }
        out.write(ByteArray(1024))
        return out.toByteArray()
    }
}
