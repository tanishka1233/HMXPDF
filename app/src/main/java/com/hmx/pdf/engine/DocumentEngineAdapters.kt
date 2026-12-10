package com.hmx.pdf.engine

import android.content.Context
import android.net.Uri
import com.hmx.pdf.office.OfficeEngine
import com.hmx.pdf.utils.DocumentFormat
import com.hmx.pdf.utils.UniversalDocumentConverter

/**
 * Adapter for the existing optional LibreOfficeKit engine. Its isolated service, installer,
 * cache, timeout and preference remain owned by `com.hmx.pdf.office`; the adapter only exposes
 * conversion to the common contract.
 */
internal object LibreOfficeDocumentEngine : DocumentEngineAdapter {
    override val descriptor = DocumentEngineDescriptor(
        id = ID,
        displayName = "LibreOffice",
        priority = 100,
        capabilities = setOf(DocumentEngineCapability.CONVERT_TO_PDF),
        formats = setOf(
            DocumentFormat.DOCX, DocumentFormat.DOC, DocumentFormat.ODT, DocumentFormat.RTF,
            DocumentFormat.WORD_OTHER,
            DocumentFormat.XLSX, DocumentFormat.XLS, DocumentFormat.EXCEL_OTHER,
            DocumentFormat.PPTX, DocumentFormat.PPT, DocumentFormat.PRESENTATION_OTHER
        ),
        optional = true
    )

    override fun isAvailable(context: Context): Boolean = OfficeEngine.isActive(context)

    override fun convertToPdf(
        context: Context,
        request: DocumentEngineRequest
    ): DocumentEngineAttempt<Uri> {
        val converted = OfficeEngine.tryConvert(context, request.sourceUri, request.sourceName)
            ?: return DocumentEngineAttempt.Unsupported
        return DocumentEngineAttempt.Success(Uri.fromFile(converted))
    }

    const val ID = "libreoffice"
}

/** Adapter preserving the app's existing POI/PDF/image/text conversion paths unchanged. */
internal object BuiltInDocumentEngine : DocumentEngineAdapter {
    override val descriptor = DocumentEngineDescriptor(
        id = ID,
        displayName = "HMXPDF built-in converter",
        priority = 0,
        capabilities = setOf(DocumentEngineCapability.CONVERT_TO_PDF),
        formats = setOf(
            DocumentFormat.IMAGE, DocumentFormat.DOCX, DocumentFormat.XLSX, DocumentFormat.PPTX,
            DocumentFormat.ODT, DocumentFormat.DOC, DocumentFormat.XLS, DocumentFormat.PPT,
            DocumentFormat.RTF, DocumentFormat.TEXT
        ),
        optional = false
    )

    override fun isAvailable(context: Context): Boolean = true

    override fun convertToPdf(
        context: Context,
        request: DocumentEngineRequest
    ): DocumentEngineAttempt<Uri> = try {
        DocumentEngineAttempt.Success(
            UniversalDocumentConverter.convertWithBuiltIn(
                context,
                request.sourceUri,
                request.sourceName.lowercase(),
                request.resolvedDocument.request.mimeType.orEmpty()
            )
        )
    } catch (e: Exception) {
        DocumentEngineAttempt.Failure(e)
    }

    const val ID = "hmxpdf-builtin"
}

/**
 * Static registry: no reflection, arbitrary class loading, or network-provided plugins. Future
 * adapters are registered explicitly and must declare formats, capabilities and availability.
 */
internal object DocumentEngineRegistry {
    private val adapters: List<DocumentEngineAdapter> = listOf(
        LibreOfficeDocumentEngine,
        BuiltInDocumentEngine
    )

    init {
        require(adapters.map { it.descriptor.id }.distinct().size == adapters.size) {
            "Document engine ids must be unique"
        }
    }

    fun convertToPdf(context: Context, request: DocumentEngineRequest): Uri {
        val format = request.format
        val available = adapters.filter { adapter ->
            adapter.descriptor.capabilities.contains(DocumentEngineCapability.CONVERT_TO_PDF) &&
                runCatching { adapter.isAvailable(context) }.getOrDefault(false)
        }
        val candidates = DocumentEnginePolicy.select(
            format = format,
            capability = DocumentEngineCapability.CONVERT_TO_PDF,
            descriptors = adapters.map { it.descriptor },
            availableIds = available.mapTo(HashSet()) { it.descriptor.id }
        )
        val byId = adapters.associateBy { it.descriptor.id }
        return when (val result = DocumentEnginePolicy.firstSuccess(candidates) { descriptor ->
            val adapter = checkNotNull(byId[descriptor.id])
            try {
                adapter.convertToPdf(context, request)
            } catch (e: Exception) {
                DocumentEngineAttempt.Failure(e)
            }
        }) {
            is DocumentEngineExecution.Success -> result.value
            is DocumentEngineExecution.Failed -> {
                // Preserve the old converter's exception type/message (preview error mapping
                // depends on it) after every selected engine has had its fallback opportunity.
                throw result.failures.last().second
            }
            DocumentEngineExecution.NoEngine ->
                throw UniversalDocumentConverter.UnsupportedDocumentException(
                    request.sourceName.lowercase().ifBlank { format?.name ?: "unrecognized file type" }
                )
        }
    }

    /**
     * Try one registered engine without running the general fallback chain. Used by the DOCX
     * editor, whose fallback is its live in-memory page writer rather than the generic converter.
     */
    fun tryConvertWith(
        context: Context,
        engineId: String,
        request: DocumentEngineRequest
    ): Uri? {
        val adapter = adapters.firstOrNull { it.descriptor.id == engineId } ?: return null
        val descriptor = adapter.descriptor
        if (DocumentEngineCapability.CONVERT_TO_PDF !in descriptor.capabilities ||
            request.format !in descriptor.formats ||
            !runCatching { adapter.isAvailable(context) }.getOrDefault(false)
        ) return null
        return try {
            (adapter.convertToPdf(context, request) as? DocumentEngineAttempt.Success)?.value
        } catch (_: Exception) {
            null
        }
    }
}
