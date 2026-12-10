package com.kyant.pdfcore.redact

import com.kyant.pdfcore.text.PdfTextEditor
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * One area to remove, in the normalized display space the viewer and text service use:
 * top-left origin, page rotation applied, values in 0..1.
 */
data class PdfRedactionArea(
    val pageIndex: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class PdfRedactionOptions(
    /** Remove annotations (including form widgets) that touch a redaction area. */
    val removeAnnotations: Boolean = true,
    /** Remove images whose placement touches a redaction area (the whole placed image is dropped). */
    val removeImages: Boolean = true,
    /** Remove metadata, XMP, bookmarks, structure tree, thumbnails and embedded files/scripts. */
    val scrubMetadata: Boolean = true,
    /** Remove the interactive form entirely (its values and field names can leak redacted content). */
    val stripForms: Boolean = true,
    /** Draw a solid black rectangle over each cleared area. */
    val drawBlackBoxes: Boolean = true
)

data class PdfRedactionResult(
    val success: Boolean = false,
    val redactedTextGlyphs: Int = 0,
    val removedAnnotations: Int = 0,
    val removedImages: Int = 0,
    val removedThumbnails: Int = 0,
    val warnings: List<String> = emptyList(),
    val error: String? = null,
    val outputLength: Long = 0L
)

data class PdfRedactionOutput(
    val bytes: ByteArray? = null,
    val result: PdfRedactionResult = PdfRedactionResult()
)

/**
 * True redaction: the selected content is removed from the file, not covered.
 *
 * Text inside an area is deleted from the page's content stream by [PdfTextEditor] — the glyphs no
 * longer render, extract, search or copy. If any character in the area cannot be removed surgically
 * (outlined text, Type 3, vertical text, text inside a form XObject), the operation **fails**
 * instead of painting over it. Annotations that touch the area are deleted, placed images are
 * removed as whole objects, and the result is re-opened and re-scanned before it is returned: a
 * redaction that cannot be verified is not handed back.
 *
 * Metadata scrubbing removes the Info dictionary, XMP, bookmarks, the structure tree (which can
 * carry the redacted text in /ActualText), page thumbnails, embedded files and JavaScript; the
 * interactive form is dropped by default because field values and names are stored outside the page.
 */
object PdfRedactor {

    private const val MAX_BYTES = 256L * 1024L * 1024L

    fun redact(file: File, areas: List<PdfRedactionArea>, options: PdfRedactionOptions = PdfRedactionOptions()): PdfRedactionOutput {
        if (!file.isFile) {
            return PdfRedactionOutput(result = PdfRedactionResult(error = "The document could not be read."))
        }
        if (file.length() > MAX_BYTES) {
            return PdfRedactionOutput(
                result = PdfRedactionResult(error = "The document is too large to redact on this device.")
            )
        }
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return PdfRedactionOutput(result = PdfRedactionResult(error = "The document could not be read."))
        }
        return redact(bytes, areas, options)
    }

    fun redact(
        source: ByteArray,
        areas: List<PdfRedactionArea>,
        options: PdfRedactionOptions = PdfRedactionOptions()
    ): PdfRedactionOutput {
        if (areas.isEmpty()) {
            return PdfRedactionOutput(result = PdfRedactionResult(error = "Select at least one area to redact."))
        }
        if (source.size > MAX_BYTES) {
            return PdfRedactionOutput(
                result = PdfRedactionResult(error = "The document is too large to redact on this device.")
            )
        }
        val doc = runCatching { PDDocument.load(ByteArrayInputStream(source)) }.getOrElse {
            return PdfRedactionOutput(result = PdfRedactionResult(error = "This PDF could not be parsed."))
        }
        val warnings = ArrayList<String>()
        var glyphs = 0
        var annotations = 0
        var images = 0
        var thumbnails = 0

        try {
            if (areas.any { it.pageIndex < 0 || it.pageIndex >= doc.numberOfPages }) {
                return PdfRedactionOutput(
                    result = PdfRedactionResult(error = "The selected pages are outside this document.")
                )
            }
            val grouped = areas.groupBy { it.pageIndex }
            if (grouped.isEmpty()) {
                return PdfRedactionOutput(result = PdfRedactionResult(error = "Select at least one area to redact."))
            }

            for ((pageIndex, pageAreas) in grouped) {
                val page = doc.getPage(pageIndex)
                val boxes = pageAreas.map {
                    floatArrayOf(
                        minOf(it.left, it.right),
                        minOf(it.top, it.bottom),
                        maxOf(it.left, it.right),
                        maxOf(it.top, it.bottom)
                    )
                }
                val userRects = pageAreas.mapNotNull { toUserRect(page, it) }
                if (userRects.isEmpty()) {
                    return PdfRedactionOutput(result = PdfRedactionResult(error = "Page ${pageIndex + 1} has no usable page box."))
                }

                val glyphsBefore = PdfTextEditor.countGlyphsInBoxes(doc, pageIndex, boxes)
                    ?: return PdfRedactionOutput(
                        result = PdfRedactionResult(
                            error = "The text content stream of page ${pageIndex + 1} could not be scanned safely. Nothing was saved."
                        )
                    )
                val removed = PdfTextEditor.removeTextInBoxes(doc, pageIndex, boxes)
                if (removed == null) {
                    return PdfRedactionOutput(
                        result = PdfRedactionResult(
                            error = "The content stream of page ${pageIndex + 1} could not be rewritten safely. Nothing was saved."
                        )
                    )
                }
                if (removed > 0) {
                    return PdfRedactionOutput(
                        result = PdfRedactionResult(
                            error = "$removed character(s) on page ${pageIndex + 1} are drawn in a form that cannot be removed " +
                                "surgically (outlined, Type 3, vertical or inside a form). Nothing was saved. " +
                                "Flatten the page in an image editor first, or choose another area."
                        )
                    )
                }
                glyphs += glyphsBefore
                if (options.removeImages) {
                    if (formImageOverlaps(page, userRects)) {
                        return PdfRedactionOutput(
                            result = PdfRedactionResult(
                                error = "An image inside a reusable form on page ${pageIndex + 1} overlaps the selection. " +
                                    "Removing it surgically would also remove content drawn elsewhere. Nothing was saved."
                            )
                        )
                    }
                    val removedImages = removeImagesInBoxes(doc, page, userRects, dryRun = false)
                        ?: return PdfRedactionOutput(
                            result = PdfRedactionResult(
                                error = "The image content stream of page ${pageIndex + 1} could not be parsed safely. Nothing was saved."
                            )
                        )
                    images += removedImages
                }
                if (options.removeAnnotations) {
                    annotations += removeAnnotationsInBoxes(doc, page, userRects)
                }
                if (options.scrubMetadata) {
                    if (page.cosObject.getItem(COSName.THUMB) != null) {
                        page.cosObject.removeItem(COSName.THUMB)
                        thumbnails++
                    }
                    page.cosObject.removeItem(COSName.getPDFName("AF"))
                }
                if (options.drawBlackBoxes) {
                    runCatching { drawBlackBoxes(doc, page, pageAreas) }
                        .onFailure { warnings += "The black marker could not be drawn on page ${pageIndex + 1}." }
                }
            }

            if (options.scrubMetadata) scrubMetadata(doc, options.stripForms)

            val output = ByteArrayOutputStream()
            doc.save(output)
            val bytes = output.toByteArray()

            val verification = verify(bytes, areas, options)
            if (verification != null) {
                return PdfRedactionOutput(
                    result = PdfRedactionResult(
                        error = "The redacted file did not pass verification: $verification Nothing was saved.",
                        warnings = warnings
                    )
                )
            }

            return PdfRedactionOutput(
                bytes = bytes,
                result = PdfRedactionResult(
                    success = true,
                    redactedTextGlyphs = glyphs,
                    removedAnnotations = annotations,
                    removedImages = images,
                    removedThumbnails = thumbnails,
                    warnings = warnings,
                    outputLength = bytes.size.toLong()
                )
            )
        } catch (t: Throwable) {
            return PdfRedactionOutput(
                result = PdfRedactionResult(
                    error = "Redaction failed: ${t.message ?: t.javaClass.simpleName}",
                    warnings = warnings
                )
            )
        } finally {
            runCatching { doc.close() }
        }
    }

    // ── Images ──────────────────────────────────────────────────────────────────────────

    private fun removeImagesInBoxes(
        doc: PDDocument,
        page: PDPage,
        rects: List<UserRect>,
        dryRun: Boolean
    ): Int? {
        // A parse failure is not evidence that the selected region contains no image. Propagate
        // uncertainty so both the rewrite path and post-save verifier fail closed.
        val tokens = runCatching { parseTokens(page) }.getOrNull() ?: return null
        val stack = ArrayDeque<Matrix>()
        var ctm = Matrix()
        val remove = HashSet<Int>()
        var removed = 0
        val operands = ArrayList<COSBase>()

        for (i in tokens.indices) {
            val token = tokens[i]
            if (token is Operator) {
                when (token.name) {
                    "q" -> stack.addLast(copy(ctm))
                    "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                    "cm" -> {
                        if (operands.size >= 6) {
                            val m = Matrix(
                                (operands[0] as? COSNumber)?.floatValue() ?: 1f,
                                (operands[1] as? COSNumber)?.floatValue() ?: 0f,
                                (operands[2] as? COSNumber)?.floatValue() ?: 0f,
                                (operands[3] as? COSNumber)?.floatValue() ?: 1f,
                                (operands[4] as? COSNumber)?.floatValue() ?: 0f,
                                (operands[5] as? COSNumber)?.floatValue() ?: 0f
                            )
                            ctm = runCatching { m.multiply(ctm) }.getOrDefault(ctm)
                        }
                    }
                    "Do" -> {
                        val name = operands.lastOrNull() as? COSName
                        val isImage = name != null && runCatching {
                            page.resources?.getXObject(name) is PDImageXObject
                        }.getOrDefault(false)
                        if (isImage && intersects(placedBounds(ctm), rects)) {
                            if (dryRun) removed++ else {
                                remove += (i - 1)
                                remove += i
                                removed++
                            }
                        }
                    }
                    // PDFStreamParser emits an inline image as one BI operator carrying its own
                    // dictionary and sample data (the ID marker is consumed by the parser). Dropping
                    // the whole operator removes the image; writing it back keeps the data intact.
                    "BI" -> {
                        if (intersects(placedBounds(ctm), rects)) {
                            if (dryRun) removed++ else {
                                remove += i
                                removed++
                            }
                        }
                    }
                }
                operands.clear()
            } else {
                operands += token as? COSBase ?: continue
            }
        }

        if (!dryRun && remove.isNotEmpty()) {
            val kept = tokens.filterIndexed { index, _ -> index !in remove }
            val stream = PDStream(doc)
            stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(kept) }
            page.setContents(stream)
        }
        return removed
    }

    // ── Images inside reusable forms ────────────────────────────────────────────────────

    /** True when a form XObject placed on [page] draws an image that touches [rects]. */
    private fun formImageOverlaps(page: PDPage, rects: List<UserRect>): Boolean {
        val tokens = runCatching { parseTokens(page) }.getOrNull() ?: return true
        val resources = runCatching { page.resources }.getOrNull()
        return streamImageOverlap(tokens, resources, Matrix(), rects, 0)
    }

    /**
     * Parses a form's content stream with the same CTM bookkeeping as the page, following nested
     * forms. An image anywhere inside it is a leak the page-level rewrite cannot remove surgically,
     * so the caller must fail instead.
     */
    private fun formImageOverlaps(
        form: PDFormXObject,
        parent: Matrix,
        rects: List<UserRect>,
        depth: Int
    ): Boolean {
        if (depth > 8) return true
        val tokens = runCatching { parseTokens(form) }.getOrNull() ?: return true
        val resources = runCatching { form.resources }.getOrNull()
        val base = runCatching {
            val own = form.matrix ?: Matrix()
            own.multiply(parent)
        }.getOrDefault(parent)
        return streamImageOverlap(tokens, resources, base, rects, depth)
    }

    private fun streamImageOverlap(
        tokens: List<Any>,
        resources: com.tom_roush.pdfbox.pdmodel.PDResources?,
        base: Matrix,
        rects: List<UserRect>,
        depth: Int
    ): Boolean {
        var ctm = base
        val stack = ArrayDeque<Matrix>()
        val operands = ArrayList<COSBase>()
        for (i in tokens.indices) {
            val token = tokens[i]
            if (token is Operator) {
                when (token.name) {
                    "q" -> stack.addLast(copy(ctm))
                    "Q" -> if (stack.isNotEmpty()) ctm = stack.removeLast()
                    "cm" -> if (operands.size >= 6) {
                        val m = Matrix(
                            (operands[0] as? COSNumber)?.floatValue() ?: 1f,
                            (operands[1] as? COSNumber)?.floatValue() ?: 0f,
                            (operands[2] as? COSNumber)?.floatValue() ?: 0f,
                            (operands[3] as? COSNumber)?.floatValue() ?: 1f,
                            (operands[4] as? COSNumber)?.floatValue() ?: 0f,
                            (operands[5] as? COSNumber)?.floatValue() ?: 0f
                        )
                        ctm = runCatching { m.multiply(ctm) }.getOrDefault(ctm)
                    }
                    "Do" -> {
                        val name = operands.lastOrNull() as? COSName
                        val xObject = name?.let { n -> resources?.let { runCatching { it.getXObject(n) }.getOrNull() } }
                        when (xObject) {
                            // A page-level image is removed by removeImagesInBoxes. Only an image
                            // reached through a reusable form is a leak the page rewrite cannot fix.
                            is PDImageXObject -> if (depth > 0 && intersects(placedBounds(ctm), rects)) return true
                            is PDFormXObject -> if (formImageOverlaps(xObject, ctm, rects, depth + 1)) return true
                        }
                    }
                    // Inline images arrive as one BI operator with their dictionary/data attached.
                    // A page-level one is removable; one inside a form is not.
                    "BI" -> if (depth > 0 && intersects(placedBounds(ctm), rects)) return true
                }
                operands.clear()
            } else {
                operands += token as? COSBase ?: continue
            }
        }
        return false
    }

    private fun placedBounds(ctm: Matrix): UserRect {
        val a = ctm.getValue(0, 0)
        val b = ctm.getValue(0, 1)
        val c = ctm.getValue(1, 0)
        val d = ctm.getValue(1, 1)
        val e = ctm.getValue(2, 0)
        val f = ctm.getValue(2, 1)
        val corners = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        var i = 0
        while (i < corners.size) {
            val x = corners[i]
            val y = corners[i + 1]
            val tx = x * a + y * c + e
            val ty = x * b + y * d + f
            if (tx < minX) minX = tx
            if (tx > maxX) maxX = tx
            if (ty < minY) minY = ty
            if (ty > maxY) maxY = ty
            i += 2
        }
        return UserRect(minX, minY, maxX, maxY)
    }

    // ── Annotations / forms ─────────────────────────────────────────────────────────────

    private fun removeAnnotationsInBoxes(doc: PDDocument, page: PDPage, rects: List<UserRect>): Int {
        val annots = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return 0
        val doomed = ArrayList<COSDictionary>()
        for (i in 0 until annots.size()) {
            val dictionary = resolve(annots.getObject(i)) as? COSDictionary ?: continue
            val rect = dictionary.getDictionaryObject(COSName.RECT) as? COSArray ?: continue
            val values = runCatching { rect.toFloatArray() }.getOrNull() ?: continue
            if (values.size < 4) continue
            val r = UserRect(
                minOf(values[0], values[2]),
                minOf(values[1], values[3]),
                maxOf(values[0], values[2]),
                maxOf(values[1], values[3])
            )
            if (intersects(r, rects)) doomed += dictionary
        }
        if (doomed.isEmpty()) return 0
        for (i in annots.size() - 1 downTo 0) {
            val dictionary = resolve(annots.getObject(i))
            if (doomed.any { it === dictionary }) annots.remove(i)
        }
        for (dictionary in doomed) {
            runCatching { detachWidgetField(doc, dictionary) }
        }
        return doomed.size
    }

    /** Removes the widget from its field and clears the field's value when nothing is left. */
    private fun detachWidgetField(doc: PDDocument, widget: COSDictionary) {
        var parent = resolve(widget.getDictionaryObject(COSName.PARENT)) as? COSDictionary
        var child: COSDictionary = widget
        while (parent != null) {
            val kids = parent.getDictionaryObject(COSName.KIDS) as? COSArray
            if (kids != null) {
                for (i in kids.size() - 1 downTo 0) {
                    if (resolve(kids.getObject(i)) === child) kids.remove(i)
                }
            }
            parent.removeItem(COSName.V)
            if (kids == null || kids.size() == 0) {
                parent.removeItem(COSName.T)
                parent.removeItem(COSName.TU)
            }
            child = parent
            parent = resolve(parent.getDictionaryObject(COSName.PARENT)) as? COSDictionary
        }
        // The topmost field itself
        if (widget.getDictionaryObject(COSName.PARENT) == null) widget.removeItem(COSName.V)
        runCatching {
            val acro = doc.documentCatalog.acroForm ?: return
            val fields = acro.cosObject.getDictionaryObject(COSName.FIELDS) as? COSArray ?: return
            for (i in fields.size() - 1 downTo 0) {
                if (resolve(fields.getObject(i)) === child) fields.remove(i)
            }
        }
    }

    // ── Metadata ────────────────────────────────────────────────────────────────────────

    private fun scrubMetadata(doc: PDDocument, stripForms: Boolean) {
        runCatching {
            val info = doc.documentInformation.cosObject
            for (key in info.keySet().toList()) info.removeItem(key)
        }
        runCatching {
            val catalog = doc.documentCatalog.cosObject
            catalog.removeItem(COSName.METADATA)
            catalog.removeItem(COSName.OUTLINES)
            catalog.removeItem(COSName.STRUCT_TREE_ROOT)
            catalog.removeItem(COSName.getPDFName("AF"))
            catalog.removeItem(COSName.getPDFName("PieceInfo"))
            catalog.removeItem(COSName.getPDFName("OpenAction"))
            catalog.removeItem(COSName.getPDFName("AA"))
            catalog.removeItem(COSName.getPDFName("Perms"))
            val names = catalog.getDictionaryObject(COSName.NAMES) as? COSDictionary
            if (names != null) {
                names.removeItem(COSName.EMBEDDED_FILES)
                names.removeItem(COSName.JAVA_SCRIPT)
                if (names.keySet().isEmpty()) catalog.removeItem(COSName.NAMES)
            }
            if (stripForms) catalog.removeItem(COSName.ACRO_FORM)
            doc.documentCatalog.markInfo?.isMarked = false
        }
        runCatching {
            for (i in 0 until doc.numberOfPages) {
                val page = doc.getPage(i)
                page.cosObject.removeItem(COSName.THUMB)
                page.cosObject.removeItem(COSName.getPDFName("AF"))
                page.cosObject.removeItem(COSName.getPDFName("AA"))
                if (stripForms) {
                    val annots = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray
                    if (annots != null) {
                        for (j in annots.size() - 1 downTo 0) {
                            val dictionary = resolve(annots.getObject(j)) as? COSDictionary
                            if (dictionary?.getNameAsString(COSName.SUBTYPE) == "Widget") annots.remove(j)
                        }
                        if (annots.size() == 0) page.cosObject.removeItem(COSName.ANNOTS)
                    }
                }
            }
        }
    }

    // ── Verification ────────────────────────────────────────────────────────────────────

    /** Returns a human-readable leak description, or null when the saved file is clean. */
    private fun verify(bytes: ByteArray, areas: List<PdfRedactionArea>, options: PdfRedactionOptions): String? {
        val doc = runCatching { PDDocument.load(ByteArrayInputStream(bytes)) }.getOrElse {
            return "the saved file could not be reopened."
        }
        return doc.use {
            for ((pageIndex, pageAreas) in areas.groupBy { it.pageIndex }) {
                if (pageIndex !in 0 until doc.numberOfPages) return "page ${pageIndex + 1} disappeared."
                val page = doc.getPage(pageIndex)
                val boxes = pageAreas.map {
                    floatArrayOf(
                        minOf(it.left, it.right),
                        minOf(it.top, it.bottom),
                        maxOf(it.left, it.right),
                        maxOf(it.top, it.bottom)
                    )
                }
                val rects = pageAreas.mapNotNull { toUserRect(page, it) }
                val glyphs = PdfTextEditor.countGlyphsInBoxes(doc, pageIndex, boxes)
                    ?: return "the text content stream could not be checked on page ${pageIndex + 1}."
                if (glyphs > 0) return "$glyphs character(s) are still extractable on page ${pageIndex + 1}."
                if (options.removeImages) {
                    if (formImageOverlaps(page, rects)) {
                        return "an image inside a form still overlaps the redacted area on page ${pageIndex + 1}."
                    }
                    val overlappingImages = removeImagesInBoxes(doc, page, rects, dryRun = true)
                        ?: return "the image content stream could not be checked on page ${pageIndex + 1}."
                    if (overlappingImages > 0) {
                        return "an image still overlaps the redacted area on page ${pageIndex + 1}."
                    }
                }
                if (options.removeAnnotations && countAnnotations(page, rects) > 0) {
                    return "an annotation still overlaps the redacted area on page ${pageIndex + 1}."
                }
            }
            null
        }
    }

    private fun countAnnotations(page: PDPage, rects: List<UserRect>): Int {
        val annots = page.cosObject.getDictionaryObject(COSName.ANNOTS) as? COSArray ?: return 0
        var count = 0
        for (i in 0 until annots.size()) {
            val dictionary = resolve(annots.getObject(i)) as? COSDictionary ?: continue
            val rect = dictionary.getDictionaryObject(COSName.RECT) as? COSArray ?: continue
            val values = runCatching { rect.toFloatArray() }.getOrNull() ?: continue
            if (values.size < 4) continue
            val r = UserRect(
                minOf(values[0], values[2]),
                minOf(values[1], values[3]),
                maxOf(values[0], values[2]),
                maxOf(values[1], values[3])
            )
            if (intersects(r, rects)) count++
        }
        return count
    }

    // ── Geometry ────────────────────────────────────────────────────────────────────────

    private data class UserRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    private fun intersects(a: UserRect, others: List<UserRect>): Boolean = others.any { b ->
        a.left <= b.right && a.right >= b.left && a.top <= b.bottom && a.bottom >= b.top
    }

    /** Converts a normalized displayed rectangle to PDF user space, honoring /Rotate. */
    private fun toUserRect(page: PDPage, area: PdfRedactionArea): UserRect? {
        val box = page.cropBox ?: page.mediaBox ?: return null
        val w = box.width
        val h = box.height
        if (w <= 0f || h <= 0f) return null
        val l = area.left.coerceIn(0f, 1f)
        val r = area.right.coerceIn(0f, 1f)
        val t = area.top.coerceIn(0f, 1f)
        val b = area.bottom.coerceIn(0f, 1f)
        val rotation = ((page.rotation % 360) + 360) % 360
        val (x1, x2, y1, y2) = when (rotation) {
            90 -> floatArrayOf(t * w, b * w, l * h, r * h)
            180 -> floatArrayOf((1f - r) * w, (1f - l) * w, t * h, b * h)
            270 -> floatArrayOf((1f - b) * w, (1f - t) * w, (1f - r) * h, (1f - l) * h)
            else -> floatArrayOf(l * w, r * w, (1f - b) * h, (1f - t) * h)
        }
        return UserRect(
            box.lowerLeftX + minOf(x1, x2),
            box.lowerLeftY + minOf(y1, y2),
            box.lowerLeftX + maxOf(x1, x2),
            box.lowerLeftY + maxOf(y1, y2)
        )
    }

    private fun drawBlackBoxes(doc: PDDocument, page: PDPage, areas: List<PdfRedactionArea>) {
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { stream ->
            stream.setNonStrokingColor(0, 0, 0)
            for (area in areas) {
                val rect = toUserRect(page, area) ?: continue
                stream.addRect(rect.left, rect.top, rect.width, rect.height)
            }
            stream.fill()
        }
    }

    // ── Tokens ──────────────────────────────────────────────────────────────────────────

    private fun parseTokens(content: com.tom_roush.pdfbox.contentstream.PDContentStream): MutableList<Any> {
        val parser = PDFStreamParser(content)
        val out = ArrayList<Any>()
        while (true) out += parser.parseNextToken() ?: break
        return out
    }

    private fun copy(matrix: Matrix): Matrix = Matrix(
        matrix.getValue(0, 0),
        matrix.getValue(0, 1),
        matrix.getValue(1, 0),
        matrix.getValue(1, 1),
        matrix.getValue(2, 0),
        matrix.getValue(2, 1)
    )

    private fun resolve(base: COSBase?): COSBase? =
        if (base is COSObject) runCatching { base.getObject() }.getOrNull() else base
}
