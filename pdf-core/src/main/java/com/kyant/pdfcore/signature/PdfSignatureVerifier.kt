package com.kyant.pdfcore.signature

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509CRLConverter
import org.bouncycastle.cms.CMSSignedDataParser
import org.bouncycastle.cms.CMSTypedStream
import org.bouncycastle.cms.SignerInformation
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.cert.CertPathValidator
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Cryptographic verification of the digital signatures already present in a PDF.
 *
 * This is deliberately conservative:
 * - A signature field alone is never reported as verified. [PdfSignatureReport.signed] is true only
 *   when the document actually contains signature dictionaries.
 * - Cryptographic integrity and certificate trust are reported separately. A self-signed or
 *   otherwise untrusted certificate can produce a cryptographically valid signature; it is shown as
 *   "valid, untrusted", never as "verified identity".
 * - Nothing is fetched from the network. Revocation is reported only from CRLs embedded in the
 *   signature, otherwise it is "unknown".
 * - The document is opened read-only; verification never writes to it.
 *
 * The verifier is independent of Android UI and can be unit-tested on the JVM.
 */
object PdfSignatureVerifier {

    /** Files larger than this are reported as unverifiable instead of risking a large allocation. */
    private const val MAX_BYTES = 256L * 1024L * 1024L

    private val bc by lazy { BouncyCastleProvider() }

    fun verify(file: File, trustAnchors: Collection<X509Certificate>? = null): PdfSignatureReport {
        if (!file.isFile) return PdfSignatureReport(error = "The document could not be read.")
        if (file.length() > MAX_BYTES) {
            return PdfSignatureReport(
                error = "The document is too large to verify on this device."
            )
        }
        val bytes = runCatching { file.readBytes() }.getOrElse {
            return PdfSignatureReport(error = "The document could not be read.")
        }
        return verify(bytes, trustAnchors)
    }

    fun verify(bytes: ByteArray, trustAnchors: Collection<X509Certificate>? = null): PdfSignatureReport {
        val signatures = runCatching {
            PDDocument.load(ByteArrayInputStream(bytes)).use { it.signatureDictionaries }
        }.getOrElse {
            return PdfSignatureReport(error = "This PDF could not be parsed; signatures were not checked.")
        }

        if (signatures.isEmpty()) {
            return PdfSignatureReport(signed = false, signatures = emptyList())
        }

        val anchors = trustAnchors ?: runCatching { systemTrustAnchors() }.getOrDefault(emptyList())
        val anchorSet = anchors.map { TrustAnchor(it, null) }.toSet()

        val results = signatures.mapIndexed { index, signature ->
            runCatching { verifyOne(bytes, signature, anchorSet) }
                .getOrElse { error ->
                    PdfSignatureVerification(
                        fieldName = runCatching { signature.name }.getOrNull(),
                        integrity = PdfSignatureIntegrity.UNKNOWN,
                        trust = PdfCertificateTrust.UNKNOWN,
                        certificateValidity = PdfCertificateValidity.UNKNOWN,
                        revocation = PdfRevocationStatus.UNKNOWN,
                        overall = PdfSignatureOverall.UNKNOWN,
                        details = listOf("The signature could not be interpreted."),
                        warnings = listOf(error.message ?: error.javaClass.simpleName)
                    )
                }
        }.sortedBy { it.signingTime ?: Long.MAX_VALUE }

        val fileSize = bytes.size.toLong()
        val lastEnd = results.filter { it.byteRangeEnd > 0L }.maxOfOrNull { it.byteRangeEnd } ?: 0L
        val trailing = lastEnd in 1 until fileSize && bytes.copyOfRange(lastEnd.toInt(), bytes.size)
            .all { it == 0.toByte() || it == '\r'.code.toByte() || it == '\n'.code.toByte() || it == ' '.code.toByte() }

        return PdfSignatureReport(
            signed = true,
            signatures = results,
            documentModifiedAfterLastSignature = lastEnd in 1 until fileSize && !trailing,
            documentLength = fileSize
        )
    }

    // ── One signature ────────────────────────────────────────────────────────────────────

    private fun verifyOne(
        pdf: ByteArray,
        signature: PDSignature,
        anchors: Set<TrustAnchor>
    ): PdfSignatureVerification {
        val details = ArrayList<String>()
        val warnings = ArrayList<String>()

        val byteRange = signature.byteRange
        if (byteRange.size != 4 || byteRange.any { it < 0 }) {
            return unknownSignature(signature, "The signature has no valid byte range.", warnings)
        }
        val rangeStart = byteRange[0].toLong()
        val rangeStart2 = byteRange[2].toLong()
        val rangeLength2 = byteRange[3].toLong()
        val rangeEnd = rangeStart2 + rangeLength2
        if (rangeStart != 0L || rangeLength2 <= 0L || rangeEnd > pdf.size) {
            return unknownSignature(signature, "The signature byte range is outside the document.", warnings)
        }
        details += "Signed bytes cover ${rangeEnd} of ${pdf.size} bytes."

        val signedContent = runCatching { signature.getSignedContent(pdf) }.getOrNull()
        val contents = runCatching { signature.getContents(pdf) }.getOrNull()
        if (signedContent == null || contents == null || contents.isEmpty()) {
            return unknownSignature(signature, "The signature contents could not be read.", warnings)
        }

        val digestProvider = JcaDigestCalculatorProviderBuilder().setProvider(bc).build()
        val parser = runCatching {
            CMSSignedDataParser(
                digestProvider,
                CMSTypedStream(ByteArrayInputStream(signedContent)),
                ByteArrayInputStream(contents)
            )
        }.getOrElse { error ->
            return unknownSignature(signature, "The signature block is malformed: ${error.message}", warnings)
        }

        try {
            // The streaming parser only hashes content that is actually read from the supplied
            // content stream. Drain it once so the message-digest attribute covers the real bytes;
            // skipping this verifies against the digest of an empty message.
            runCatching { parser.signedContent?.drain() }.getOrElse { error ->
                return unknownSignature(signature, "The signed content could not be read: ${error.message}", warnings)
            }

            val signers = parser.signerInfos.signers
            if (signers.isEmpty()) {
                return unknownSignature(signature, "The signature block contains no signer.", warnings)
            }
            val signer = signers.first()
            @Suppress("UNCHECKED_CAST")
            val certificates = (parser.certificates as? org.bouncycastle.util.Store<X509CertificateHolder>)
                ?.getMatches(
                    signer.getSID() as org.bouncycastle.util.Selector<X509CertificateHolder>
                ).orEmpty()
                .mapNotNull { holder ->
                    runCatching { JcaX509CertificateConverter().setProvider(bc).getCertificate(holder) }.getOrNull()
                }
            val cert = certificates.firstOrNull()
                ?: return unknownSignature(signature, "The signing certificate is missing.", warnings)

            val integrity = runCatching {
                val verifier = JcaSimpleSignerInfoVerifierBuilder().setProvider(bc).build(cert)
                if (signer.verify(verifier)) PdfSignatureIntegrity.VALID else PdfSignatureIntegrity.INVALID
            }.getOrElse { error ->
                warnings += "Signature check failed: ${error.message ?: error.javaClass.simpleName}"
                PdfSignatureIntegrity.INVALID
            }

            val signingTime = cmsSigningTime(signer) ?: signature.signDate?.timeInMillis
            if (signingTime != null) {
                details += "Signing time: ${formatDate(signingTime)}"
                if (signingTime > System.currentTimeMillis() + 86_400_000L) {
                    warnings += "The signing time is in the future."
                }
            } else {
                warnings += "The signing time is not recorded."
            }

            val validity = certificateValidity(cert, signingTime)
            val chain = chainFor(cert, parser)
            val trust = trustFor(cert, chain, anchors, signingTime)
            val revocation = revocationFor(cert, chain, parser, signingTime ?: System.currentTimeMillis())

            if (rangeEnd < pdf.size) {
                warnings += "This signature covers an earlier revision; the document has later changes."
            }

            val overall = overallOf(integrity, trust, validity, revocation)
            return PdfSignatureVerification(
                fieldName = signature.name?.takeIf { it.isNotBlank() },
                reason = signature.reason?.takeIf { it.isNotBlank() },
                location = signature.location?.takeIf { it.isNotBlank() },
                signingTime = signingTime,
                integrity = integrity,
                trust = trust,
                certificateValidity = validity,
                revocation = revocation,
                overall = overall,
                signerName = certificateName(cert),
                signerSubject = cert.subjectX500Principal.name,
                signerIssuer = cert.issuerX500Principal.name,
                signerSerialNumber = cert.serialNumber.toString(16).uppercase(Locale.ROOT),
                notBefore = cert.notBefore?.time,
                notAfter = cert.notAfter?.time,
                signatureAlgorithm = runCatching { cert.sigAlgName }.getOrNull(),
                sha256Fingerprint = runCatching {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest(cert.encoded)
                        .joinToString("") { "%02X".format(it) }
                }.getOrNull(),
                byteRangeStart = rangeStart,
                byteRangeEnd = rangeEnd,
                coversWholeDocument = rangeEnd >= pdf.size,
                details = details,
                warnings = warnings
            )
        } finally {
            runCatching { parser.close() }
        }
    }

    private fun unknownSignature(
        signature: PDSignature,
        detail: String,
        warnings: MutableList<String>
    ) = PdfSignatureVerification(
        fieldName = runCatching { signature.name }.getOrNull(),
        integrity = PdfSignatureIntegrity.UNKNOWN,
        trust = PdfCertificateTrust.UNKNOWN,
        certificateValidity = PdfCertificateValidity.UNKNOWN,
        revocation = PdfRevocationStatus.UNKNOWN,
        overall = PdfSignatureOverall.UNKNOWN,
        details = listOf(detail),
        warnings = warnings.toList()
    )

    // ── Certificates ─────────────────────────────────────────────────────────────────────

    private fun cmsSigningTime(signer: SignerInformation): Long? = runCatching {
        val attr = signer.signedAttributes?.get(PKCSObjectIdentifiers.pkcs_9_at_signingTime)
            ?: return@runCatching null
        val value = attr.attrValues.getObjectAt(0)
        org.bouncycastle.asn1.cms.Time.getInstance(value).date.time
    }.getOrNull()

    private fun certificateValidity(cert: X509Certificate, signingTime: Long?): PdfCertificateValidity {
        val at = Date(signingTime ?: System.currentTimeMillis())
        return runCatching {
            cert.checkValidity(at)
            PdfCertificateValidity.VALID
        }.getOrElse {
            val now = System.currentTimeMillis()
            when {
                cert.notAfter != null && cert.notAfter.time < now -> PdfCertificateValidity.EXPIRED
                cert.notBefore != null && cert.notBefore.time > now -> PdfCertificateValidity.NOT_YET_VALID
                cert.notAfter != null && cert.notAfter.time < (signingTime ?: now) -> PdfCertificateValidity.EXPIRED
                else -> PdfCertificateValidity.UNKNOWN
            }
        }
    }

    private fun chainFor(
        signer: X509Certificate,
        parser: CMSSignedDataParser
    ): List<X509Certificate> {
        @Suppress("UNCHECKED_CAST")
        val all = (parser.certificates as? org.bouncycastle.util.Store<X509CertificateHolder>)
            ?.getMatches(null).orEmpty()
            .mapNotNull { holder ->
                runCatching { JcaX509CertificateConverter().setProvider(bc).getCertificate(holder) }.getOrNull()
            }
        val chain = ArrayList<X509Certificate>().apply { add(signer) }
        var current = signer
        while (chain.size < 10 && current.subjectX500Principal != current.issuerX500Principal) {
            val issuer = all.firstOrNull {
                it.subjectX500Principal == current.issuerX500Principal && it != current
            } ?: break
            if (chain.any { it == issuer }) break
            chain += issuer
            current = issuer
        }
        return chain
    }

    private fun trustFor(
        signer: X509Certificate,
        chain: List<X509Certificate>,
        anchors: Set<TrustAnchor>,
        signingTime: Long?
    ): PdfCertificateTrust {
        if (anchors.isEmpty()) return PdfCertificateTrust.UNKNOWN
        return runCatching {
            // A self-signed certificate can be provisioned as the anchor itself.
            if (anchors.any { it.trustedCert == signer }) return PdfCertificateTrust.TRUSTED
            // The trust anchor itself is not part of a PKIX path.
            val pathCerts = chain.toMutableList()
            if (pathCerts.size > 1 &&
                pathCerts.last().subjectX500Principal == pathCerts.last().issuerX500Principal
            ) {
                pathCerts.removeAt(pathCerts.lastIndex)
            }
            val certPath = CertificateFactory.getInstance("X.509").generateCertPath(pathCerts)
            val params = PKIXParameters(anchors).apply {
                isRevocationEnabled = false
                date = Date(signingTime ?: System.currentTimeMillis())
            }
            CertPathValidator.getInstance("PKIX").validate(certPath, params)
            PdfCertificateTrust.TRUSTED
        }.getOrElse {
            PdfCertificateTrust.UNTRUSTED
        }
    }

    private fun revocationFor(
        cert: X509Certificate,
        chain: List<X509Certificate>,
        parser: CMSSignedDataParser,
        at: Long
    ): PdfRevocationStatus {
        @Suppress("UNCHECKED_CAST")
        val crls = (parser.getCRLs() as? org.bouncycastle.util.Store<org.bouncycastle.cert.X509CRLHolder>)
            ?.getMatches(null).orEmpty()
        if (crls.isEmpty()) return PdfRevocationStatus.UNKNOWN
        val issuer = chain.firstOrNull { it.subjectX500Principal == cert.issuerX500Principal }
            ?: return PdfRevocationStatus.UNKNOWN
        var sawUsable = false
        for (holder in crls) {
            val crl: X509CRL = runCatching {
                JcaX509CRLConverter().setProvider(bc).getCRL(holder)
            }.getOrNull() ?: continue
            if (crl.issuerX500Principal != cert.issuerX500Principal) continue
            if (runCatching { crl.verify(issuer.publicKey) }.isFailure) continue
            sawUsable = true
            val revoked = runCatching { crl.getRevokedCertificate(cert.serialNumber) }.getOrNull()
            if (revoked != null && !revoked.revocationDate.after(Date(at))) {
                return PdfRevocationStatus.REVOKED
            }
            val next = crl.nextUpdate
            if (next != null && next.before(Date(at))) return PdfRevocationStatus.UNKNOWN
        }
        return if (sawUsable) PdfRevocationStatus.GOOD else PdfRevocationStatus.UNKNOWN
    }

    private fun overallOf(
        integrity: PdfSignatureIntegrity,
        trust: PdfCertificateTrust,
        validity: PdfCertificateValidity,
        revocation: PdfRevocationStatus
    ): PdfSignatureOverall = when {
        integrity == PdfSignatureIntegrity.INVALID -> PdfSignatureOverall.INVALID
        revocation == PdfRevocationStatus.REVOKED -> PdfSignatureOverall.REVOKED
        validity == PdfCertificateValidity.EXPIRED ||
            validity == PdfCertificateValidity.NOT_YET_VALID -> PdfSignatureOverall.EXPIRED
        integrity == PdfSignatureIntegrity.UNKNOWN -> PdfSignatureOverall.UNKNOWN
        trust == PdfCertificateTrust.TRUSTED -> PdfSignatureOverall.VALID_TRUSTED
        trust == PdfCertificateTrust.UNTRUSTED -> PdfSignatureOverall.VALID_UNTRUSTED
        else -> PdfSignatureOverall.UNKNOWN
    }

    private fun certificateName(cert: X509Certificate): String? {
        val dn = cert.subjectX500Principal.name
        return dn.split(",").firstOrNull { it.trim().startsWith("CN=") }
            ?.substringAfter("CN=")?.trim()?.takeIf { it.isNotBlank() }
            ?: dn.takeIf { it.isNotBlank() }
    }

    private fun systemTrustAnchors(): Collection<X509Certificate> {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        val tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            ?: return emptyList()
        return tm.acceptedIssuers.toList()
    }

    private fun formatDate(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date(time))
}

enum class PdfSignatureIntegrity { VALID, INVALID, UNKNOWN }

enum class PdfCertificateTrust { TRUSTED, UNTRUSTED, UNKNOWN }

enum class PdfCertificateValidity { VALID, EXPIRED, NOT_YET_VALID, UNKNOWN }

enum class PdfRevocationStatus { GOOD, REVOKED, UNKNOWN }

enum class PdfSignatureOverall {
    VALID_TRUSTED,
    VALID_UNTRUSTED,
    EXPIRED,
    REVOKED,
    INVALID,
    UNKNOWN
}

data class PdfSignatureVerification(
    val fieldName: String? = null,
    val reason: String? = null,
    val location: String? = null,
    val signingTime: Long? = null,
    val integrity: PdfSignatureIntegrity = PdfSignatureIntegrity.UNKNOWN,
    val trust: PdfCertificateTrust = PdfCertificateTrust.UNKNOWN,
    val certificateValidity: PdfCertificateValidity = PdfCertificateValidity.UNKNOWN,
    val revocation: PdfRevocationStatus = PdfRevocationStatus.UNKNOWN,
    val overall: PdfSignatureOverall = PdfSignatureOverall.UNKNOWN,
    val signerName: String? = null,
    val signerSubject: String? = null,
    val signerIssuer: String? = null,
    val signerSerialNumber: String? = null,
    val notBefore: Long? = null,
    val notAfter: Long? = null,
    val signatureAlgorithm: String? = null,
    val sha256Fingerprint: String? = null,
    val byteRangeStart: Long = 0L,
    val byteRangeEnd: Long = 0L,
    val coversWholeDocument: Boolean = false,
    val details: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

data class PdfSignatureReport(
    val signed: Boolean = false,
    val signatures: List<PdfSignatureVerification> = emptyList(),
    val documentModifiedAfterLastSignature: Boolean = false,
    val documentLength: Long = 0L,
    val error: String? = null
) {
    val hasInvalidSignature: Boolean
        get() = signatures.any { it.integrity == PdfSignatureIntegrity.INVALID }
}
