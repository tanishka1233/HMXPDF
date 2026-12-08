package com.kyant.pdfcore.text

import com.kyant.pdfcore.TestPdf
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PdfTextInsertTest {

    @Test
    fun insertsRealTextWithSizeAndColour() {
        val doc = TestPdf.newDocument()
        val drawn = PdfTextEditor.applyInserts(
            doc,
            0,
            listOf(
                PdfTextEditor.PdfTextInsert(
                    left = 0.1f,
                    top = 0.1f,
                    right = 0.1f,
                    bottom = 0.16f,
                    text = "Inserted line\nSecond line",
                    fontSizeNorm = 0.03f,
                    colorArgb = 0xFF1565C0.toInt()
                )
            )
        )
        assertEquals(2, drawn)
        val bytes = TestPdf.save(doc)
        doc.close()

        val text = PDDocument.load(ByteArrayInputStream(bytes)).use { PDFTextStripper().getText(it) }
        assertTrue("inserted text missing: $text", text.contains("Inserted line"))
        assertTrue("second line missing: $text", text.contains("Second line"))
    }

    @Test
    fun emptyTextDrawsNothing() {
        val doc = TestPdf.newDocument()
        val drawn = PdfTextEditor.applyInserts(
            doc,
            0,
            listOf(
                PdfTextEditor.PdfTextInsert(
                    left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.2f,
                    text = "   ", fontSizeNorm = 0.02f
                )
            )
        )
        assertEquals(0, drawn)
        doc.close()
    }

    @Test
    fun rotatedPageIsRefusedInsteadOfDrawingInTheWrongPlace() {
        val doc = TestPdf.newDocument()
        doc.getPage(0).rotation = 90
        val drawn = PdfTextEditor.applyInserts(
            doc,
            0,
            listOf(
                PdfTextEditor.PdfTextInsert(
                    left = 0.1f, top = 0.1f, right = 0.1f, bottom = 0.2f,
                    text = "Rotated", fontSizeNorm = 0.02f
                )
            )
        )
        assertEquals(0, drawn)
        doc.close()
    }
}
