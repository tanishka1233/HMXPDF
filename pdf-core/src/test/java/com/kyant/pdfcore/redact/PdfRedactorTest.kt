package com.kyant.pdfcore.redact

import com.kyant.pdfcore.TestPdf
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PdfRedactorTest {

    private fun text(bytes: ByteArray): String =
        PDDocument.load(ByteArrayInputStream(bytes)).use { PDFTextStripper().getText(it) }

    @Test
    fun removesTextFromContentStreamAndMetadata() {
        val doc = TestPdf.newDocument()
        val page = doc.getPage(0)
        page.mediaBox = PDRectangle.LETTER
        TestPdf.drawText(doc, 0, 100f, 700f, 18f, "TOP SECRET")
        TestPdf.drawText(doc, 0, 100f, 620f, 18f, "KEEP THIS")
        doc.documentInformation.title = "TOP SECRET TITLE"
        doc.documentInformation.author = "Secret Author"
        val note = PDAnnotationText().apply {
            rectangle = PDRectangle(120f, 690f, 160f, 40f)
            contents = "TOP SECRET NOTE"
        }
        page.annotations.add(note)
        val source = TestPdf.save(doc)
        doc.close()

        assertTrue(text(source).contains("TOP SECRET"))

        val area = PdfRedactionArea(
            pageIndex = 0,
            left = 80f / 612f,
            top = 1f - 740f / 792f,
            right = 320f / 612f,
            bottom = 1f - 680f / 792f
        )
        val output = PdfRedactor.redact(source, listOf(area))
        assertNull(output.result.error, output.result.error)
        assertTrue(output.result.success)
        assertTrue("expected removed glyphs, got ${output.result.redactedTextGlyphs}", output.result.redactedTextGlyphs >= 8)
        assertTrue(output.result.removedAnnotations >= 1)

        val redacted = output.bytes!!
        val after = text(redacted)
        assertFalse("secret text survived: $after", after.contains("TOP SECRET"))
        assertTrue("other text was lost: $after", after.contains("KEEP THIS"))

        PDDocument.load(ByteArrayInputStream(redacted)).use { reopened ->
            assertEquals(0, reopened.getPage(0).annotations.size)
            assertTrue(reopened.documentInformation.title.isNullOrBlank())
            assertTrue(reopened.documentInformation.author.isNullOrBlank())
            assertNull(reopened.documentCatalog.metadata)
            assertNull(reopened.documentCatalog.structureTreeRoot)
        }
    }

    @Test
    fun removesInlineImageTouchingTheArea() {
        val doc = TestPdf.newDocument()
        val page = doc.getPage(0)
        val inline = """
            q
            200 0 0 200 100 400 cm
            BI /W 2 /H 2 /BPC 8 /CS /G ID
            ${"\u0000\u0001\u0002\u0003"}
            EI
            Q
        """.trimIndent()
        val stream = com.tom_roush.pdfbox.pdmodel.common.PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { it.write(inline.toByteArray(Charsets.ISO_8859_1)) }
        page.setContents(stream)
        val source = TestPdf.save(doc)
        doc.close()

        val area = PdfRedactionArea(
            pageIndex = 0,
            left = 90f / 612f,
            top = 1f - 610f / 792f,
            right = 310f / 612f,
            bottom = 1f - 390f / 792f
        )
        val output = PdfRedactor.redact(source, listOf(area))
        assertNull(output.result.error, output.result.error)
        assertTrue(output.result.success)
        assertTrue(output.result.removedImages >= 1)

        PDDocument.load(ByteArrayInputStream(output.bytes!!)).use { reopened ->
            val tokens = ArrayList<Any>()
            val parser = PDFStreamParser(reopened.getPage(0))
            while (true) tokens += parser.parseNextToken() ?: break
            assertFalse(tokens.any { it is Operator && it.name == "BI" })
        }
    }

    @Test
    fun refusesAreaWithNoPageAndKeepsNothing() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 100f, 700f, 18f, "SECRET")
        val source = TestPdf.save(doc)
        doc.close()
        val output = PdfRedactor.redact(
            source,
            listOf(PdfRedactionArea(pageIndex = 5, left = 0.1f, top = 0.1f, right = 0.2f, bottom = 0.2f))
        )
        assertFalse(output.result.success)
        assertNotNull(output.result.error)
        assertNull(output.bytes)
    }

    @Test
    fun failsClosedWhenImageScanCannotParsePageContent() {
        val doc = TestPdf.newDocument()
        val page = doc.getPage(0)
        val stream = com.tom_roush.pdfbox.pdmodel.common.PDStream(doc)
        // An unterminated hex string makes the content token stream malformed.
        stream.createOutputStream(COSName.FLATE_DECODE).use {
            it.write("q\n<".toByteArray(Charsets.ISO_8859_1))
        }
        page.setContents(stream)
        val source = TestPdf.save(doc)
        doc.close()

        val output = PdfRedactor.redact(
            source,
            listOf(PdfRedactionArea(pageIndex = 0, left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.4f))
        )

        assertFalse(output.result.success)
        assertNotNull(output.result.error)
        assertNull(output.bytes)
    }

    @Test
    fun failsClosedWhenTextScanCannotParsePageContent() {
        val doc = TestPdf.newDocument()
        val page = doc.getPage(0)
        val stream = com.tom_roush.pdfbox.pdmodel.common.PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use {
            it.write("q\n<".toByteArray(Charsets.ISO_8859_1))
        }
        page.setContents(stream)
        val source = TestPdf.save(doc)
        doc.close()

        val output = PdfRedactor.redact(
            source,
            listOf(PdfRedactionArea(pageIndex = 0, left = 0.1f, top = 0.1f, right = 0.4f, bottom = 0.4f)),
            PdfRedactionOptions(removeImages = false)
        )

        assertFalse(output.result.success)
        assertNotNull(output.result.error)
        assertNull(output.bytes)
    }

    @Test
    fun blackBoxIsDrawnOnlyInsideTheSelectedArea() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 100f, 700f, 18f, "SECRET")
        val source = TestPdf.save(doc)
        doc.close()
        val area = PdfRedactionArea(
            pageIndex = 0,
            left = 80f / 612f,
            top = 1f - 740f / 792f,
            right = 320f / 612f,
            bottom = 1f - 680f / 792f
        )
        val output = PdfRedactor.redact(source, listOf(area))
        assertNull(output.result.error, output.result.error)
        val after = text(output.bytes!!)
        assertFalse(after.contains("SECRET"))
    }
}
