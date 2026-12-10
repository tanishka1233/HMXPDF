package com.hmx.pdf.office

import java.io.InputStream
import java.security.MessageDigest

/** Pure verification predicate shared by the streaming downloader and JVM regression tests. */
internal object OfficeEngineArchiveVerifier {
    private const val BUFFER_BYTES = 1 shl 16

    fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        update(digest, input)
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun update(digest: MessageDigest, input: InputStream) {
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }

    fun matches(
        actualBytes: Long,
        actualSha256: String,
        bundle: OfficeEngineManifest.Bundle
    ): Boolean = actualBytes == bundle.sizeBytes &&
        actualSha256.equals(bundle.sha256, ignoreCase = true)
}
