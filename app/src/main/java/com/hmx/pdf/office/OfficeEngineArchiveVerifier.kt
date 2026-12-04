package com.hmx.pdf.office

/**
 * Verifies a completed resumable download before it is allowed to reach extraction. Pure so the
 * size/checksum rules are unit-tested without a network or Android context.
 */
object OfficeEngineArchiveVerifier {

    fun verify(
        actualBytes: Long,
        expectedBytes: Long,
        actualSha256: String,
        expectedSha256: String,
    ) {
        if (actualBytes != expectedBytes) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.DOWNLOAD_INCOMPLETE,
                "Download incomplete ($actualBytes of $expectedBytes bytes)",
            )
        }
        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
            throw OfficeEngineInstallException(
                OfficeEngineFailure.CHECKSUM,
                "Download verification failed (checksum mismatch)",
            )
        }
    }
}
