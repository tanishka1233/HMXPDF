package com.hmx.pdf.office

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeEngineStoreTransactionTest {
    @Test
    fun successfulReinstallSwitchesToNewDirectoryBeforeRemovingOldEngine() {
        val root = Files.createTempDirectory("office-store-success").toFile()
        try {
            val old = engineDir(root, "lo-lite-2.0-arm64-v8a-old", "2.0")
            File(root, "current").writeText(old.name)
            val staging = validStaging(root)

            OfficeEngineStore.commit(root, staging, "arm64-v8a", "2.0")

            val active = OfficeEngineStore.installedDir(root)
            assertNotNull(active)
            assertNotEquals(old.name, active!!.name)
            assertEquals("2.0", File(active, ".ready").readText())
            assertTrue(old.exists().not())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failedUpdateValidationLeavesExistingEngineAndPointerUntouched() {
        val root = Files.createTempDirectory("office-store-failure").toFile()
        try {
            val old = engineDir(root, "lo-lite-2.0-arm64-v8a-old", "2.0")
            File(root, "current").writeText(old.name)
            val staging = File(root, "staging").apply { mkdirs() }
            File(staging, "program/fundamentalrc").apply {
                parentFile!!.mkdirs()
                writeText("runtime")
            }

            assertTrue(runCatching {
                OfficeEngineStore.commit(root, staging, "arm64-v8a", "2.0")
            }.isFailure)

            assertEquals(old.name, File(root, "current").readText())
            assertEquals(old.canonicalPath, OfficeEngineStore.installedDir(root)?.canonicalPath)
            assertTrue(old.exists())

            val retry = validStaging(root)
            OfficeEngineStore.commit(root, retry, "arm64-v8a", "2.0")
            assertNotEquals(old.name, OfficeEngineStore.installedDir(root)?.name)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun validStaging(root: File): File = File(root, "staging").apply {
        File(this, "lib").mkdirs()
        File(this, "lib/liblo-native-code.so").writeBytes(byteArrayOf())
        File(this, "lib/libc++_shared.so").writeBytes(byteArrayOf())
        File(this, "program").mkdirs()
        File(this, "program/fundamentalrc").writeText("runtime")
    }

    private fun engineDir(root: File, name: String, version: String): File =
        File(root, name).apply {
            File(this, "lib").mkdirs()
            File(this, "lib/liblo-native-code.so").writeBytes(byteArrayOf())
            File(this, "lib/libc++_shared.so").writeBytes(byteArrayOf())
            File(this, "program").mkdirs()
            File(this, "program/fundamentalrc").writeText("runtime")
            File(this, ".ready").writeText(version)
        }
}
