package com.hmx.pdf.diagnostics

import kotlinx.serialization.Serializable

/**
 * One local diagnostic report. Everything here stays inside the app's private storage
 * (`files/crash-reports/`); nothing is uploaded, mailed or sent to a server.
 *
 * A report is written immediately when a problem is captured. Fatal reports are written from the
 * process that is about to die, so the next launch can ask whether to keep them. `acknowledged`
 * distinguishes a report the person has confirmed ("Send Now", which only saves locally) from one
 * that is still waiting for that decision.
 */
@Serializable
data class CrashReport(
    val schemaVersion: Int = SCHEMA_VERSION,
    /** SHA-256 of the kind, summary, message and leading stack frames; used for de-duplication. */
    val fingerprint: String,
    /** [KIND_FATAL] or [KIND_RECOVERABLE]. */
    val kind: String,
    val createdAt: Long,
    val lastSeenAt: Long,
    val occurrences: Int = 1,
    val summary: String,
    val message: String? = null,
    val stackTrace: String,
    val threadName: String? = null,
    val appVersion: String = "",
    val appVersionCode: Long = 0L,
    val androidRelease: String = "",
    val androidSdk: Int = 0,
    val deviceModel: String = "",
    /** The screen or operation that caught a recoverable problem, e.g. `quick_preview`. */
    val context: String? = null,
    val acknowledged: Boolean = false
) {
    val isFatal: Boolean get() = kind == KIND_FATAL

    companion object {
        const val SCHEMA_VERSION = 1
        const val KIND_FATAL = "fatal"
        const val KIND_RECOVERABLE = "recoverable"
    }
}
