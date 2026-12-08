package com.hmx.pdf.office

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * On-disk home of the Office engine. Layout (under noBackupFilesDir, never backed up):
 *
 *   office-engine/
 *     current                  name of the active engine directory
 *     <version>-<abi>-<install-id>/ engine directory = LibreOfficeKit's $APP_DATA_DIR
 *       .ready                 written last; the directory is valid only if present
 *       lib/  program/  share/  etc/  user/  cache/ (created by LibreOffice)
 *     staging/                 an install in progress; renamed into place atomically
 *     download/                resumable download parts (foss)
 *
 * Installs never touch the active engine until the new one is complete: [commit] renames the
 * finished staging directory into place, flips `current`, and only then deletes old versions.
 */
object OfficeEngineStore {

    private const val READY = ".ready"
    private const val CURRENT = "current"

    fun root(context: Context): File = File(context.applicationContext.noBackupFilesDir, "office-engine")

    fun stagingDir(context: Context): File = File(root(context), "staging")

    fun downloadDir(context: Context): File = File(root(context), "download")

    /** The active, complete engine directory, or null when no engine is installed. */
    fun installedDir(context: Context): File? = installedDir(root(context))

    internal fun installedDir(root: File): File? {
        val name = runCatching { File(root, CURRENT).readText().trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() && !it.contains('/') } ?: return null
        val dir = File(root, name)
        val ok = File(dir, READY).isFile &&
            File(dir, "lib/liblo-native-code.so").isFile &&
            File(dir, "lib/libc++_shared.so").isFile &&
            File(dir, "program/fundamentalrc").isFile
        return if (ok) dir else null
    }

    fun isInstalled(context: Context): Boolean = installedDir(context) != null

    /** Engine version of the installed engine (see [OfficeEngineManifest.VERSION]). */
    fun installedVersion(context: Context): String? =
        installedDir(context)?.let { runCatching { File(it, READY).readText().trim() }.getOrNull() }

    fun sizeOnDisk(context: Context): Long = root(context).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Fresh, empty staging directory. */
    fun resetStaging(context: Context): File {
        val staging = stagingDir(context)
        if (staging.exists() && !staging.deleteRecursively()) {
            throw IOException("Cannot clean extraction staging")
        }
        if (!staging.mkdirs() && !staging.isDirectory) {
            throw IOException("Cannot create extraction staging")
        }
        return staging
    }

    /**
     * Finalises a fully extracted staging directory as the active engine: relocates hard-coded
     * paths, validates, marks ready, swaps it in atomically and removes every older version.
     */
    @Synchronized
    fun commit(context: Context, staging: File, abi: String) {
        commit(root(context), staging, abi, OfficeEngineManifest.VERSION, OfficeEngineManifest.RELOCATE_FROM)
    }

    @Synchronized
    internal fun commit(
        root: File,
        staging: File,
        abi: String,
        version: String,
        relocateFrom: String = OfficeEngineManifest.RELOCATE_FROM
    ) {
        val lib = File(staging, "lib")
        for (required in listOf("liblo-native-code.so", "libc++_shared.so")) {
            if (!File(lib, required).isFile) throw IOException("Engine bundle is missing $required")
        }
        if (!File(staging, "program/fundamentalrc").isFile) throw IOException("Engine bundle is missing its runtime")
        OfficeEngineRelocation.patchLibraries(lib, relocateFrom)
        File(staging, READY).writeText(version)

        // Every install gets a fresh directory. Never rename/delete the active directory before
        // the new one is ready and the `current` pointer has been atomically switched.
        val name = "$version-$abi-${System.nanoTime()}"
        val target = File(root, name)
        if (!staging.renameTo(target)) throw IOException("Cannot activate $target")
        val tmp = File(root, "$CURRENT-${System.nanoTime()}.tmp")
        try {
            tmp.writeText(name)
            if (!tmp.renameTo(File(root, CURRENT))) throw IOException("Cannot switch engine version")
        } catch (e: Exception) {
            tmp.delete()
            target.deleteRecursively()
            throw e
        }

        root.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name != name && f.name != "download" && f.name != "staging") {
                f.deleteRecursively()
            }
        }
    }

    /** Removes every trace of the engine, including partial downloads. */
    @Synchronized
    fun delete(context: Context) {
        root(context).deleteRecursively()
    }
}
