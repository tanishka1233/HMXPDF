package com.hmx.pdf.utils

/**
 * The original document family, derived from a file name's extension (and, when the URI has no
 * useful suffix, the sender's MIME type). The app converts non-PDF documents to a PDF for viewing
 * (which loses the original type), but the original display name is preserved (e.g. "budget.xlsx")
 * — so the extension is still the reliable way to recover the kind and show the right editor tools
 * / route to the right viewer.
 */
enum class DocKind { Pdf, Word, Excel, Ppt, Image, Other }

/**
 * Classify a document by its name/extension, falling back to its MIME type when the provider's
 * URI has no useful suffix. The MIME fallback matters for external opens: many file managers hand
 * over opaque content URIs such as `content://.../document/1234`, so the sender's MIME type is the
 * only way to route a DOCX/XLSX/image correctly without querying the provider before first frame.
 *
 * This is now a thin view over [DocumentResolver], so the UI family and every open route agree on
 * one precedence policy (extension first, MIME only when the extension says nothing).
 */
fun docKindOf(fileName: String?, mimeType: String? = null): DocKind =
    DocumentResolver.resolve(
        DocumentOpenRequest(uri = "", mimeType = mimeType, nameHint = fileName)
    ).docKind

/** Whether this is the editable Word format, which uses the DOCX editor instead of the PDF path. */
fun isDocxDocument(fileName: String?, mimeType: String?): Boolean =
    DocumentResolver.resolve(
        DocumentOpenRequest(uri = "", mimeType = mimeType, nameHint = fileName)
    ).format == DocumentFormat.DOCX
