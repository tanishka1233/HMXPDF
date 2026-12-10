package com.kyant.pdfcore.accessibility

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement
import com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureNode
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Static accessibility inspection of a PDF.
 *
 * The checker reports what the file actually declares. It does not pretend a document is
 * accessible because it opens: an untagged PDF, a figure without alternate text, or a table without
 * header cells are all reported as findings, each with the WCAG success criterion it affects.
 *
 * Only metadata issues are auto-fixable here ([applyMetadataFixes]). Structure, alternate text and
 * reading order cannot be invented safely, so they are reported for a human to author in an editor.
 * Nothing is fetched from the network and the input document is never modified by [check].
 */
object PdfAccessibilityChecker {

    private const val MAX_BYTES = 256L * 1024L * 1024L
    private const val MAX_STRUCTURE_NODES = 200_000
    private const val MAX_STRUCTURE_DEPTH = 64

    fun check(file: File): PdfAccessibilityReport {
        if (!file.isFile) return PdfAccessibilityReport(error = "The document could not be read.")
        if (file.length() > MAX_BYTES) {
            return PdfAccessibilityReport(error = "The document is too large to inspect on this device.")
        }
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return PdfAccessibilityReport(error = "The document could not be read.")
        }
        return check(bytes)
    }

    fun check(bytes: ByteArray): PdfAccessibilityReport {
        val doc = runCatching { PDDocument.load(ByteArrayInputStream(bytes)) }.getOrElse {
            return PdfAccessibilityReport(error = "This PDF could not be parsed; accessibility was not checked.")
        }
        return doc.use { check(it) }
    }

    fun check(doc: PDDocument): PdfAccessibilityReport {
        val findings = ArrayList<PdfAccessibilityFinding>()
        val catalog = doc.documentCatalog
        val info = doc.documentInformation
        val title = catalogTitle(catalog, info)
        val language = runCatching { catalog.language }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val tagged = runCatching { catalog.markInfo?.isMarked == true }.getOrDefault(false)
        val hasStructure = runCatching { catalog.structureTreeRoot != null }.getOrDefault(false)
        val pageCount = doc.numberOfPages

        if (title == null) {
            findings += finding(
                AccessibilityCode.TITLE_MISSING,
                AccessibilityCategory.METADATA,
                AccessibilitySeverity.SERIOUS,
                "The document has no title in its metadata, so screen readers and the window title fall back to the file name.",
                wcag = listOf("2.4.2"),
                fixable = true
            )
        }
        if (language == null) {
            findings += finding(
                AccessibilityCode.LANGUAGE_MISSING,
                AccessibilityCategory.LANGUAGE,
                AccessibilitySeverity.SERIOUS,
                "The document does not declare a language, so assistive technology cannot choose the right voice or rules.",
                wcag = listOf("3.1.1"),
                fixable = true
            )
        } else if (!looksLikeLanguageTag(language)) {
            findings += finding(
                AccessibilityCode.LANGUAGE_INVALID,
                AccessibilityCategory.LANGUAGE,
                AccessibilitySeverity.MODERATE,
                "The document language \"$language\" is not a valid BCP-47 tag such as \"en\" or \"en-US\".",
                wcag = listOf("3.1.1"),
                fixable = true
            )
        }
        if (runCatching { catalog.viewerPreferences?.displayDocTitle() != true }.getOrDefault(true)) {
            findings += finding(
                AccessibilityCode.TITLE_NOT_DISPLAYED,
                AccessibilityCategory.METADATA,
                AccessibilitySeverity.MINOR,
                "The viewer is not asked to show the document title in its title bar.",
                wcag = listOf("2.4.2"),
                fixable = true
            )
        }
        if (!tagged || !hasStructure) {
            findings += finding(
                AccessibilityCode.NOT_TAGGED,
                AccessibilityCategory.STRUCTURE,
                AccessibilitySeverity.CRITICAL,
                if (!tagged && !hasStructure) {
                    "The PDF is not tagged and has no structure tree. Reading order, headings and tables are unavailable to assistive technology."
                } else if (!tagged) {
                    "The PDF has a structure tree but is not marked as tagged, so many readers will ignore it."
                } else {
                    "The PDF claims to be tagged but has no structure tree."
                },
                wcag = listOf("1.3.1", "2.4.1"),
                fixable = false
            )
        }

        runCatching {
            val root = catalog.structureTreeRoot ?: return@runCatching
            StructureAudit(findings, pageNumbers(doc)).walk(root)
        }

        runCatching {
            for (index in 0 until pageCount) {
                val page = doc.getPage(index)
                if (looksScanned(page)) {
                    findings += finding(
                        AccessibilityCode.SCANNED_PAGE_NO_TEXT,
                        AccessibilityCategory.IMAGES,
                        AccessibilitySeverity.SERIOUS,
                        "Page ${index + 1} looks like a scanned image without a text layer. Its content cannot be read or selected.",
                        wcag = listOf("1.1.1", "1.3.1"),
                        pageIndex = index,
                        fixable = false
                    )
                }
                runCatching { formFieldsWithoutDescription(page, index, findings) }
            }
        }

        return PdfAccessibilityReport(
            documentTitle = title,
            language = language,
            tagged = tagged,
            hasStructureTree = hasStructure,
            pageCount = pageCount,
            findings = findings.sortedWith(
                compareBy({ it.severity.ordinal }, { it.pageIndex ?: -1 }, { it.code.name })
            )
        )
    }

    // ── Fixes ───────────────────────────────────────────────────────────────────────────

    /**
     * Applies the safe, metadata-only fixes. Returns the number of values changed. The caller owns
     * [doc] and writes it wherever it wants; [check] never mutates a document.
     */
    fun applyMetadataFixes(
        doc: PDDocument,
        title: String? = null,
        language: String? = null,
        displayTitleInWindow: Boolean = true
    ): Int {
        var changed = 0
        runCatching {
            if (!title.isNullOrBlank()) {
                val info = doc.documentInformation
                if (info.title != title) {
                    info.title = title.trim()
                    changed++
                }
            }
            if (!language.isNullOrBlank()) {
                val catalog = doc.documentCatalog
                val value = language.trim()
                if (catalog.language != value) {
                    catalog.language = value
                    changed++
                }
            }
            if (displayTitleInWindow) {
                val catalog = doc.documentCatalog
                val preferences = catalog.viewerPreferences
                    ?: com.tom_roush.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences(COSDictionary())
                        .also { catalog.viewerPreferences = it }
                if (!preferences.displayDocTitle()) {
                    preferences.setDisplayDocTitle(true)
                    changed++
                }
            }
        }
        return changed
    }

    // ── Internals ───────────────────────────────────────────────────────────────────────

    private fun catalogTitle(
        catalog: com.tom_roush.pdfbox.pdmodel.PDDocumentCatalog,
        info: com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
    ): String? {
        runCatching { info.title }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        // A PDF may carry only XMP metadata. Peek at it rather than parsing the full packet.
        return runCatching {
            val metadata = catalog.metadata ?: return@runCatching null
            val text = metadata.exportXMPMetadata().bufferedReader().use { it.readText() }
            Regex("<dc:title[^>]*>(.*?)</dc:title>", RegexOption.DOT_MATCHES_ALL)
                .find(text)?.groupValues?.getOrNull(1)?.let { raw ->
                    Regex("<rdf:li[^>]*>(.*?)</rdf:li>", RegexOption.DOT_MATCHES_ALL)
                        .find(raw)?.groupValues?.getOrNull(1)
                        ?: raw
                }?.replace(Regex("<[^>]+>"), " ")?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun looksLikeLanguageTag(value: String): Boolean {
        val tag = value.trim()
        if (tag.length !in 2..35) return false
        if (!tag[0].isLetter() || !tag[1].isLetter()) return false
        return tag.all { it.isLetterOrDigit() || it == '-' }
    }

    /** A page with an image but no font resources and no text-showing operators is likely a scan. */
    private fun looksScanned(page: PDPage): Boolean = runCatching {
        val resources = page.resources ?: return@runCatching false
        if (resources.fontNames.iterator().hasNext()) return@runCatching false
        val hasImage = resources.xObjectNames.any { runCatching { resources.getXObject(it) is PDImageXObject }.getOrDefault(false) }
        if (!hasImage) return@runCatching false
        val content = runCatching {
            page.contents?.readBytes()?.toString(Charsets.ISO_8859_1).orEmpty()
        }.getOrDefault("")
        !content.contains(" Tj") && !content.contains(" TJ") && !content.contains("'") && !content.contains("\"")
    }.getOrDefault(false)

    private fun formFieldsWithoutDescription(
        page: PDPage,
        pageIndex: Int,
        findings: MutableList<PdfAccessibilityFinding>
    ) {
        val annotations = page.annotations
        for (annotation in annotations) {
            val dictionary = annotation.cosObject
            val isWidget = dictionary.getNameAsString(COSName.SUBTYPE) == "Widget"
            if (!isWidget) continue
            val name = dictionary.getString(COSName.T)?.trim()
            val description = dictionary.getString(COSName.TU)?.trim()
            if (description.isNullOrEmpty()) {
                findings += finding(
                    AccessibilityCode.FORM_FIELD_WITHOUT_DESCRIPTION,
                    AccessibilityCategory.FORMS,
                    AccessibilitySeverity.SERIOUS,
                    "The form field${if (name.isNullOrEmpty()) "" else " \"$name\""} has no tooltip/description (TU), so its purpose is not announced.",
                    wcag = listOf("1.3.1", "3.3.2", "4.1.2"),
                    pageIndex = pageIndex,
                    fixable = false
                )
            }
        }
    }

    /** Walks the structure tree once, guarding against cycles and absurd depth. */
    private class StructureAudit(
        private val findings: MutableList<PdfAccessibilityFinding>,
        private val pageNumbers: Map<COSDictionary, Int>
    ) {
        private val visited = HashSet<Int>()
        private var nodes = 0

        fun walk(root: PDStructureNode) {
            walkNode(root, 0)
        }

        private fun walkNode(node: PDStructureNode, depth: Int) {
            if (depth > MAX_STRUCTURE_DEPTH || nodes >= MAX_STRUCTURE_NODES) return
            nodes++
            val dictionary = node.cosObject
            val identity = System.identityHashCode(dictionary)
            if (!visited.add(identity)) return

            val element = node as? PDStructureElement
            if (element != null) auditElement(element, dictionary)

            val kids = runCatching { node.kids }.getOrNull().orEmpty()
            for (kid in kids) {
                when (kid) {
                    is PDStructureElement -> walkNode(kid, depth + 1)
                    is PDStructureNode -> walkNode(kid, depth + 1)
                    is COSDictionary -> {
                        val nested = runCatching {
                            PDStructureNode.create(kid)
                        }.getOrNull()
                        if (nested != null) walkNode(nested, depth + 1) else auditBareDictionary(kid)
                    }
                    else -> Unit
                }
            }
        }

        private fun auditElement(element: PDStructureElement, dictionary: COSDictionary) {
            val type = runCatching { element.standardStructureType }.getOrNull()?.uppercase().orEmpty()
            val page = pageIndexOf(element)
            if (type == "FIGURE") {
                val alt = runCatching { element.alternateDescription }.getOrNull()?.trim()
                val actual = runCatching { element.actualText }.getOrNull()?.trim()
                if (alt.isNullOrEmpty() && actual.isNullOrEmpty()) {
                    findings += finding(
                        AccessibilityCode.FIGURE_WITHOUT_ALT,
                        AccessibilityCategory.IMAGES,
                        AccessibilitySeverity.SERIOUS,
                        "A figure has no alternate text (Alt or ActualText), so its meaning is lost to screen readers.",
                        wcag = listOf("1.1.1"),
                        pageIndex = page,
                        fixable = false
                    )
                }
            }
            if (type == "TABLE") auditTable(dictionary, page)
        }

        /** Audits a raw dictionary that [PDStructureNode.create] could not wrap. */
        private fun auditBareDictionary(dictionary: COSDictionary) {
            val rawType = dictionary.getNameAsString(COSName.S)?.uppercase().orEmpty()
            if (rawType == "FIGURE") {
                val alt = dictionary.getString(COSName.ALT)?.trim()
                val actual = dictionary.getString(COSName.ACTUAL_TEXT)?.trim()
                if (alt.isNullOrEmpty() && actual.isNullOrEmpty()) {
                    findings += finding(
                        AccessibilityCode.FIGURE_WITHOUT_ALT,
                        AccessibilityCategory.IMAGES,
                        AccessibilitySeverity.SERIOUS,
                        "A figure has no alternate text (Alt or ActualText), so its meaning is lost to screen readers.",
                        wcag = listOf("1.1.1"),
                        fixable = false
                    )
                }
            }
            if (rawType == "TABLE") auditTable(dictionary, null)
        }

        private fun auditTable(dictionary: COSDictionary, page: Int?) {
            val kids = dictionary.getDictionaryObject(COSName.K)
            val types = ArrayList<String>()
            fun collect(value: Any?) {
                when (value) {
                    is COSDictionary -> types += value.getNameAsString(COSName.S).orEmpty().uppercase()
                    is com.tom_roush.pdfbox.cos.COSArray -> for (i in 0 until value.size()) collect(value.getObject(i))
                }
            }
            collect(kids)
            if (types.isNotEmpty() && types.none { it == "TH" }) {
                findings += finding(
                    AccessibilityCode.TABLE_WITHOUT_HEADERS,
                    AccessibilityCategory.TABLES,
                    AccessibilitySeverity.SERIOUS,
                    "A table has no header cells (TH), so relationships between cells are not announced.",
                    wcag = listOf("1.3.1"),
                    pageIndex = page,
                    fixable = false
                )
            }
        }

        private fun pageIndexOf(element: PDStructureElement): Int? =
            runCatching { element.page?.cosObject?.let { pageNumbers[it] } }.getOrNull()
    }

    private fun finding(
        code: AccessibilityCode,
        category: AccessibilityCategory,
        severity: AccessibilitySeverity,
        message: String,
        wcag: List<String>,
        pageIndex: Int? = null,
        fixable: Boolean = false
    ) = PdfAccessibilityFinding(code, category, severity, message, wcag, pageIndex, fixable)

    /**
     * Builds a page-identity map lazily so structure elements can be tied to page numbers without
     * repeatedly scanning the page tree.
     */
    private fun pageNumbers(doc: PDDocument): Map<COSDictionary, Int> = buildMap {
        for (i in 0 until doc.numberOfPages) {
            runCatching { put(doc.getPage(i).cosObject, i) }
        }
    }
}

enum class AccessibilitySeverity { CRITICAL, SERIOUS, MODERATE, MINOR }

enum class AccessibilityCategory { METADATA, LANGUAGE, STRUCTURE, READING_ORDER, IMAGES, TABLES, FORMS }

enum class AccessibilityCode {
    TITLE_MISSING,
    TITLE_NOT_DISPLAYED,
    LANGUAGE_MISSING,
    LANGUAGE_INVALID,
    NOT_TAGGED,
    FIGURE_WITHOUT_ALT,
    TABLE_WITHOUT_HEADERS,
    SCANNED_PAGE_NO_TEXT,
    FORM_FIELD_WITHOUT_DESCRIPTION
}

data class PdfAccessibilityFinding(
    val code: AccessibilityCode,
    val category: AccessibilityCategory,
    val severity: AccessibilitySeverity,
    val message: String,
    /** WCAG 2.x success criteria affected, e.g. "1.1.1". */
    val wcag: List<String> = emptyList(),
    /** Zero-based page index, or null for a document-wide finding. */
    val pageIndex: Int? = null,
    val fixable: Boolean = false
)

data class PdfAccessibilityReport(
    val documentTitle: String? = null,
    val language: String? = null,
    val tagged: Boolean = false,
    val hasStructureTree: Boolean = false,
    val pageCount: Int = 0,
    val findings: List<PdfAccessibilityFinding> = emptyList(),
    val error: String? = null
) {
    val issueCount: Int get() = findings.size
    val criticalCount: Int get() = findings.count { it.severity == AccessibilitySeverity.CRITICAL }
    val seriousCount: Int get() = findings.count { it.severity == AccessibilitySeverity.SERIOUS }
    val fixableCount: Int get() = findings.count { it.fixable }
    val isTagged: Boolean get() = tagged && hasStructureTree
}
