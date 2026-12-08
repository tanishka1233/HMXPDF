package com.hmx.pdf.engine

import android.content.Context
import android.net.Uri
import com.hmx.pdf.utils.DocumentFormat
import com.hmx.pdf.utils.DocumentOpenRequest
import com.hmx.pdf.utils.DocumentResolver
import com.hmx.pdf.utils.ResolvedDocument

/** Operations that a document engine may provide. Additive; engines need not implement every one. */
enum class DocumentEngineCapability {
    CONVERT_TO_PDF,
    RENDER_PDF_PAGES
}

/**
 * Stable, inspectable engine metadata. Priority is local to a capability: higher values are tried
 * first, and ties are ordered by [id] so registration order cannot change document handling.
 */
data class DocumentEngineDescriptor(
    val id: String,
    val displayName: String,
    val priority: Int,
    val capabilities: Set<DocumentEngineCapability>,
    val formats: Set<DocumentFormat>,
    val optional: Boolean
) {
    init {
        require(id.isNotBlank()) { "An engine id must not be blank" }
        require(displayName.isNotBlank()) { "An engine display name must not be blank" }
        require(capabilities.isNotEmpty()) { "An engine must declare at least one capability" }
        require(formats.isNotEmpty()) { "An engine must declare at least one format" }
    }
}

/** Source and resolver decision supplied consistently to every conversion adapter. */
data class DocumentEngineRequest(
    val sourceUri: Uri,
    val sourceName: String,
    val resolvedDocument: ResolvedDocument
) {
    val format: DocumentFormat? get() = resolvedDocument.format

    companion object {
        fun resolve(context: Context, sourceUri: Uri, sourceName: String): DocumentEngineRequest {
            val resolved = DocumentResolver.resolve(
                DocumentOpenRequest(
                    uri = sourceUri.toString(),
                    mimeType = context.contentResolver.getType(sourceUri),
                    nameHint = sourceName
                )
            )
            return DocumentEngineRequest(sourceUri, sourceName, resolved)
        }
    }
}

/** A conversion can explicitly decline so the registry can continue to a fallback engine. */
sealed interface DocumentEngineAttempt<out T> {
    data class Success<T>(val value: T) : DocumentEngineAttempt<T>
    data object Unsupported : DocumentEngineAttempt<Nothing>
    data class Failure(val cause: Exception) : DocumentEngineAttempt<Nothing>
}

/** Runtime adapter for one existing or future document engine. */
interface DocumentEngineAdapter {
    val descriptor: DocumentEngineDescriptor

    /** Whether this adapter can be used now (installed, enabled, ABI-compatible, etc.). */
    fun isAvailable(context: Context): Boolean

    fun convertToPdf(context: Context, request: DocumentEngineRequest): DocumentEngineAttempt<Uri>
}
