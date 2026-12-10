package com.hmx.pdf.engine

import com.hmx.pdf.office.OfficeEngine
import com.hmx.pdf.utils.DocumentFormat
import com.hmx.pdf.utils.DocumentResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentEnginePolicyTest {

    private fun descriptor(
        id: String,
        priority: Int,
        formats: Set<DocumentFormat> = setOf(DocumentFormat.DOCX),
        capabilities: Set<DocumentEngineCapability> = setOf(DocumentEngineCapability.CONVERT_TO_PDF),
        optional: Boolean = true
) = DocumentEngineDescriptor(id, id, priority, capabilities, formats, optional)

    @Test
    fun ordersByPriorityThenStableIdRatherThanRegistrationOrder() {
        val descriptors = listOf(
            descriptor("builtin", 0, optional = false),
            descriptor("z-custom", 50),
            descriptor("libreoffice", 100),
            descriptor("a-custom", 50)
        )

        val first = DocumentEnginePolicy.select(
            DocumentFormat.DOCX,
            DocumentEngineCapability.CONVERT_TO_PDF,
            descriptors,
            availableIds = descriptors.mapTo(mutableSetOf()) { it.id }
        )
        val reversed = DocumentEnginePolicy.select(
            DocumentFormat.DOCX,
            DocumentEngineCapability.CONVERT_TO_PDF,
            descriptors.reversed(),
            availableIds = descriptors.mapTo(mutableSetOf()) { it.id }
        )

        assertEquals(listOf("libreoffice", "a-custom", "z-custom", "builtin"), first.map { it.id })
        assertEquals(first, reversed)
    }

    @Test
    fun filtersByFormatAvailabilityAndExplicitExclusion() {
        val descriptors = listOf(
            descriptor("available", 10),
            descriptor("disabled", 20),
            descriptor("wrong-format", 30, formats = setOf(DocumentFormat.XLSX))
        )

        val selected = DocumentEnginePolicy.select(
            DocumentFormat.DOCX,
            DocumentEngineCapability.CONVERT_TO_PDF,
            descriptors,
            availableIds = descriptors.mapTo(mutableSetOf()) { it.id },
            excludedIds = setOf("disabled")
        )

        assertEquals(listOf("available"), selected.map { it.id })
    }

    @Test
    fun nullOrUnregisteredFormatHasNoCandidates() {
        val engine = descriptor("office", 10)
        assertTrue(
            DocumentEnginePolicy.select(
                null,
                DocumentEngineCapability.CONVERT_TO_PDF,
                listOf(engine),
                availableIds = setOf(engine.id)
            ).isEmpty()
        )
        assertTrue(
            DocumentEnginePolicy.select(
                DocumentFormat.PDF,
                DocumentEngineCapability.CONVERT_TO_PDF,
                listOf(engine),
                availableIds = setOf(engine.id)
            ).isEmpty()
        )
    }

    @Test
    fun optionalOfficeAdapterRecognizesEveryResolverOfficeExtension() {
        val extensions = listOf(
            "doc", "docx", "docm", "dot", "dotx", "dotm", "odt", "ott", "rtf",
            "xls", "xlsx", "xlsm", "xlsb", "xlt", "xltx", "xltm", "ods", "ots",
            "ppt", "pptx", "pptm", "pps", "ppsx", "ppsm", "pot", "potx", "potm",
            "odg", "odp", "otp"
        )

        extensions.forEach { extension ->
            assertNotNull("Office extension .$extension is not in DocumentResolver", DocumentResolver.formatForExtension(extension))
            assertTrue("Office resolver extension .$extension is not attempted", OfficeEngine.isOfficeFile("source.$extension"))
        }
    }

    @Test
    fun failedAndDeclinedEnginesFallThroughToFirstSuccess() {
        val office = descriptor("libreoffice", 100)
        val builtin = descriptor("hmxpdf-builtin", 0, optional = false)
        val calls = mutableListOf<String>()

        val result = DocumentEnginePolicy.firstSuccess(listOf(office, builtin)) { engine ->
            calls += engine.id
            when (engine.id) {
                office.id -> DocumentEngineAttempt.Failure(IllegalStateException("engine crash"))
                else -> DocumentEngineAttempt.Success("converted.pdf")
            }
        }

        assertEquals(listOf(office.id, builtin.id), calls)
        assertEquals(DocumentEngineExecution.Success(builtin.id, "converted.pdf"), result)
    }

    @Test
    fun declinedOptionalEngineFallsThroughWithoutRecordingAFailure() {
        val office = descriptor("libreoffice", 100)
        val builtin = descriptor("hmxpdf-builtin", 0, optional = false)

        val result = DocumentEnginePolicy.firstSuccess(listOf(office, builtin)) {
            if (it.id == office.id) DocumentEngineAttempt.Unsupported
            else DocumentEngineAttempt.Success("builtin.pdf")
        }

        assertEquals(DocumentEngineExecution.Success(builtin.id, "builtin.pdf"), result)
    }

    @Test
    fun exhaustedAttemptsPreserveFailuresAndReportAllDeclinesSeparately() {
        val office = descriptor("libreoffice", 100)
        val builtin = descriptor("hmxpdf-builtin", 0, optional = false)
        val failure = IllegalArgumentException("unsupported package")

        val failed = DocumentEnginePolicy.firstSuccess(listOf(office, builtin)) {
            if (it.id == office.id) DocumentEngineAttempt.Unsupported
            else DocumentEngineAttempt.Failure(failure)
        }
        assertTrue(failed is DocumentEngineExecution.Failed)
        assertEquals(listOf(builtin.id to failure), (failed as DocumentEngineExecution.Failed).failures)

        val declined = DocumentEnginePolicy.firstSuccess(listOf(office, builtin)) {
            DocumentEngineAttempt.Unsupported
        }
        assertEquals(DocumentEngineExecution.NoEngine, declined)
    }
}
