package com.kyant.pdfcore

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream

/** Small PDF builders shared by the Phase 6 unit tests. */
object TestPdf {

    fun newDocument(): PDDocument = PDDocument().apply { addPage(PDPage(PDRectangle.LETTER)) }

    fun drawText(doc: PDDocument, pageIndex: Int, x: Float, y: Float, size: Float, text: String) {
        // Append, not overwrite: callers draw several lines/pages into the same stream.
        PDPageContentStream(
            doc,
            doc.getPage(pageIndex),
            PDPageContentStream.AppendMode.APPEND,
            true,
            true
        ).use { stream ->
            stream.beginText()
            stream.setFont(PDType1Font.HELVETICA, size)
            stream.newLineAtOffset(x, y)
            stream.showText(text)
            stream.endText()
        }
    }

    fun save(doc: PDDocument): ByteArray {
        val out = ByteArrayOutputStream()
        doc.save(out)
        return out.toByteArray()
    }
}
