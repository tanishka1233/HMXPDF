package com.hmx.pdf.office

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * JVM tests for the on-disk activation rules. They use a temporary root instead of Android
 * Context, so the "preserve the old engine until the new one is verified" guarantee is checked
 * directly (the old implementation renamed the active directory away before the new rename).
 */
class OfficeEngineStoreCommitTest {

    private fun tempRoot(): File = Files.createTempDirectory("hmx-engine-store").toFile()

    /** Minimal but valid ELF header for the requested ABI, so commit's binary check passes. */
    private fun elf(abi: EngineAbi, size: Int = 64): ByteArray {
        val bytes = ByteArray(size)
        bytes[0] = 0x7F
        bytes[1] = 'E'.code.toByte()
        bytes[2] = 'L'.code.toByte()
        bytes[3] = 'F'.code.toByte()
        bytes[4] = abi.elfClass.toByte()
        bytes[5] = 1 // little-endian
        bytes[18] = (abi.elfMachine and 0xFF).toByte()
        bytes[19] = ((abi.elfMachine shr 8) and 0xFF).toByte()
        return bytes
    }

    private fun fakeEngine(
        dir: File,
        abi: EngineAbi = EngineAbi.ARM64_V8A,
        includeFundamentalrc: Boolean = true,
    ): File {
        dir.mkdirs()
        File(dir, "lib").mkdirs()
        File(dir, "lib/liblo-native-code.so").writeBytes(elf(abi, 64))
        File(dir, "lib/libc++_shared.so").writeBytes(elf(abi, 32))
        if (includeFundamentalrc) {
            File(dir, "program").mkdirs()
            File(dir, "program/fundamentalrc").writeText("rc")
        }
        return dir
    }

    @Test
    fun commitActivatesNewEngineAndRemovesOldVersion() {
        val root = tempRoot()
        val old = fakeEngine(File(root, "lo-lite-1.0-arm64-v8a"))
        File(old, ".ready").writeText("lo-lite-1.0")
        File(root, "current").writeText(old.name)
        val staging = fakeEngine(File(root, "staging"))

        OfficeEngineStore.commitInto(root, staging, "arm64-v8a")

        val current = File(root, "current").readText().trim()
        assertTrue(current.startsWith(OfficeEngineManifest.VERSION))
        val active = File(root, current)
        assertTrue(OfficeEngineStore.verifyEngineDir(active))
        assertEquals(current, OfficeEngineStore.installedDir(root)?.name)
        assertEquals(OfficeEngineManifest.VERSION, File(active, ".ready").readText())
        assertFalse(old.exists())
        root.deleteRecursively()
    }

    @Test
    fun failedValidationLeavesOldEngineActive() {
        val root = tempRoot()
        val old = fakeEngine(File(root, "lo-lite-1.0-arm64-v8a"))
        File(old, ".ready").writeText("lo-lite-1.0")
        File(root, "current").writeText(old.name)
        // New tree is incomplete (no libc++_shared.so, no fundamentalrc).
        val staging = File(root, "staging")
        File(staging, "lib").mkdirs()
        File(staging, "lib/liblo-native-code.so").writeBytes(ByteArray(8))

        val error = runCatching { OfficeEngineStore.commitInto(root, staging, "arm64-v8a") }.exceptionOrNull()

        assertTrue(error is OfficeEngineInstallException)
        assertEquals(OfficeEngineFailure.VERIFICATION, (error as OfficeEngineInstallException).failure)
        assertEquals(old.name, File(root, "current").readText().trim())
        assertEquals(old.name, OfficeEngineStore.installedDir(root)?.name)
        assertTrue(old.isDirectory)
        root.deleteRecursively()
    }

    @Test
    fun missingReadyMarkerIsNotAnInstalledEngine() {
        val root = tempRoot()
        val dir = fakeEngine(File(root, "engine"))
        File(root, "current").writeText(dir.name)
        assertNull(OfficeEngineStore.installedDir(root))
        File(dir, ".ready").writeText("lo-lite-2.0")
        assertNotNull(OfficeEngineStore.installedDir(root))
        root.deleteRecursively()
    }

    @Test
    fun resetStagingCreatesRootAndClearsPartialTree() {
        val root = tempRoot()
        File(root, "staging/program").mkdirs()
        File(root, "staging/program/partial").writeText("x")
        val staging = OfficeEngineStore.resetStaging(root)
        assertTrue(staging.isDirectory)
        assertFalse(File(staging, "program").exists())
        root.deleteRecursively()
    }

    @Test
    fun installLockIsExclusiveAndReusableAfterRelease() {
        val root = tempRoot()
        val first = OfficeEngineInstallLock.tryAcquire(root)
        assertNotNull(first)
        assertNull(OfficeEngineInstallLock.tryAcquire(root))
        first!!.close()
        val second = OfficeEngineInstallLock.tryAcquire(root)
        assertNotNull(second)
        second!!.close()
        root.deleteRecursively()
    }

    @Test
    fun installLockFailsCleanlyWhenRootCannotBeCreated() {
        val file = Files.createTempFile("hmx-engine-lock", ".file").toFile()
        val error = runCatching { OfficeEngineInstallLock.tryAcquire(file) }.exceptionOrNull()
        assertTrue(error is IOException || error is SecurityException)
        file.delete()
    }

    @Test
    fun wrongArchitectureLeavesOldEngineActive() {
        val root = tempRoot()
        val old = fakeEngine(File(root, "lo-lite-1.0-arm64-v8a"))
        File(old, ".ready").writeText("lo-lite-1.0")
        File(root, "current").writeText(old.name)
        // ARM32 ELF bytes in a directory the installer is told is arm64.
        val staging = fakeEngine(File(root, "staging"), abi = EngineAbi.ARMEABI_V7A)

        val error = runCatching {
            OfficeEngineStore.commitInto(root, staging, "arm64-v8a")
        }.exceptionOrNull()

        assertTrue(error is OfficeEngineInstallException)
        assertEquals(
            OfficeEngineFailure.WRONG_ARCHITECTURE,
            (error as OfficeEngineInstallException).failure,
        )
        assertEquals(old.name, File(root, "current").readText().trim())
        assertTrue(old.isDirectory)
        root.deleteRecursively()
    }

    @Test
    fun installedDirRejectsAnEngineForAnotherProcessAbi() {
        val root = tempRoot()
        val staging = fakeEngine(File(root, "staging"), abi = EngineAbi.ARM64_V8A)
        OfficeEngineStore.commitInto(root, staging, "arm64-v8a")

        assertNotNull(OfficeEngineStore.installedDir(root, "arm64-v8a"))
        assertNull(OfficeEngineStore.installedDir(root, "armeabi-v7a"))
        root.deleteRecursively()
    }
}
