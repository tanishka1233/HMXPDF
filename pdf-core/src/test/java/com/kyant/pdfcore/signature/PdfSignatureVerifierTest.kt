package com.kyant.pdfcore.signature

import com.kyant.pdfcore.TestPdf
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Date
import org.bouncycastle.asn1.x500.X500Name

class PdfSignatureVerifierTest {

    private val provider = BouncyCastleProvider().also {
        if (Security.getProvider(it.name) == null) Security.addProvider(it)
    }

    private fun signer(): Pair<java.security.KeyPair, X509Certificate> {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=HMXPDF Test Signer,O=HMXPDF")
        val builder = JcaX509v3CertificateBuilder(
            subject,
            BigInteger.valueOf(now),
            Date(now - 60_000L),
            Date(now + 365L * 24L * 60L * 60L * 1000L),
            subject,
            keys.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(keys.private)
        val certificate = JcaX509CertificateConverter().setProvider(provider).getCertificate(builder.build(signer))
        return keys to certificate
    }

    private fun signPdf(bytes: ByteArray, keys: java.security.KeyPair, certificate: X509Certificate): ByteArray {
        val doc = PDDocument.load(bytes)
        val signature = PDSignature().apply {
            setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
            setSubFilter(PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED)
            name = "HMXPDF Test Signer"
            reason = "Unit test"
            location = "Test suite"
            signDate = Calendar.getInstance()
        }
        doc.addSignature(signature, SignatureInterface { content: InputStream ->
            val generator = CMSSignedDataGenerator()
            generator.addSignerInfoGenerator(
                JcaSignerInfoGeneratorBuilder(
                    JcaDigestCalculatorProviderBuilder().setProvider(provider).build()
                ).build(
                    JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(keys.private),
                    certificate
                )
            )
            generator.addCertificates(JcaCertStore(listOf(certificate)))
            generator.generate(CMSProcessableByteArray(content.readBytes()), false).encoded
        })
        val out = ByteArrayOutputStream()
        doc.saveIncremental(out)
        doc.close()
        return out.toByteArray()
    }

    @Test
    fun verifiesRealDetachedSignatureAndSeparatesTrust() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 72f, 700f, 14f, "Signed content")
        val plain = TestPdf.save(doc)
        doc.close()
        val (keys, certificate) = signer()
        val signed = signPdf(plain, keys, certificate)

        // The self-signed signer is not in the platform trust store: it must be "valid, untrusted".
        val untrusted = PdfSignatureVerifier.verify(signed)
        assertNull(untrusted.error)
        assertTrue(untrusted.signed)
        assertEquals(1, untrusted.signatures.size)
        val signature = untrusted.signatures.single()
        assertEquals(PdfSignatureIntegrity.VALID, signature.integrity)
        assertEquals(PdfCertificateTrust.UNTRUSTED, signature.trust)
        assertEquals(PdfSignatureOverall.VALID_UNTRUSTED, signature.overall)
        assertTrue(signature.coversWholeDocument)
        assertEquals("HMXPDF Test Signer", signature.signerName)
        assertNotNull(signature.sha256Fingerprint)

        // Provisioning the certificate as an explicit anchor makes it trusted.
        val trusted = PdfSignatureVerifier.verify(signed, listOf(certificate))
        assertEquals(PdfCertificateTrust.TRUSTED, trusted.signatures.single().trust)
        assertEquals(PdfSignatureOverall.VALID_TRUSTED, trusted.signatures.single().overall)
    }

    @Test
    fun detectsTamperedSignedBytes() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 72f, 700f, 14f, "Signed content")
        doc.documentInformation.title = "Signed content"
        val plain = TestPdf.save(doc)
        doc.close()
        val (keys, certificate) = signer()
        val signed = signPdf(plain, keys, certificate)

        // Flip a character inside the page content stream, i.e. inside the signed byte range.
        // Flipping bytes in the reserved /Contents gap corrupts the CMS hex string instead and is
        // reported as "could not be interpreted", which is a different (and honest) outcome.
        val signedDoc = PDDocument.load(signed)
        val range = signedDoc.signatureDictionaries.single().byteRange
        signedDoc.close()
        val marker = "Signed content".toByteArray(Charsets.ISO_8859_1)
        val at = indexOf(signed, marker)
        assertTrue("signed text marker not found", at >= 0)
        assertTrue("signed text must be inside the signed range", at + marker.size <= range[1])

        val tampered = signed.copyOf()
        tampered[at + 3] = 'X'.code.toByte()
        assertFalse(tampered.contentEquals(signed))

        val report = PdfSignatureVerifier.verify(tampered, listOf(certificate))
        assertNull(report.error)
        assertTrue(
            "tampering must be detected, got " +
                "${report.signatures.map { it.integrity }} / " +
                report.signatures.flatMap { it.details + it.warnings },
            report.hasInvalidSignature
        )
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty()) return 0
        outer@ for (start in 0..haystack.size - needle.size) {
            for (offset in needle.indices) {
                if (haystack[start + offset] != needle[offset]) continue@outer
            }
            return start
        }
        return -1
    }

    @Test
    fun unsignedPdfIsNotReportedAsSigned() {
        val doc = TestPdf.newDocument()
        TestPdf.drawText(doc, 0, 72f, 700f, 14f, "No signature")
        val bytes = TestPdf.save(doc)
        doc.close()
        val report = PdfSignatureVerifier.verify(bytes)
        assertNull(report.error)
        assertFalse(report.signed)
        assertTrue(report.signatures.isEmpty())
    }

    @Test
    fun unreadableFileFailsSafely() {
        val report = PdfSignatureVerifier.verify(byteArrayOf(1, 2, 3, 4))
        assertNotNull(report.error)
        assertFalse(report.signed)
    }
}
