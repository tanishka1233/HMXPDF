package com.hmx.pdf.office

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.app.ActivityManager
import android.os.Build
import android.os.StatFs
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hmx.pdf.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Downloads, verifies and installs the Office engine (shared by all distribution flavors).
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
        const val KEY_ERROR = "error"
        const val PHASE_DOWNLOAD = "download"
        const val PHASE_VERIFY = "verify"
        const val PHASE_INSTALL = "install"

        private const val CHANNEL_ID = "office_engine"
        private const val NOTIFICATION_ID = 0x0FF1CE
        private const val BUFFER = 1 shl 16
        private const val TAG = "OfficeEngineInstall"
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val bundle = OfficeEngineManifest.bundleForDevice()
            ?: return@withContext failed(R.string.office_engine_error_unsupported_architecture)
        var phase = PHASE_DOWNLOAD
        try {
            setForeground(foregroundInfo(0, bundle.sizeBytes, indeterminate = true, installing = false))
            checkInstallResources(
                bundle,
                alreadyDownloadedBytes = File(
                    OfficeEngineStore.downloadDir(applicationContext),
                    "${bundle.sha256}.part"
                ).length().coerceAtMost(bundle.sizeBytes)
            )
            val archive = download(bundle)
            phase = PHASE_INSTALL
            setProgress(workDataOf(KEY_PHASE to PHASE_INSTALL))
            setForeground(foregroundInfo(0, 0, indeterminate = true, installing = true))
            install(archive, bundle)
            archive.delete()
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            cleanupStaging()
            Log.i(TAG, "install_interrupted abi=${bundle.abi}")
            throw e
        } catch (e: OutOfMemoryError) {
            cleanupStaging()
            Log.e(TAG, "install_oom phase=$phase abi=${bundle.abi}", e)
            failed(R.string.office_engine_error_runtime_memory)
        } catch (e: Exception) {
            cleanupStaging()
            val raw = e.message.orEmpty()
            val message = when {
                e is OfficeEngineInstallResourceException -> e.messageRes
                e is ArchiveVerificationFailure -> R.string.office_engine_error_archive_verification
                raw.contains("ENOSPC", true) || raw.contains("No space left", true) ->
                    R.string.office_engine_error_storage
                phase == PHASE_DOWNLOAD -> R.string.office_engine_error_download
                else -> R.string.office_engine_error_extraction
            }
            Log.e(TAG, "install_failed abi=${bundle.abi} category=$message type=${e.javaClass.simpleName}", e)
            failed(message)
        }
    }

    private suspend fun download(bundle: OfficeEngineManifest.Bundle): File {
        val dir = OfficeEngineStore.downloadDir(applicationContext).apply { mkdirs() }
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
            if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
            try {
                val code = conn.responseCode
                val append = when (code) {
                    HttpURLConnection.HTTP_PARTIAL -> true
                    HttpURLConnection.HTTP_OK -> false
                    else -> throw IOException("Download failed (HTTP $code)")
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
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            have += n
                            if (have > bundle.sizeBytes) throw IOException("Download is larger than expected")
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
        if (!OfficeEngineArchiveVerifier.matches(have, sha, bundle)) {
            part.delete()
            throw ArchiveVerificationFailure()
        }
        return part
    }

    private suspend fun install(archive: File, bundle: OfficeEngineManifest.Bundle) {
        val context = applicationContext
        checkInstallResources(bundle, alreadyDownloadedBytes = bundle.sizeBytes)
        val staging = OfficeEngineStore.resetStaging(context)
        val job = coroutineContext
        var committed = false
        try {
            val memoryLimitKiB = (bundle.xzMemoryBytes / 1024L).toInt()
            val files = XZInputStream(
                BufferedInputStream(archive.inputStream(), BUFFER),
                memoryLimitKiB
            ).use { xz ->
                EngineArchiveLayout.extractTar(
                    xz,
                    staging,
                    bundle.abi,
                    maxExpandedBytes = bundle.expandedTarBytes,
                    maxExtractedBytes = bundle.extractedFileBytes,
                    isCancelled = { !job.isActive }
                )
            }
            if (files == 0) throw IOException("Engine archive is empty")
            OfficeEngineClient.stopEngineProcess(context)
            OfficeEngineStore.commit(context, staging, bundle.abi)
            committed = true
            OfficeEngineClient.clearCache(context)
        } finally {
            // Keep resumable download data, but never leave an incomplete extraction behind.
            if (!committed) cleanupStaging()
        }
    }

    private fun checkInstallResources(
        bundle: OfficeEngineManifest.Bundle,
        alreadyDownloadedBytes: Long
    ) {
        val runtime = Runtime.getRuntime()
        val maxHeap = runtime.maxMemory()
        val totalHeap = runtime.totalMemory()
        val freeHeap = runtime.freeMemory()
        val heapHeadroom = OfficeEngineResourcePolicy.heapHeadroomBytes(
            maxMemory = maxHeap,
            totalMemory = totalHeap,
            freeMemory = freeHeap
        )
        val activityManager = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memoryInfo)
        val availableRam = if (activityManager != null) memoryInfo.availMem else Long.MAX_VALUE
        val storage = StatFs(OfficeEngineStore.root(applicationContext).apply { mkdirs() }.path).availableBytes
        val storageRequired = OfficeEngineResourcePolicy.requiredStorageBytes(
            bundle,
            alreadyDownloadedBytes = alreadyDownloadedBytes,
            existingEngineBytes = OfficeEngineStore.root(applicationContext).walkBottomUp()
                .filter {
                    it.isFile &&
                        !it.path.startsWith(OfficeEngineStore.downloadDir(applicationContext).path) &&
                        !it.path.startsWith(OfficeEngineStore.stagingDir(applicationContext).path)
                }
                .sumOf { it.length() }
        )
        Log.i(
            TAG,
            "resource_check abi=${bundle.abi} archiveBytes=${bundle.sizeBytes} " +
                "xzRequiredBytes=${bundle.xzMemoryBytes} maxHeapBytes=$maxHeap " +
                "heapHeadroomBytes=$heapHeadroom availableRamBytes=$availableRam " +
                "availableStorageBytes=$storage storageRequiredBytes=$storageRequired " +
                "sdkInt=${Build.VERSION.SDK_INT} memoryClassMb=${activityManager?.memoryClass} " +
                "largeMemoryClassMb=${activityManager?.largeMemoryClass}"
        )
        if (storage < storageRequired) throw IOException("No space left on device")
        if (!OfficeEngineResourcePolicy.hasSufficientAvailableRam(bundle, availableRam)) {
            throw OfficeEngineInstallResourceException(R.string.office_engine_error_available_ram)
        }
        if (!OfficeEngineResourcePolicy.hasSufficientHeap(
                bundle,
                maxMemory = maxHeap,
                totalMemory = totalHeap,
                freeMemory = freeHeap
            )
        ) {
            throw OfficeEngineInstallResourceException(R.string.office_engine_error_heap_limit)
        }
    }

    private fun failed(messageRes: Int): Result =
        Result.failure(workDataOf(KEY_ERROR to applicationContext.getString(messageRes)))

    private fun cleanupStaging() {
        val staging = OfficeEngineStore.stagingDir(applicationContext)
        runCatching {
            if (staging.exists() && !staging.deleteRecursively()) {
                Log.w(TAG, "staging_cleanup_incomplete")
            }
        }.onFailure {
            Log.w(TAG, "staging_cleanup_failed type=${it.javaClass.simpleName}")
        }
    }

    private class OfficeEngineInstallResourceException(val messageRes: Int) :
        IOException("Insufficient resource for verified XZ decoder")

    private class ArchiveVerificationFailure : IOException("Pinned archive verification failed")

    private fun hashInto(digest: MessageDigest, input: java.io.InputStream) {
        OfficeEngineArchiveVerifier.update(digest, input)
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
