package com.hmx.pdf.office

import org.tukaani.xz.CorruptedInputException
import org.tukaani.xz.MemoryLimitException
import org.tukaani.xz.UnsupportedOptionsException
import org.tukaani.xz.XZFormatException
import java.io.EOFException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * User-visible reasons an Office engine installation can fail. These are deliberately coarse:
 * the Settings UI maps each value to a fixed, translated sentence, so no internal exception
 * text, file path or archive entry can leak into the UI.
 *
 * Wire format: the worker stores [name] in WorkManager output data; the state mapper decodes it.
 */
enum class OfficeEngineFailure {
    STORAGE,
    MEMORY,
    DOWNLOAD_INCOMPLETE,
    CHECKSUM,
    PERMISSION,
    UNSUPPORTED_ARCHIVE,
    WRONG_ARCHITECTURE,
    EXTRACTION,
    VERIFICATION,
    NETWORK,
    ALREADY_RUNNING,
    UNSUPPORTED_DEVICE,
    UNKNOWN,
    ;

    companion object {
        fun fromKey(key: String?): OfficeEngineFailure? =
            values().firstOrNull { it.name == key }
    }
}

/**
 * Internal exception carrying a classified failure. Its [message] is only for logs/tests; the UI
 * never renders it.
 */
class OfficeEngineInstallException(
    val failure: OfficeEngineFailure,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Turns low-level exceptions into the classified failures above. Pure JVM code so the mapping is
 * unit-testable without Android. Classification is intentionally by *context/type* first, then by
 * well-known errno text, never by exposing the raw message.
 */
object OfficeEngineErrors {

    fun classify(t: Throwable): OfficeEngineFailure {
        if (t is OfficeEngineInstallException) return t.failure
        if (t is OutOfMemoryError) return OfficeEngineFailure.MEMORY
        if (t is MemoryLimitException) return OfficeEngineFailure.MEMORY
        if (t is SecurityException) return OfficeEngineFailure.PERMISSION

        val message = (t.message ?: "").lowercase()
        if (message.contains("enospc") || message.contains("no space left") ||
            message.contains("not enough free storage") || message.contains("disk full")
        ) {
            return OfficeEngineFailure.STORAGE
        }
        if (message.contains("permission denied") || message.contains("eacces") ||
            message.contains("eperm") || message.contains("operation not permitted")
        ) {
            return OfficeEngineFailure.PERMISSION
        }
        if (message.contains("architecture mismatch") || message.contains("wrong abi") ||
            message.contains("incompatible engine")
        ) {
            return OfficeEngineFailure.WRONG_ARCHITECTURE
        }
        if (t is XZFormatException || t is CorruptedInputException ||
            t is UnsupportedOptionsException ||
            message.contains("truncated archive") || message.contains("unsafe archive entry") ||
            message.contains("archive exceeds")
        ) {
            return OfficeEngineFailure.UNSUPPORTED_ARCHIVE
        }
        if (t is UnknownHostException || t is ConnectException || t is SocketTimeoutException) {
            return OfficeEngineFailure.NETWORK
        }
        if (t is EOFException) return OfficeEngineFailure.DOWNLOAD_INCOMPLETE
        if (t is FileNotFoundException) return OfficeEngineFailure.EXTRACTION
        if (t is IOException) return OfficeEngineFailure.EXTRACTION
        return OfficeEngineFailure.UNKNOWN
    }
}
