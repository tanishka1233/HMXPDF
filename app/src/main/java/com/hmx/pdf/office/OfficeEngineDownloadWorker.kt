package com.hmx.pdf.office

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hmx.pdf.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.tukaani.xz.CorruptedInputException
import org.tukaani.xz.MemoryLimitException
import org.tukaani.xz.UnsupportedOptionsException
import org.tukaani.xz.XZFormatException
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Downloads, verifies and installs the Office engine (shared by all distribution flavors).
 *
 * Failure handling is deliberately split by cause:
 *  - free storage is checked with `StatFs` before download and again before extraction;
 *  - the xz dictionary needs a real heap ceiling (see [OfficeEngineMemory]), which is why the
 *    Play/staging flavor requests `largeHeap`;
 *  - every other exception is classified by [OfficeEngineErrors] and only a stable enum name is
 *    stored in WorkManager output, so the UI never renders paths or raw exception text.
 *
 * The previous working engine is never touched until [OfficeEngineStore.commit] has a fully
 * extracted, relocated, validated tree.
 *
 * @SuppressLint("SpecifyForegroundServiceType") - WorkManager creates foreground service internally,
 * which lint cannot verify in manifest since service is created dynamically by WorkManager.
 */
@SuppressLint("SpecifyForegroundServiceType")
class OfficeEngineDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    companion object {
        const val UNIQUE_NAME = "office-engine-install"
        const val KEY_PHASE = "phase"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_ERROR_CODE = "errorCode"
        const val PHASE_DOWNLOAD = "download"
        const val PHASE_VERIFY = "verify"
        const val PHASE_INSTALL = "install"

        private const val CHANNEL_ID = "office_engine"
        private const val NOTIFICATION_ID = 0x0FF1CE
        private const val BUFFER = 1 shl 16

        /** Allowance beyond the measured tree; blocks a pathological archive without lying. */
        private const val MAX_EXTRACT_OVERHEAD = 16L * 1024 * 1024

        /** Decoder limit headroom above the package's `xz --list` working set. */
        private const val XZ_LIMIT_HEADROOM_KIB = 16 * 1024
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val bundle = OfficeEngineManifest.bundleForDevice()
            ?: return@withContext error(OfficeEngineFailure.UNSUPPORTED_DEVICE)
        try {
            runCatching {
                setForeground(foregroundInfo(0, bundle.sizeBytes, indeterminate = true, installing = false))
            }
            val lock = OfficeEngineInstallLock.tryAcquire(applicationContext)
                ?: return@withContext error(OfficeEngineFailure.ALREADY_RUNNING)
            lock.use {
                try {
                    val archive = download(bundle)
                    setProgress(workDataOf(KEY_PHASE to PHASE_INSTALL))
                    runCatching {
                        setForeground(foregroundInfo(0, 0, indeterminate = true, installing = true))
                    }
                    install(archive, bundle)
                    archive.delete()
                    Result.success()
                } catch (e: CancellationException) {
                    // Partial staging is never resumed; the archive stays for a fast retry.
                    cleanupStaging()
                    throw e
                } catch (e: OutOfMemoryError) {
                    cleanupStaging()
                    error(OfficeEngineFailure.MEMORY)
                } catch (e: Exception) {
                    cleanupStaging()
                    error(OfficeEngineErrors.classify(e))
                }
            }
        } catch (e: CancellationException) {
            cleanupStaging()
            throw e
        } catch (e: OutOfMemoryError) {
            cleanupStaging()
            error(OfficeEngineFailure.MEMORY)
        } catch (e: Exception) {
            cleanupStaging()
            error(OfficeEngineErrors.classify(e))
        }
    }

    private fun error(failure: OfficeEngineFailure): Result =
        Result.failure(workDataOf(KEY_ERROR_CODE to failure.name))

    private fun cleanupStaging() {
        runCatching { OfficeEngineStore.stagingDir(applicationContext).deleteRecursively() }
    }

    private suspend fun download(bundle: OfficeEngineManifest.Bundle): File {
        val dir = OfficeEngineStore.downloadDir(applicationContext)
        if (!dir.exists() && !dir.mkdirs()) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.PERMISSION,
                "Cannot create the download directory",
            )
        }
        // Drop parts of other versions/ABIs.
        dir.listFiles()?.filter { !it.name.startsWith(bundle.sha256) }?.forEach { it.delete() }
        val part = File(dir, "${bundle.sha256}.part")
        val digest = MessageDigest.getInstance("SHA-256")

        if (part.length() > bundle.sizeBytes) part.delete()
        var have = part.length()
        if (have > 0) part.inputStream().use { input -> hashInto(digest, input) }

        if (have < bundle.sizeBytes) {
            val conn = URL(bundle.url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            // Byte ranges must address the archive bytes, not a compressed transfer.
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            try {
                val code = conn.responseCode
                val append = when (code) {
                    HttpURLConnection.HTTP_PARTIAL -> true
                    HttpURLConnection.HTTP_OK -> false
                    416 -> {
                        // Requested range not satisfiable: the partial file is unusable.
                        part.delete()
                        throw OfficeEngineInstallException(
                            OfficeEngineFailure.DOWNLOAD_INCOMPLETE,
                            "Cannot resume the download",
                        )
                    }
                    else -> throw OfficeEngineInstallException(
                        OfficeEngineFailure.NETWORK,
                        "Download failed (HTTP $code)",
                    )
                }
                val expected = if (append) bundle.sizeBytes - have else bundle.sizeBytes
                // getContentLengthLong() is API 24; the archive is far below Int range.
                val declared = conn.contentLength.toLong()
                if (declared > 0 && declared != expected) {
                    part.delete()
                    throw OfficeEngineInstallException(
                        OfficeEngineFailure.DOWNLOAD_INCOMPLETE,
                        "Download is not the expected size",
                    )
                }
                if (!append) {
                    // Server ignored the range: start over.
                    have = 0
                    digest.reset()
                }
                BufferedInputStream(conn.inputStream, BUFFER).use { input ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(BUFFER)
                        var lastReport = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (have + n > bundle.sizeBytes) {
                                throw OfficeEngineInstallException(
                                    OfficeEngineFailure.DOWNLOAD_INCOMPLETE,
                                    "Download is larger than expected",
                                )
                            }
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            have += n
                            if (have - lastReport >= 512 * 1024 || have == bundle.sizeBytes) {
                                lastReport = have
                                setProgress(workDataOf(KEY_PHASE to PHASE_DOWNLOAD, KEY_DONE to have, KEY_TOTAL to bundle.sizeBytes))
                                notificationManager.notify(
                                    NOTIFICATION_ID,
                                    notification(have, bundle.sizeBytes, indeterminate = false, installing = false)
                                )
                            }
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
        }

        // Archive bytes are all on disk (downloaded now or resumed); expose the pinned
        // SHA-256 + size verification as its own phase before unpacking.
        setProgress(workDataOf(KEY_PHASE to PHASE_VERIFY))
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        try {
            OfficeEngineArchiveVerifier.verify(have, bundle.sizeBytes, sha, bundle.sha256)
        } catch (e: OfficeEngineInstallException) {
            part.delete()
            throw e
        }
        return part
    }

    private suspend fun install(archive: File, bundle: OfficeEngineManifest.Bundle) {
        val context = applicationContext
        // heap ceiling vs this package's decoder dictionary (arm64: 257 MiB, armv7: 193 MiB)
        if (!OfficeEngineMemory.canAttempt(Runtime.getRuntime().maxMemory(), bundle.decoderBytes)) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.MEMORY,
                "The process heap is too small for the archive dictionary",
            )
        }
        // Verify the archive's real ELF architecture before writing any file. A matching ABI
        // directory name is not enough: the bytes must be for this package's ABI.
        verifyArchiveArchitecture(archive, bundle)
        val staging = OfficeEngineStore.resetStaging(context)
        val free = OfficeEngineStore.availableBytes(context)
        val required = OfficeEngineStateMapper.extractionWorkingBytes(bundle.extractedBytes)
        if (free < required) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.STORAGE,
                "Not enough free storage to unpack the engine",
            )
        }
        val job = coroutineContext
        val maxBytes = bundle.extractedBytes + MAX_EXTRACT_OVERHEAD
        val result = try {
            XZInputStream(
                BufferedInputStream(archive.inputStream(), BUFFER),
                xzLimitKib(bundle),
            ).use { xz ->
                EngineArchiveLayout.extractTar(xz, staging, bundle.abi, maxBytes) { !job.isActive }
            }
        } catch (e: OutOfMemoryError) {
            throw OfficeEngineInstallException(OfficeEngineFailure.MEMORY, "Out of memory while unpacking", e)
        } catch (e: MemoryLimitException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.MEMORY, "Decoder memory limit exceeded", e)
        } catch (e: XZFormatException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Unsupported xz archive", e)
        } catch (e: CorruptedInputException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Corrupted xz archive", e)
        } catch (e: UnsupportedOptionsException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Unsupported xz options", e)
        }
        if (result.files == 0 || result.bytes == 0L) {
            throw OfficeEngineInstallException(OfficeEngineFailure.VERIFICATION, "Engine archive is empty")
        }
        OfficeEngineClient.stopEngineProcess(context)
        OfficeEngineStore.commit(context, staging, bundle.abi)
        OfficeEngineClient.clearCache(context)
    }

    /** Cheap pre-extraction scan: reads tar headers only, never writes to disk. */
    private fun verifyArchiveArchitecture(archive: File, bundle: OfficeEngineManifest.Bundle) {
        try {
            XZInputStream(
                BufferedInputStream(archive.inputStream(), BUFFER),
                xzLimitKib(bundle),
            ).use { xz ->
                EngineArchiveLayout.verifyArchitecture(xz, bundle.abi)
            }
        } catch (e: OutOfMemoryError) {
            throw OfficeEngineInstallException(OfficeEngineFailure.MEMORY, "Out of memory while verifying", e)
        } catch (e: MemoryLimitException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.MEMORY, "Decoder memory limit exceeded", e)
        } catch (e: XZFormatException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Unsupported xz archive", e)
        } catch (e: CorruptedInputException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Corrupted xz archive", e)
        } catch (e: UnsupportedOptionsException) {
            throw OfficeEngineInstallException(OfficeEngineFailure.UNSUPPORTED_ARCHIVE, "Unsupported xz options", e)
        }
    }

    private fun xzLimitKib(bundle: OfficeEngineManifest.Bundle): Int =
        ((bundle.decoderBytes + XZ_LIMIT_HEADROOM_KIB * 1024L) / 1024L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

    private fun hashInto(digest: MessageDigest, input: java.io.InputStream) {
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }

    private fun foregroundInfo(done: Long, total: Long, indeterminate: Boolean, installing: Boolean): ForegroundInfo {
        val notification = notification(done, total, indeterminate, installing)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(done: Long, total: Long, indeterminate: Boolean, installing: Boolean): android.app.Notification {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.office_engine_notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val cancel = WorkManager.getInstance(context).createCancelPendingIntent(id)
        val max = 1000
        val progress = if (total > 0) ((done * max) / total).toInt() else 0
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.office_engine_title))
            .setContentText(
                context.getString(
                    if (installing) R.string.office_engine_installing else R.string.office_engine_downloading
                )
            )
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(max, progress, indeterminate)
            .addAction(0, context.getString(R.string.office_engine_cancel), cancel)
            .build()
    }
}
