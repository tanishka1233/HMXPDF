package com.hmx.pdf.utils

import java.util.Locale

/**
 * Everything a caller already knows when it asks HMXPDF to open a document.
 *
 * This is the single input to [DocumentResolver]. It deliberately does not store the resolved
 * kind, support state or viewer route: those are derived once by the resolver so preview, viewer,
 * intent parsing and the converter cannot drift apart again.
 */
data class DocumentOpenRequest(
    /** The original `content://` or `file://` address, kept verbatim. */
    val uri: String,
    /** The sender/provider MIME type, if one was supplied. Generic types are treated as no hint. */
    val mimeType: String? = null,
    /** Best-effort display name. The provider's `DISPLAY_NAME` wins when it can be read. */
    val nameHint: String? = null,
    /** `ACTION_VIEW`, `ACTION_SEND`, `ACTION_SEND_MULTIPLE`, or another caller action. */
    val sourceAction: String? = null,
    /** 1 for VIEW/SEND; the number of streams for SEND_MULTIPLE. */
    val itemCount: Int = 1
)

/** Whether the app can open the document, knows it cannot, or has no reliable signal. */
enum class DocumentStatus { SUPPORTED, UNSUPPORTED, UNKNOWN }

/** Which piece of metadata decided [ResolvedDocument.format]. */
enum class DocumentBasis { EXTENSION, MIME, NONE }

/** The existing in-app destination for a supported format. */
enum class DocumentRoute { PDF_VIEWER, DOCX_EDITOR, SPREADSHEET_VIEWER, IMAGE_EDITOR }

/**
 * The concrete source families the existing app actually knows how to open or convert.
 *
 * [WORD_OTHER], [EXCEL_OTHER] and [PRESENTATION_OTHER] are recognised Office packages that only
 * the optional Office engine can convert. They still produce an honest preview failure when that
 * engine is absent; they are never sent to an editor that does not support them.
 */
enum class DocumentFormat(
    val docKind: DocKind,
    val route: DocumentRoute,
    /** A stable MIME type for formats with one unambiguous value. */
    val mimeType: String?
) {
    PDF(
        DocKind.Pdf,
        DocumentRoute.PDF_VIEWER,
        "application/pdf"
    ),
    DOCX(
        DocKind.Word,
        DocumentRoute.DOCX_EDITOR,
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    ),
    DOC(
        DocKind.Word,
        DocumentRoute.PDF_VIEWER,
        "application/msword"
    ),
    ODT(
        DocKind.Word,
        DocumentRoute.PDF_VIEWER,
        "application/vnd.oasis.opendocument.text"
    ),
    RTF(
        DocKind.Word,
        DocumentRoute.PDF_VIEWER,
        "application/rtf"
    ),
    WORD_OTHER(
        DocKind.Other,
        DocumentRoute.PDF_VIEWER,
        null
    ),
    XLSX(
        DocKind.Excel,
        DocumentRoute.SPREADSHEET_VIEWER,
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    ),
    XLS(
        DocKind.Excel,
        DocumentRoute.SPREADSHEET_VIEWER,
        "application/vnd.ms-excel"
    ),
    EXCEL_OTHER(
        DocKind.Other,
        DocumentRoute.PDF_VIEWER,
        null
    ),
    PPTX(
        DocKind.Ppt,
        DocumentRoute.PDF_VIEWER,
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    ),
    PPT(
        DocKind.Ppt,
        DocumentRoute.PDF_VIEWER,
        "application/vnd.ms-powerpoint"
    ),
    PRESENTATION_OTHER(
        DocKind.Other,
        DocumentRoute.PDF_VIEWER,
        null
    ),
    IMAGE(
        DocKind.Image,
        DocumentRoute.IMAGE_EDITOR,
        null
    ),
    TEXT(
        DocKind.Other,
        DocumentRoute.PDF_VIEWER,
        "text/plain"
    )
}

/**
 * A deterministic record of contradictory metadata. The extension still wins, but the MIME claim
 * is kept here so callers, tests and logs can see that the file was mislabelled instead of
 * silently guessing. Either side is `null` when that side named a known unsupported binary (for
 * example a `.zip` sent as `text/plain`) rather than a concrete [DocumentFormat].
 */
data class DocumentConflict(
    val extensionFormat: DocumentFormat?,
    val mimeFormat: DocumentFormat?
)

/** The resolver's complete answer for one [DocumentOpenRequest]. */
data class ResolvedDocument(
    val request: DocumentOpenRequest,
    val format: DocumentFormat?,
    val status: DocumentStatus,
    val basis: DocumentBasis,
    val conflict: DocumentConflict? = null
) {
    /** Broad family used by existing UI filters and editor toolbars. */
    val docKind: DocKind get() = format?.docKind ?: DocKind.Other

    /** Destination for viewer routing; `null` when no format was detected. */
    val route: DocumentRoute? get() = format?.route

    /** True only for a concrete, openable/convertible format. */
    val isSupported: Boolean get() = status == DocumentStatus.SUPPORTED

    /**
     * MIME type consistent with the chosen format. This is what Recents, sharing and conversion
     * should carry when the sender supplied a conflicting or generic value.
     */
    val mimeType: String? get() = DocumentResolver.effectiveMimeType(this)
}

/**
 * The only document-classification implementation in the app.
 *
 * Precedence policy (also documented in `docs/DOCUMENT_OPENING.md`):
 *  1. A supported extension is authoritative. This matches the converter's own extension-driven
 *     paths and makes preview, viewer and conversion agree even when a provider reports a
 *     different MIME type.
 *  2. MIME is the fallback when the name has no recognised extension (for example an opaque
 *     `content://.../document/1234` URI).
 *  3. Generic metadata (`application/octet-stream`, a star/star wildcard, blank) is ignored
 *     rather than guessed.
 *  4. When both are specific and disagree, the extension wins and the disagreement is exposed as
 *     [ResolvedDocument.conflict]; it is never silently swallowed.
 *
 * The resolver is pure JVM code: no Android, disk or `ContentResolver` access.
 */
object DocumentResolver {

    private const val DOCX_MIME =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private const val XLSX_MIME =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    private const val PPTX_MIME =
        "application/vnd.openxmlformats-officedocument.presentationml.presentation"

    private val extensionToFormat: Map<String, DocumentFormat> = mapOf(
        "pdf" to DocumentFormat.PDF,
        "docx" to DocumentFormat.DOCX,
        "doc" to DocumentFormat.DOC,
        "odt" to DocumentFormat.ODT,
        "rtf" to DocumentFormat.RTF,
        "docm" to DocumentFormat.WORD_OTHER,
        "dotx" to DocumentFormat.WORD_OTHER,
        "dotm" to DocumentFormat.WORD_OTHER,
        "dot" to DocumentFormat.WORD_OTHER,
        "ott" to DocumentFormat.WORD_OTHER,
        "xlsx" to DocumentFormat.XLSX,
        "xls" to DocumentFormat.XLS,
        "xlsm" to DocumentFormat.EXCEL_OTHER,
        "xlsb" to DocumentFormat.EXCEL_OTHER,
        "xltx" to DocumentFormat.EXCEL_OTHER,
        "xltm" to DocumentFormat.EXCEL_OTHER,
        "xlt" to DocumentFormat.EXCEL_OTHER,
        "ods" to DocumentFormat.EXCEL_OTHER,
        "ots" to DocumentFormat.EXCEL_OTHER,
        "pptx" to DocumentFormat.PPTX,
        "ppt" to DocumentFormat.PPT,
        "pptm" to DocumentFormat.PRESENTATION_OTHER,
        "ppsx" to DocumentFormat.PRESENTATION_OTHER,
        "ppsm" to DocumentFormat.PRESENTATION_OTHER,
        "potx" to DocumentFormat.PRESENTATION_OTHER,
        "potm" to DocumentFormat.PRESENTATION_OTHER,
        "pps" to DocumentFormat.PRESENTATION_OTHER,
        "pot" to DocumentFormat.PRESENTATION_OTHER,
        "odg" to DocumentFormat.PRESENTATION_OTHER,
        "odp" to DocumentFormat.PRESENTATION_OTHER,
        "otp" to DocumentFormat.PRESENTATION_OTHER,
        "png" to DocumentFormat.IMAGE,
        "jpg" to DocumentFormat.IMAGE,
        "jpeg" to DocumentFormat.IMAGE,
        "webp" to DocumentFormat.IMAGE,
        "bmp" to DocumentFormat.IMAGE,
        "gif" to DocumentFormat.IMAGE,
        "heic" to DocumentFormat.IMAGE,
        "txt" to DocumentFormat.TEXT,
        "csv" to DocumentFormat.TEXT,
        "md" to DocumentFormat.TEXT,
        "log" to DocumentFormat.TEXT
    )

    private val extensionToMime: Map<String, String> = mapOf(
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to DOCX_MIME,
        "docm" to "application/vnd.ms-word.document.macroEnabled.12",
        "dotx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.template",
        "dotm" to "application/vnd.ms-word.template.macroEnabled.12",
        "dot" to "application/msword",
        "odt" to "application/vnd.oasis.opendocument.text",
        "ott" to "application/vnd.oasis.opendocument.text-template",
        "rtf" to "application/rtf",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to XLSX_MIME,
        "xlsm" to "application/vnd.ms-excel.sheet.macroEnabled.12",
        "xlsb" to "application/vnd.ms-excel.sheet.binary.macroEnabled.12",
        "xltx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
        "xltm" to "application/vnd.ms-excel.template.macroEnabled.12",
        "xlt" to "application/vnd.ms-excel",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "ots" to "application/vnd.oasis.opendocument.spreadsheet-template",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to PPTX_MIME,
        "pptm" to "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
        "ppsx" to "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
        "ppsm" to "application/vnd.ms-powerpoint.slideshow.macroEnabled.12",
        "potx" to "application/vnd.openxmlformats-officedocument.presentationml.template",
        "potm" to "application/vnd.ms-powerpoint.template.macroEnabled.12",
        "pps" to "application/vnd.ms-powerpoint",
        "pot" to "application/vnd.ms-powerpoint",
        "odg" to "application/vnd.oasis.opendocument.graphics",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "otp" to "application/vnd.oasis.opendocument.presentation-template",
        "txt" to "text/plain",
        "csv" to "text/csv",
        "md" to "text/markdown",
        "log" to "text/plain",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
        "gif" to "image/gif",
        "heic" to "image/heic"
    )

    private val exactMimeToFormat: Map<String, DocumentFormat> = mapOf(
        "application/pdf" to DocumentFormat.PDF,
        DOCX_MIME to DocumentFormat.DOCX,
        "application/msword" to DocumentFormat.DOC,
        "application/vnd.oasis.opendocument.text" to DocumentFormat.ODT,
        "application/rtf" to DocumentFormat.RTF,
        "text/rtf" to DocumentFormat.RTF,
        XLSX_MIME to DocumentFormat.XLSX,
        "application/vnd.ms-excel" to DocumentFormat.XLS,
        PPTX_MIME to DocumentFormat.PPTX,
        "application/vnd.ms-powerpoint" to DocumentFormat.PPT,
        "application/vnd.oasis.opendocument.spreadsheet" to DocumentFormat.EXCEL_OTHER,
        "application/vnd.oasis.opendocument.presentation" to DocumentFormat.PRESENTATION_OTHER,
        "application/vnd.oasis.opendocument.graphics" to DocumentFormat.PRESENTATION_OTHER
    )

    private val knownUnsupportedExtensions = setOf(
        "zip", "epub", "apk", "aab", "rar", "7z", "tar", "gz", "bz2", "xz",
        "iso", "dmg", "exe", "dll", "jar", "class", "dex", "db", "sqlite", "sqlite3"
    )

    private val knownUnsupportedMimes = setOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/epub+zip",
        "application/vnd.android.package-archive",
        "application/x-rar-compressed",
        "application/x-7z-compressed",
        "application/gzip",
        "application/x-tar",
        "application/x-msdownload"
    )

    /** The same extension rules used by preview file names: last suffix, 1–8 alphanumerics. */
    fun extensionOf(name: String?): String? {
        val n = name?.trim() ?: return null
        val dot = n.lastIndexOf('.')
        if (dot <= 0 || dot == n.lastIndex) return null
        val ext = n.substring(dot + 1).lowercase(Locale.US)
        return ext.takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) }
    }

    /** Lowercases, drops MIME parameters, and treats generic transport types as no hint. */
    fun normalizeMimeType(raw: String?): String? {
        val mime = raw?.substringBefore(';')?.trim()?.lowercase(Locale.US) ?: return null
        return mime.takeIf {
            it.isNotEmpty() &&
                it != "*/*" &&
                it != "application/octet-stream" &&
                it != "binary/octet-stream"
        }
    }

    fun formatForExtension(extension: String?): DocumentFormat? =
        extension?.lowercase(Locale.US)?.let(extensionToFormat::get)

    fun formatForMime(raw: String?): DocumentFormat? {
        val mime = normalizeMimeType(raw) ?: return null
        exactMimeToFormat[mime]?.let { return it }
        return when {
            mime.startsWith("image/") -> DocumentFormat.IMAGE
            mime.startsWith("text/") -> DocumentFormat.TEXT
            mime.contains("wordprocessingml") || mime.contains("ms-word") ->
                DocumentFormat.WORD_OTHER
            mime.contains("spreadsheetml") || mime.contains("ms-excel") ->
                DocumentFormat.EXCEL_OTHER
            mime.contains("presentationml") || mime.contains("ms-powerpoint") ->
                DocumentFormat.PRESENTATION_OTHER
            mime.contains("opendocument.text") -> DocumentFormat.ODT
            mime.contains("opendocument.spreadsheet") -> DocumentFormat.EXCEL_OTHER
            mime.contains("opendocument.presentation") -> DocumentFormat.PRESENTATION_OTHER
            else -> null
        }
    }

    fun mimeForExtension(extension: String?): String? =
        extension?.lowercase(Locale.US)?.let(extensionToMime::get)

    fun extensionForMime(mimeType: String?): String? {
        val mime = normalizeMimeType(mimeType) ?: return null
        extensionToMime.entries.firstOrNull { it.value.equals(mime, ignoreCase = true) }
            ?.let { return it.key }
        return when {
            mime.startsWith("image/") ->
                mime.substringAfter('/').takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) }
            mime.startsWith("text/") ->
                mime.substringAfter('/').takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) }
            else -> null
        }
    }

    fun resolve(request: DocumentOpenRequest): ResolvedDocument {
        val extension = extensionOf(request.nameHint)
        val extensionFormat = formatForExtension(extension)
        val extensionIsKnownBinary = extension != null && extension in knownUnsupportedExtensions
        val mime = normalizeMimeType(request.mimeType)
        val mimeFormat = formatForMime(mime)

        // Policy:
        //  - a concrete extension is authoritative;
        //  - a known archive/binary extension is authoritative too, and a contradictory MIME must
        //    not turn a .zip/.epub/.apk into a PDF or a text file;
        //  - only an unrecognised extension lets MIME fill the gap (opaque content URIs).
        val format = when {
            extensionFormat != null -> extensionFormat
            extensionIsKnownBinary -> null
            else -> mimeFormat
        }
        val basis = when {
            extensionFormat != null -> DocumentBasis.EXTENSION
            format != null -> DocumentBasis.MIME
            else -> DocumentBasis.NONE
        }
        val conflict = when {
            extensionFormat != null && mimeFormat != null && extensionFormat != mimeFormat ->
                DocumentConflict(extensionFormat, mimeFormat)
            // The extension is a known binary and the MIME claims a document: both were specific,
            // and the extension won, so record the disagreement instead of hiding it.
            extensionIsKnownBinary && mimeFormat != null ->
                DocumentConflict(null, mimeFormat)
            else -> null
        }
        val status = when {
            format != null -> DocumentStatus.SUPPORTED
            extensionIsKnownBinary -> DocumentStatus.UNSUPPORTED
            mime in knownUnsupportedMimes -> DocumentStatus.UNSUPPORTED
            else -> DocumentStatus.UNKNOWN
        }
        return ResolvedDocument(request, format, status, basis, conflict)
    }

    /**
     * The MIME type callers should carry forward. The chosen format and then the extension win
     * over a conflicting sender MIME so Recents/sharing/conversion stay consistent.
     */
    internal fun effectiveMimeType(resolved: ResolvedDocument): String? {
        val requestMime = normalizeMimeType(resolved.request.mimeType)
        val extension = extensionOf(resolved.request.nameHint)
        val extensionMime = mimeForExtension(extension)
        return when {
            // A rejected archive/binary keeps no misleading MIME to carry into Recents or share.
            resolved.format == null && extension in knownUnsupportedExtensions -> null
            resolved.format == null -> requestMime ?: extensionMime
            resolved.format == DocumentFormat.IMAGE -> extensionMime
                ?: requestMime?.takeIf { it.startsWith("image/") }
            resolved.format == DocumentFormat.TEXT -> extensionMime
                ?: requestMime?.takeIf { it.startsWith("text/") }
                ?: DocumentFormat.TEXT.mimeType
            else -> resolved.format.mimeType ?: extensionMime ?: requestMime
        }
    }
}
