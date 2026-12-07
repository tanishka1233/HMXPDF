package com.hmx.pdf.diagnostics

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Android-facing entry point for the local crash diagnostics.
 *
 * It installs the process-wide uncaught-exception handler from [com.hmx.pdf.HmxApplication], turns
 * a [Throwable] into a sanitized [CrashReport], and delegates the fatal path to the handler that
 * was already installed so the platform still shows its normal crash flow.
 *
 * There is deliberately no network, upload, account or analytics path here.
 */
object CrashDiagnostics {

    private const val DIRECTORY_NAME = "crash-reports"

    @Volatile
    private var installed = false

    /** Guards the handler against a failure inside diagnostics itself. */
    @Volatile
    private var writing = false

    private val _revision = MutableStateFlow(0L)

    /** Increments whenever a report is written, so a visible prompt can reload its queue. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            recordFatal(app, thread, throwable)
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
        runCatching { store(app).prune() }
    }

    fun store(context: Context): CrashReportStore =
        CrashReportStore(File(context.applicationContext.filesDir, DIRECTORY_NAME))

    fun pending(context: Context): List<CrashReport> =
        runCatching { store(context).pending() }.getOrDefault(emptyList())

    fun count(context: Context): Int =
        runCatching { store(context).count() }.getOrDefault(0)

    fun acknowledge(context: Context, fingerprint: String): Boolean =
        runCatching { store(context).acknowledge(fingerprint) }
            .getOrDefault(false)
            .also { changed -> if (changed) _revision.update { it + 1 } }

    fun discard(context: Context, fingerprint: String): Boolean =
        runCatching { store(context).delete(fingerprint) }
            .getOrDefault(false)
            .also { changed -> if (changed) _revision.update { it + 1 } }

    fun clear(context: Context) {
        runCatching { store(context).clear() }
        _revision.update { it + 1 }
    }

    /** Captures a problem the app handled but could not resolve. Never throws. */
    fun reportRecoverable(context: Context, throwable: Throwable, contextLabel: String) {
        if (throwable is kotlinx.coroutines.CancellationException) return
        runCatching {
            val report = build(
                context = context.applicationContext,
                throwable = throwable,
                kind = CrashReport.KIND_RECOVERABLE,
                contextLabel = contextLabel,
                threadName = Thread.currentThread().name
            )
            store(context).save(report)
            _revision.update { it + 1 }
        }
    }

    private fun recordFatal(context: Context, thread: Thread, throwable: Throwable) {
        if (writing) return
        writing = true
        try {
            val report = build(
                context = context,
                throwable = throwable,
                kind = CrashReport.KIND_FATAL,
                contextLabel = null,
                threadName = thread.name
            )
            store(context).save(report)
        } catch (_: Throwable) {
            // A diagnostic must never replace or hide the real crash.
        } finally {
            writing = false
        }
    }

    private fun build(
        context: Context,
        throwable: Throwable,
        kind: String,
        contextLabel: String?,
        threadName: String?
    ): CrashReport {
        val summary = CrashSanitizer.sanitizeField(throwable.javaClass.name)
        val message = CrashSanitizer.sanitizeText(throwable.message)
        val stack = CrashSanitizer.sanitizeText(
            stackTraceOf(throwable),
            CrashSanitizer.MAX_STACK_LENGTH
        )
        val now = System.currentTimeMillis()
        val (versionName, versionCode) = appVersion(context)
        return CrashReport(
            fingerprint = CrashSanitizer.fingerprint(kind, summary, message, stack),
            kind = kind,
            createdAt = now,
            lastSeenAt = now,
            summary = summary,
            message = message.ifBlank { null },
            stackTrace = stack,
            threadName = threadName?.let { CrashSanitizer.sanitizeField(it) },
            appVersion = versionName,
            appVersionCode = versionCode,
            androidRelease = CrashSanitizer.sanitizeField(Build.VERSION.RELEASE),
            androidSdk = Build.VERSION.SDK_INT,
            deviceModel = CrashSanitizer.sanitizeField(Build.MODEL),
            context = contextLabel?.let { CrashSanitizer.sanitizeField(it) },
            acknowledged = false
        )
    }

    private fun stackTraceOf(throwable: Throwable): String {
        val writer = StringWriter()
        PrintWriter(writer).use { throwable.printStackTrace(it) }
        return writer.toString()
    }

    private fun appVersion(context: Context): Pair<String, Long> = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        (info.versionName ?: "") to code
    }.getOrDefault("" to 0L)
}
