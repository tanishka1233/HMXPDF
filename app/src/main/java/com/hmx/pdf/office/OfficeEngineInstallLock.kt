package com.hmx.pdf.office

import android.content.Context
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock

/**
 * Cross-process guard against two installations writing the same staging directory. WorkManager's
 * unique-work name prevents duplicate rows in normal use; this file lock is the last line of
 * defence (e.g. a stale row from an older process plus a fresh enqueue, or a future caller that
 * bypasses WorkManager).
 */
internal class OfficeEngineInstallLock private constructor(
    private val file: RandomAccessFile,
    private val lock: FileLock,
) : Closeable {

    override fun close() {
        runCatching { lock.release() }
        runCatching { file.close() }
    }

    companion object {
        /** Returns null when another installation already holds the lock. */
        fun tryAcquire(context: Context): OfficeEngineInstallLock? =
            tryAcquire(OfficeEngineStore.root(context))

        internal fun tryAcquire(root: File): OfficeEngineInstallLock? {
            if (!root.exists() && !root.mkdirs()) {
                throw OfficeEngineInstallException(
                    OfficeEngineFailure.PERMISSION,
                    "Cannot create the engine directory",
                )
            }
            val file = try {
                RandomAccessFile(File(root, "install.lock"), "rw")
            } catch (e: Exception) {
                throw OfficeEngineInstallException(
                    OfficeEngineFailure.PERMISSION,
                    "Cannot open the install lock",
                    e,
                )
            }
            return try {
                val lock = file.channel.tryLock()
                if (lock == null) {
                    file.close()
                    null
                } else {
                    OfficeEngineInstallLock(file, lock)
                }
            } catch (e: Exception) {
                runCatching { file.close() }
                if (e is java.nio.channels.OverlappingFileLockException) null else throw e
            }
        }
    }
}
