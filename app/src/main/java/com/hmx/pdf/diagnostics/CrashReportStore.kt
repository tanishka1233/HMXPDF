package com.hmx.pdf.diagnostics

import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * File-backed, bounded, de-duplicating store for [CrashReport]s.
 *
 * Design rules:
 *  - everything lives under one private directory (`files/crash-reports/`);
 *  - writes are atomic (temporary file + rename), so a process death mid-write cannot leave a
 *    half-written report;
 *  - a corrupt or unreadable file is deleted and skipped, never allowed to break a launch;
 *  - the same failure (same [CrashReport.fingerprint]) updates one file and increments its
 *    occurrence count instead of growing without bound;
 *  - retention is bounded by [maxReports] and [retentionMs].
 *
 * Pure JVM: the Android half lives in [CrashDiagnostics].
 */
class CrashReportStore(
    private val root: File,
    private val maxReports: Int = DEFAULT_MAX_REPORTS,
    private val retentionMs: Long = DEFAULT_RETENTION_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Saves (or updates) one report and returns what was actually written. Never throws. */
    fun save(report: CrashReport): CrashReport = synchronized(lock) {
        val sanitized = CrashSanitizer.sanitizeReport(report)
        val directory = root
        if (!directory.isDirectory && !directory.mkdirs()) return sanitized

        pruneLocked(directory)
        val target = File(directory, fileName(sanitized.fingerprint))
        val previous = read(target)
        val now = clock()
        val merged = if (previous != null) {
            sanitized.copy(
                createdAt = previous.createdAt,
                lastSeenAt = now,
                occurrences = (previous.occurrences + 1).coerceAtMost(MAX_OCCURRENCES),
                acknowledged = false
            )
        } else {
            sanitized.copy(
                createdAt = if (sanitized.createdAt > 0L) sanitized.createdAt else now,
                lastSeenAt = now
            )
        }
        enforceCapacityLocked(directory, keep = target.name)
        writeAtomically(target, merged)
        merged
    }

    /** Newest first. Corrupt files are removed while reading. */
    fun all(): List<CrashReport> = synchronized(lock) {
        val directory = root
        if (!directory.isDirectory) return emptyList()
        pruneLocked(directory)
        val files = directory.listFiles { file -> file.isFile && file.name.endsWith(JSON_SUFFIX) }
            ?: return emptyList()
        files.mapNotNull { file ->
            val report = read(file)
            if (report == null) {
                // A partial or tampered file is not a reason to fail a launch.
                runCatching { file.delete() }
                null
            } else {
                report
            }
        }.sortedByDescending { it.lastSeenAt }
    }

    /** Reports that still need the person's keep/delete decision. */
    fun pending(): List<CrashReport> = all().filter { !it.acknowledged }

    fun acknowledge(fingerprint: String): Boolean = synchronized(lock) {
        val file = File(root, fileName(fingerprint))
        val report = read(file) ?: return false
        writeAtomically(file, report.copy(acknowledged = true))
        true
    }

    fun delete(fingerprint: String): Boolean = synchronized(lock) {
        File(root, fileName(fingerprint)).let { it.isFile && it.delete() }
    }

    fun clear() = synchronized(lock) {
        val directory = root
        if (!directory.isDirectory) return@synchronized
        directory.listFiles()?.forEach { file -> runCatching { file.delete() } }
    }

    fun count(): Int = all().size

    /** Applies the age and count limits. Safe to call on every launch. */
    fun prune() = synchronized(lock) {
        if (root.isDirectory) pruneLocked(root)
    }

    // ── internals ─────────────────────────────────────────────────────────────

    private fun pruneLocked(directory: File) {
        val now = clock()
        val files = directory.listFiles() ?: return
        files.forEach { file ->
            if (file.isFile && file.name.endsWith(TEMP_SUFFIX) &&
                now - file.lastModified() > TEMP_MAX_AGE_MS
            ) {
                runCatching { file.delete() }
            }
        }
        val reports = files.filter { it.isFile && it.name.endsWith(JSON_SUFFIX) }
        reports.forEach { file ->
            if (now - file.lastModified() > retentionMs) {
                runCatching { file.delete() }
            }
        }
    }

    private fun enforceCapacityLocked(directory: File, keep: String) {
        if (maxReports <= 0) {
            directory.listFiles { file -> file.isFile && file.name.endsWith(JSON_SUFFIX) }
                ?.forEach { runCatching { it.delete() } }
            return
        }
        val reports = directory.listFiles { file -> file.isFile && file.name.endsWith(JSON_SUFFIX) }
            ?.filterNot { it.name == keep }
            ?.sortedBy { it.lastModified() }
            ?: return
        val excess = reports.size - (maxReports - 1)
        if (excess > 0) {
            reports.take(excess).forEach { runCatching { it.delete() } }
        }
    }

    private fun read(file: File): CrashReport? {
        if (!file.isFile) return null
        return runCatching { json.decodeFromString<CrashReport>(file.readText()) }.getOrNull()
    }

    private fun writeAtomically(target: File, report: CrashReport) {
        val temp = File(target.parentFile, target.name + TEMP_SUFFIX)
        runCatching {
            temp.writeText(json.encodeToString(report))
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }.onFailure {
            runCatching { temp.delete() }
        }
    }

    private fun fileName(fingerprint: String): String {
        val safe = fingerprint.filter { it.isLetterOrDigit() }.take(64).ifEmpty { "unknown" }
        return "crash-$safe$JSON_SUFFIX"
    }

    companion object {
        const val DEFAULT_MAX_REPORTS = 20
        const val DEFAULT_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
        private const val MAX_OCCURRENCES = 99
        private const val TEMP_MAX_AGE_MS = 60L * 60L * 1000L
        private const val JSON_SUFFIX = ".json"
        private const val TEMP_SUFFIX = ".tmp"
    }
}
