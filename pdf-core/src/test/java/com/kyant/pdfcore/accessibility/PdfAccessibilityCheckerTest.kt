package com.kyant.pdfcore.accessibility

import com.kyant.pdfcore.TestPdf
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureElement
import com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDStructureTreeRoot
import com.tom_roush.pdfbox.pdmodel.documentinterchange.taggedpdf.StandardStructureTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PdfAccessibilityCheckerTest {

    @Test
    fun reportsMissingMetadataAndStructure() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 72f, 700f, 12f, "Hello")
        val bytes = TestPdf.save(doc)
        doc.close()

        val report = PdfAccessibilityChecker.check(bytes)
        assertNull(report.error)
        assertTrue(report.findings.any { it.code == AccessibilityCode.TITLE_MISSING })
        assertTrue(report.findings.any { it.code == AccessibilityCode.LANGUAGE_MISSING })
        assertTrue(report.findings.any { it.code == AccessibilityCode.NOT_TAGGED })
        assertTrue(report.criticalCount >= 1)
        assertTrue(report.fixableCount >= 2)
    }

    @Test
    fun metadataFixesApplyAndRecheckCleanly() {
        val doc = PDDocument.load(ByteArrayInputStream(run {
            val d = TestPdf.newDocument()
            TestPdf.drawText(d, 0, 72f, 700f, 12f, "Hello")
            val b = TestPdf.save(d)
            d.close()
            b
        }))
        val changed = PdfAccessibilityChecker.applyMetadataFixes(doc, title = "Annual Report", language = "en-US")
        assertTrue(changed >= 2)
        assertEquals("Annual Report", doc.documentInformation.title)
        assertEquals("en-US", doc.documentCatalog.language)

        val report = PdfAccessibilityChecker.check(doc)
        assertTrue(report.findings.none { it.code == AccessibilityCode.TITLE_MISSING })
        assertTrue(report.findings.none { it.code == AccessibilityCode.LANGUAGE_MISSING })
        doc.close()
    }

    @Test
    fun invalidLanguageTagIsReported() {
        val doc = TestPdf.newDocument()
        doc.documentCatalog.language = "english language"
        doc.documentInformation.title = "Doc"
        val report = PdfAccessibilityChecker.check(doc)
        assertTrue(report.findings.any { it.code == AccessibilityCode.LANGUAGE_INVALID })
        doc.close()
    }

    @Test
    fun taggedFigureWithoutAltTextIsReported() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 72f, 700f, 12f, "Hello")
        doc.documentCatalog.markInfo = com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkInfo().apply {
            isMarked = true
        }
        val root = PDStructureTreeRoot()
        val figure = PDStructureElement(StandardStructureTypes.Figure, root)
        root.appendKid(figure)
        doc.documentCatalog.structureTreeRoot = root

        val report = PdfAccessibilityChecker.check(doc)
        assertTrue(report.findings.any { it.code == AccessibilityCode.FIGURE_WITHOUT_ALT })
        assertTrue(report.findings.none { it.code == AccessibilityCode.NOT_TAGGED })

        figure.alternateDescription = "A bar chart of revenue by quarter"
        val fixed = PdfAccessibilityChecker.check(doc)
        assertTrue(fixed.findings.none { it.code == AccessibilityCode.FIGURE_WITHOUT_ALT })
        doc.close()
    }

    @Test
    fun pdfWithOnlyXmpTitleIsNotReportedAsUntitled() {
        val doc = TestPdf.newDocument()
        doc.documentCatalog.markInfo = com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkInfo().apply {
            isMarked = true
        }
        doc.documentCatalog.structureTreeRoot = PDStructureTreeRoot()
        // XMP is optional; if the helper cannot write a valid packet the title finding is allowed.
        val metadata = com.tom_roush.pdfbox.pdmodel.common.PDMetadata(doc)
        val xmp = """
            <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <dc:title><rdf:Alt><rdf:li xml:lang="x-default">XMP Only Title</rdf:li></rdf:Alt></dc:title>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
            <?xpacket end="w"?>
        """.trimIndent()
        metadata.importXMPMetadata(xmp.toByteArray())
        doc.documentCatalog.metadata = metadata

        val report = PdfAccessibilityChecker.check(doc)
        assertEquals("XMP Only Title", report.documentTitle)
        doc.close()
    }
}
