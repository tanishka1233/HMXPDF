package com.hmx.pdf.diagnostics

import java.security.MessageDigest

/**
 * Removes information a diagnostic report never needs before it is written to disk: document
 * URIs, absolute file paths, e-mail addresses, token-like query values and long hex identifiers.
 * Class names, exception types and line numbers survive, which is what makes a report useful.
 *
 * Pure JVM so the redaction and de-duplication rules are covered by ordinary unit tests.
 */
internal object CrashSanitizer {

    internal const val MAX_MESSAGE_LENGTH = 600
    internal const val MAX_STACK_LENGTH = 12_000
    internal const val MAX_FIELD_LENGTH = 240

    private val uriPattern =
        Regex("""(?i)\b(content|file|android\.resource|market|https?)://\S+""")
    private val absolutePathPattern =
        Regex("""(?i)(?<![\w./-])/(?:data|storage|sdcard|proc|system|vendor|mnt|private|var|etc)/[^\s"'<>]*""")
    private val emailPattern =
        Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val secretPattern =
        Regex("""(?i)\b(token|password|passwd|pwd|secret|api[_-]?key|auth|session|credential)=([^&\s;]+)""")
    private val uuidPattern =
        Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")
    private val longHexPattern = Regex("""\b[0-9a-fA-F]{32,}\b""")
    private val documentNamePattern =
        Regex("""(?i)["']([^"']{0,200}\.(?:pdf|docx?|xlsx?|pptx?|txt|csv|md|rtf|odt|ods|odp|zip|png|jpe?g|gif))["']""")
    /**
     * A document name that appears without quotes, e.g. "Could not open Report.pdf". The name part
     * deliberately excludes `.` and `/`, so package/class names such as `com.hmx.pdf.Foo` in a
     * stack trace are never mistaken for a file and the diagnostic stays useful.
     */
    private val bareDocumentNamePattern = Regex(
        """(?i)(?<![\w./-])[A-Za-z0-9][A-Za-z0-9 _()+-]{0,100}\.""" +
            """(?:pdf|docx?|xlsx?|pptx?|txt|csv|md|rtf|odt|ods|odp|zip|png|jpe?g|gif)\b"""
    )

    /** Sanitizes free text and bounds it so a huge message cannot bloat the report. */
    fun sanitizeText(text: String?, maxLength: Int = MAX_MESSAGE_LENGTH): String {
        if (text.isNullOrEmpty()) return ""
        var value = text
        value = uriPattern.replace(value) { "${it.groupValues[1]}://…" }
        value = absolutePathPattern.replace(value, "/…")
        value = emailPattern.replace(value, "…@…")
        value = secretPattern.replace(value) { "${it.groupValues[1]}=…" }
        value = uuidPattern.replace(value, "…")
        value = longHexPattern.replace(value, "…")
        value = documentNamePattern.replace(value, "\"…\"")
        value = bareDocumentNamePattern.replace(value, "…")
        return value.take(maxLength)
    }

    /** A single-line field (class name, thread name, model): sanitized and trimmed. */
    fun sanitizeField(text: String?, maxLength: Int = MAX_FIELD_LENGTH): String =
        sanitizeText(text, maxLength).trim()

    /**
     * Stable identity for a failure: the same exception at the same top frame is one report with an
     * occurrence count, not a new file every time it happens.
     */
    fun fingerprint(
        kind: String,
        summary: String,
        message: String?,
        stackTrace: String
    ): String {
        val frames = stackTrace.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("at ") || it.startsWith("Caused by:") }
            .take(8)
            .joinToString("\n")
        val material = buildString {
            append(kind)
            append('\u0000')
            append(summary)
            append('\u0000')
            append(message.orEmpty())
            append('\u0000')
            append(frames)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /** Applies every redaction rule to a report before it reaches [CrashReportStore]. */
    fun sanitizeReport(report: CrashReport): CrashReport = report.copy(
        summary = sanitizeField(report.summary),
        message = sanitizeText(report.message, MAX_MESSAGE_LENGTH).ifBlank { null },
        stackTrace = sanitizeText(report.stackTrace, MAX_STACK_LENGTH),
        threadName = report.threadName?.let { sanitizeField(it) },
        appVersion = sanitizeField(report.appVersion),
        androidRelease = sanitizeField(report.androidRelease),
        deviceModel = sanitizeField(report.deviceModel),
        context = report.context?.let { sanitizeField(it) }
    )
}
