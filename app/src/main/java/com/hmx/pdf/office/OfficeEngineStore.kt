package com.hmx.pdf.office

import android.content.Context
import android.os.StatFs
import java.io.File

/**
 * On-disk home of the Office engine. Layout (under noBackupFilesDir, never backed up):
 *
 *   office-engine/
 *     current                  name of the active engine directory
 *     <version>-<abi>-<id>/     engine directory = LibreOfficeKit's $APP_DATA_DIR
 *       .ready                 written last; the directory is valid only if present
 *       lib/  program/  share/  etc/  user/  cache/ (created by LibreOffice)
 *     staging/                 an install in progress; renamed into place atomically
 *     download/                resumable download parts
 *     install.lock             cross-process install guard
 *
 * Installs never touch the active engine until the new one is complete: [commit] validates the
 * staging tree, renames it to a fresh unique directory, writes the new `current`, and only then
 * deletes older versions. A failure at any earlier point leaves the previous engine untouched.
 */
object OfficeEngineStore {

    private const val READY = ".ready"
    private const val ABI = ".abi"
    private const val CURRENT = "current"

    private val CORE_FILES = listOf(
        "lib/liblo-native-code.so",
        "lib/libc++_shared.so",
        "program/fundamentalrc",
    )

    fun root(context: Context): File = File(context.applicationContext.noBackupFilesDir, "office-engine")

    fun stagingDir(context: Context): File = File(root(context), "staging")

    fun downloadDir(context: Context): File = File(root(context), "download")

    /** Free bytes on the volume that holds the engine, or [Long.MAX_VALUE] when unmeasurable. */
    fun availableBytes(context: Context): Long = try {
        StatFs(root(context).apply { mkdirs() }.path).availableBytes
    } catch (e: Exception) {
        // Unmeasurable space never blocks the UI; the worker still fails visibly with STORAGE
        // if the write itself runs out of room.
        Long.MAX_VALUE
    }

    /**
     * The active, complete engine directory, or null when no engine is installed or the
     * installed tree belongs to another process ABI (e.g. after an app-ABI change). Rejecting
     * the mismatch here means the UI offers the correct download instead of advertising an
     * engine this process cannot load.
     */
    fun installedDir(context: Context): File? =
        installedDir(root(context), OfficeEngineManifest.processAbi())

    internal fun installedDir(root: File, expectedAbi: String? = null): File? {
        val name = runCatching { File(root, CURRENT).readText().trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() && !it.contains('/') } ?: return null
        val dir = File(root, name)
        if (!verifyEngineDir(dir)) return null
        if (expectedAbi != null) {
            val recorded = runCatching { File(dir, ABI).readText().trim() }.getOrNull()
            if (recorded != null && recorded != expectedAbi) return null
        }
        return dir
    }

    /** ABI recorded at activation, or null for a legacy install without the marker. */
    fun installedAbi(context: Context): String? =
        installedDir(context)?.let { runCatching { File(it, ABI).readText().trim() }.getOrNull() }

    /** Structural validation shared by activation and the post-install check. */
    internal fun verifyEngineDir(dir: File): Boolean =
        File(dir, READY).isFile &&
            CORE_FILES.all { File(dir, it).isFile && File(dir, it).length() > 0L }

    private fun hasCoreFiles(dir: File): Boolean =
        CORE_FILES.all { File(dir, it).isFile && File(dir, it).length() > 0L }

    fun isInstalled(context: Context): Boolean = installedDir(context) != null

    /** Engine version of the installed engine (see [OfficeEngineManifest.VERSION]). */
    fun installedVersion(context: Context): String? =
        installedDir(context)?.let { runCatching { File(it, READY).readText().trim() }.getOrNull() }

    fun sizeOnDisk(context: Context): Long = root(context).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Fresh, empty staging directory. */
    fun resetStaging(context: Context): File = resetStaging(root(context))

    internal fun resetStaging(root: File): File {
        if (!root.exists() && !root.mkdirs()) {
            throw OfficeEngineInstallException(OfficeEngineFailure.PERMISSION, "Cannot create the engine directory")
        }
        // Remove trees left by an interrupted activation or an older version, but never the
        // engine `current` still points at and never the resumable download directory.
        val active = installedDir(root)?.name
        root.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name != "download" && f.name != "staging" && f.name != active) {
                f.deleteRecursively()
            }
        }
        val staging = File(root, "staging")
        staging.deleteRecursively()
        if (!staging.mkdirs()) {
            throw OfficeEngineInstallException(OfficeEngineFailure.PERMISSION, "Cannot create the staging directory")
        }
        return staging
    }

    /**
     * Finalises a fully extracted staging directory as the active engine: relocates hard-coded
     * paths, validates, marks ready, swaps it in with a unique name, and only after `current`
     * points at it removes every older version.
     */
    @Synchronized
    fun commit(context: Context, staging: File, abi: String) {
        commitInto(root(context), staging, abi)
    }

    internal fun commitInto(root: File, staging: File, abi: String) {
        if (!hasCoreFiles(staging)) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.VERIFICATION,
                "Engine bundle is missing required runtime files",
            )
        }
        // A matching ABI directory name is not proof: inspect the actual ELF headers before the
        // tree can become active. This is the last gate before anything is loaded.
        EngineElf.verify(File(staging, "lib/liblo-native-code.so"), abi)
        EngineElf.verify(File(staging, "lib/libc++_shared.so"), abi)
        OfficeEngineRelocation.patchLibraries(File(staging, "lib"), OfficeEngineManifest.RELOCATE_FROM)
        File(staging, ABI).writeText(abi)
        File(staging, READY).writeText(OfficeEngineManifest.VERSION)
        if (!verifyEngineDir(staging)) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.VERIFICATION,
                "Engine bundle failed verification",
            )
        }

        if (!root.exists() && !root.mkdirs()) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.PERMISSION,
                "Cannot create the engine directory",
            )
        }
        // A unique name means the active directory is never renamed or deleted before the new
        // engine is fully in place. `current` stays on the old engine until the final rename.
        val name = "${OfficeEngineManifest.VERSION}-$abi-${System.nanoTime()}"
        val target = File(root, name)
        if (!staging.renameTo(target)) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.EXTRACTION,
                "Cannot activate the extracted engine",
            )
        }
        try {
            val tmp = File(root, "$CURRENT.tmp")
            tmp.writeText(name)
            if (!tmp.renameTo(File(root, CURRENT))) {
                throw OfficeEngineInstallException(
                    OfficeEngineFailure.PERMISSION,
                    "Cannot switch the active engine",
                )
            }
        } catch (t: Throwable) {
            // The old `current` is still intact; drop the not-yet-active copy.
            target.deleteRecursively()
            throw t
        }

        root.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name != name && f.name != "download") f.deleteRecursively()
        }
    }

    /** Removes every trace of the engine, including partial downloads. */
    @Synchronized
    fun delete(context: Context) {
        root(context).deleteRecursively()
    }
}
