package com.hmx.pdf.office

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineArchiveLayoutStreamingTest {
    @Test
    fun extractsIncrementallyAndConsumesTheWholeArchive() {
        val tar = tar("arm64-v8a/libexample.so", byteArrayOf(1, 2, 3, 4, 5))
        val root = Files.createTempDirectory("office-extract-success").toFile()
        try {
            val files = EngineArchiveLayout.extractTar(
                ByteArrayInputStream(tar),
                root,
                "arm64-v8a",
                maxExpandedBytes = tar.size.toLong(),
                maxExtractedBytes = 5L
            )
            assertEquals(1, files)
            assertEquals(5L, java.io.File(root, "lib/libexample.so").length())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsExpandedSizeMismatchAndDoesNotEscapeStaging() {
        val tar = tar("arm64-v8a/libexample.so", byteArrayOf(1, 2, 3))
        val root = Files.createTempDirectory("office-extract-bounded").toFile()
        try {
            val error = runCatching {
                EngineArchiveLayout.extractTar(
                    ByteArrayInputStream(tar),
                    root,
                    "arm64-v8a",
                    maxExpandedBytes = tar.size.toLong() - 1,
                    maxExtractedBytes = 3L
                )
            }.exceptionOrNull()
            assertTrue(error is IOException)
            assertFalse(java.io.File(root.parentFile, "example.so").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsExtractedSizeMismatchAndTruncatedTar() {
        val tar = tar("program/fundamentalrc", byteArrayOf(1, 2, 3, 4))
        val root = Files.createTempDirectory("office-extract-invalid").toFile()
        try {
            assertTrue(runCatching {
                EngineArchiveLayout.extractTar(
                    ByteArrayInputStream(tar),
                    root,
                    "arm64-v8a",
                    maxExpandedBytes = tar.size.toLong(),
                    maxExtractedBytes = 5L
                )
            }.exceptionOrNull() is IOException)

            assertTrue(runCatching {
                EngineArchiveLayout.extractTar(
                    ByteArrayInputStream(tar.copyOf(tar.size - 20)),
                    root,
                    "arm64-v8a",
                    maxExpandedBytes = tar.size.toLong(),
                    maxExtractedBytes = 4L
                )
            }.exceptionOrNull() is IOException)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsPathTraversalEntries() {
        val tar = tar("arm64-v8a/../../escape.so", byteArrayOf(1))
        val root = Files.createTempDirectory("office-extract-slip").toFile()
        try {
            assertTrue(runCatching {
                EngineArchiveLayout.extractTar(
                    ByteArrayInputStream(tar),
                    root,
                    "arm64-v8a",
                    maxExpandedBytes = tar.size.toLong(),
                    maxExtractedBytes = 1L
                )
            }.isFailure)
            assertFalse(java.io.File(root.parentFile, "escape.so").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cancellationDuringExtractionStopsBeforeFurtherFiles() {
        val tar = tar("arm64-v8a/libexample.so", ByteArray(512) { it.toByte() })
        val root = Files.createTempDirectory("office-extract-cancel").toFile()
        try {
            assertTrue(runCatching {
                EngineArchiveLayout.extractTar(
                    ByteArrayInputStream(tar),
                    root,
                    "arm64-v8a",
                    maxExpandedBytes = tar.size.toLong(),
                    maxExtractedBytes = 512L,
                    isCancelled = { true }
                )
            }.exceptionOrNull() is java.util.concurrent.CancellationException)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun tar(path: String, contents: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        val header = ByteArray(512)
        path.toByteArray().copyInto(header)
        octal(contents.size.toLong(), header, 124, 12)
        header[156] = '0'.code.toByte()
        output.write(header)
        output.write(contents)
        val padding = (512 - contents.size % 512) % 512
        output.write(ByteArray(padding))
        output.write(ByteArray(1024))
        return output.toByteArray()
    }

    private fun octal(value: Long, destination: ByteArray, offset: Int, length: Int) {
        val encoded = value.toString(8).padStart(length - 1, '0') + '\u0000'
        encoded.toByteArray().copyInto(destination, offset)
    }
}
