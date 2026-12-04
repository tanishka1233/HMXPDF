package com.hmx.pdf.office

import androidx.work.Data
import androidx.work.WorkInfo

/**
 * Best-effort usability level of the device's default network, probed at mapping time by
 * [DownloadOfficeEngineInstaller]. WorkManager does not expose which constraint deferred a
 * pending row, so pending states are labelled from this probe plus a storage preflight.
 */
enum class OfficeEngineConnectivity { UNKNOWN, NONE, UNVALIDATED, VALIDATED }

/**
 * Honest state labels for WorkManager rows (pure function: unit-tested on the JVM).
 *
 * Never labels a pending (`ENQUEUED`/`BLOCKED`) row "Waiting for network" unless the app's
 * own connectivity probe says the network is unusable — the former behaviour was the
 * "Waiting for network" bug documented in docs/HMXPDF_OFFICE_ENGINE_DOWNLOAD_AUDIT.md.
 *
 * Pending rows: no network or an unvalidated one → Waiting for network; not enough
 * free space (from the visible preflight) → Insufficient storage; otherwise → Queued: the
 * OS scheduler (battery rules, Doze, backoff or an imminent start) owns when the row runs,
 * and WorkManager does not expose which constraint is responsible.
 */
object OfficeEngineStateMapper {

    /**
     * Actual extracted engine tree for the pinned arm64 bundle, measured with `xz -dc | tar -x`
     * (1,773 files, 237,430,557 bytes). The previous 256 MiB guess was close but not a verified
     * number; keeping the measurement in the budget means the visible preflight cannot pass and
     * then discover mid-extract that the disk is short.
     */
    const val EXTRACTED_ENGINE_BYTES = 237_430_557L

    /** Filesystem block overhead, relocation patching and the atomic rename. */
    const val INSTALL_HEADROOM_BYTES = 32L * 1024 * 1024

    /** Disk space the arm64-v8a install needs beyond the remaining download (default). */
    const val EXTRACTION_WORKING_BYTES = EXTRACTED_ENGINE_BYTES + INSTALL_HEADROOM_BYTES

    /** Extraction working set for a package with [extractedBytes] of mapped files. */
    fun extractionWorkingBytes(extractedBytes: Long = EXTRACTED_ENGINE_BYTES): Long =
        extractedBytes + INSTALL_HEADROOM_BYTES

    /**
     * Free bytes needed to finish the install: whatever is left to download of the archive
     * plus the extraction working set, plus files that must coexist (a previously installed
     * engine stays until [OfficeEngineStore.commit] swaps atomically). Pure function; tests
     * cover the arithmetic, the free-space comparison happens at the call site against
     * `StatFs.availableBytes`.
     */
    fun requiredFreeBytes(
        archiveBytes: Long,
        alreadyHaveBytes: Long,
        existingEngineBytes: Long,
        extractedBytes: Long = EXTRACTED_ENGINE_BYTES,
    ): Long = (archiveBytes - alreadyHaveBytes).coerceAtLeast(0L) +
        extractionWorkingBytes(extractedBytes) + existingEngineBytes

    /** Required bytes when the current free space is short, or null when the install can proceed. */
    fun storageShortfall(
        freeBytes: Long,
        archiveBytes: Long,
        alreadyHaveBytes: Long,
        existingEngineBytes: Long,
        extractedBytes: Long = EXTRACTED_ENGINE_BYTES,
    ): Long? {
        val required = requiredFreeBytes(archiveBytes, alreadyHaveBytes, existingEngineBytes, extractedBytes)
        return required.takeIf { freeBytes < it }
    }

    fun map(
        state: WorkInfo.State?,
        progress: Data?,
        outputFailure: OfficeEngineFailure?,
        connectivity: OfficeEngineConnectivity,
        insufficientStorageBytes: Long?,
        startedHere: Boolean,
        installedState: OfficeEngineState,
    ): OfficeEngineState = when (state) {
        WorkInfo.State.RUNNING -> when (progress?.getString(OfficeEngineDownloadWorker.KEY_PHASE)) {
            OfficeEngineDownloadWorker.PHASE_INSTALL -> OfficeEngineState.Installing
            OfficeEngineDownloadWorker.PHASE_VERIFY -> OfficeEngineState.Verifying
            else -> {
                val total = progress?.getLong(OfficeEngineDownloadWorker.KEY_TOTAL, 0L) ?: 0L
                val done = progress?.getLong(OfficeEngineDownloadWorker.KEY_DONE, 0L) ?: 0L
                OfficeEngineState.Downloading(
                    downloaded = done,
                    total = if (total > 0) total else OfficeEngineManifest.APPROX_DOWNLOAD_BYTES,
                )
            }
        }

        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> when {
            connectivity == OfficeEngineConnectivity.NONE || connectivity == OfficeEngineConnectivity.UNVALIDATED ->
                // No usable network (a captive portal cannot reach the pinned HTTPS release;
                // if WorkManager runs the row anyway it fails fast with a clear error).
                OfficeEngineState.WaitingForNetwork
            connectivity == OfficeEngineConnectivity.UNKNOWN -> OfficeEngineState.CheckingConnection
            insufficientStorageBytes != null ->
                // Enough network, but the visibly-computed space budget is not met.
                OfficeEngineState.InsufficientStorage(insufficientStorageBytes)
            else ->
                OfficeEngineState.Queued
        }

        WorkInfo.State.FAILED -> if (startedHere) {
            OfficeEngineState.Failed(outputFailure ?: OfficeEngineFailure.UNKNOWN)
        } else {
            // A failure from before this process lifetime must not clobber the restorable
            // state (e.g. a previously hidden FAILED row after a process restart).
            installedState
        }

        // SUCCEEDED, CANCELLED, or no row yet: report the actual install state on disk.
        else -> installedState
    }
}
