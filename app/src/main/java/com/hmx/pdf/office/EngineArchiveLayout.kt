package com.hmx.pdf.office

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Result of unpacking a tar stream: how much was written and how many files. */
internal data class EngineExtractResult(val files: Int, val bytes: Long)

/**
 * Where each entry of an engine bundle lands inside an engine directory. Both installers use it:
 *
 *   `<abi>/lib*.so`       -> `lib/`        (LO_LIB_DIR = $APP_DATA_DIR/lib)
 *   `program/…`, `share/…` -> same path    (bootstrap rc files, registry, UI configs)
 *   `unpack/…`            -> engine root   (etc/fonts, user/fonts, program/sofficerc, types)
 *
 * Any other ABI directory or unknown entry is ignored. Every destination is checked to stay
 * inside the engine directory (zip-slip).
 */
internal object EngineArchiveLayout {

    /** GNU long-name records are tiny; anything larger is not a bundle this installer accepts. */
    private const val MAX_LONG_NAME_BYTES = 1 shl 20

    fun destinationFor(root: File, abi: String, entryName: String): File? {
        val rel = entryName.replace('\\', '/').trimStart('.', '/')
        if (rel.isEmpty() || rel.endsWith("/")) return null
        val mapped = when {
            rel.startsWith("$abi/") -> "lib/" + rel.removePrefix("$abi/")
            rel.startsWith("program/") || rel.startsWith("share/") -> rel
            rel.startsWith("unpack/") -> rel.removePrefix("unpack/")
            else -> return null
        }
        val target = File(root, mapped)
        val rootPath = root.canonicalPath + File.separator
        if (!target.canonicalPath.startsWith(rootPath)) throw IOException("Unsafe archive entry: $entryName")
        return target
    }

    /**
     * Streams a (decompressed) ustar/GNU tar archive into [root]. Supports regular files and GNU
     * long names, which is all the engine bundles use. [maxBytes] guards against a pathological
     * archive; the pinned SHA-256 already authenticates the normal bundle.
     *
     * Returns the number of files written and their total size.
     */
    fun extractTar(
        input: InputStream,
        root: File,
        abi: String,
        maxBytes: Long = Long.MAX_VALUE,
        isCancelled: () -> Boolean = { false },
    ): EngineExtractResult {
        val header = ByteArray(512)
        var longName: String? = null
        var files = 0
        var bytes = 0L
        while (readFully(input, header) && header.any { it.toInt() != 0 }) {
            if (isCancelled()) throw java.util.concurrent.CancellationException()
            val name = longName ?: cString(header, 0, 100)
            longName = null
            val size = parseSize(cString(header, 124, 12))
            val type = header[156].toInt().toChar()
            val padded = paddedSize(size)
            if (type == 'L') {
                if (size > MAX_LONG_NAME_BYTES) throw IOException("Archive name is too long")
                val bytesForName = ByteArray(size.toInt())
                if (!readFully(input, bytesForName)) throw IOException("Truncated archive")
                skip(input, padded - size)
                longName = String(bytesForName, Charsets.UTF_8).trimEnd('\u0000')
                continue
            }
            val target = if (type == '0' || type == '\u0000') destinationFor(root, abi, name) else null
            if (target == null) {
                skip(input, padded)
                continue
            }
            if (size < 0 || size > maxBytes - bytes) throw IOException("Archive exceeds the size limit")
            target.parentFile?.mkdirs()
            target.outputStream().use { copyExactly(input, it, size) }
            skip(input, padded - size)
            files++
            bytes += size
        }
        return EngineExtractResult(files, bytes)
    }

    /**
     * Pre-extraction architecture proof: walk the tar headers, read only the first 20 bytes of
     * each required `.so` payload, and require its ELF class/machine to match [abi]. Nothing is
     * written to disk, so a large incompatible package can be rejected before extraction.
     */
    fun verifyArchitecture(input: InputStream, abi: String) {
        val expected = EngineAbi.fromAbi(abi)
            ?: throw OfficeEngineInstallException(
                OfficeEngineFailure.UNSUPPORTED_DEVICE,
                "No engine architecture for $abi",
            )
        val required = listOf("$abi/liblo-native-code.so", "$abi/libc++_shared.so")
        val seen = mutableSetOf<String>()
        val header = ByteArray(512)
        var longName: String? = null
        while (readFully(input, header) && header.any { it.toInt() != 0 }) {
            val name = longName ?: cString(header, 0, 100)
            longName = null
            val size = parseSize(cString(header, 124, 12))
            val type = header[156].toInt().toChar()
            val padded = paddedSize(size)
            if (type == 'L') {
                if (size > MAX_LONG_NAME_BYTES) throw IOException("Archive name is too long")
                val nameBytes = ByteArray(size.toInt())
                if (!readFully(input, nameBytes)) throw IOException("Truncated archive")
                skip(input, padded - size)
                longName = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000')
                continue
            }
            if ((type == '0' || type == '\u0000') && name in required) {
                if (size < EngineElf.HEADER_BYTES) {
                    throw OfficeEngineInstallException(
                        OfficeEngineFailure.WRONG_ARCHITECTURE,
                        "Engine library is too small to identify",
                    )
                }
                val elf = ByteArray(EngineElf.HEADER_BYTES)
                if (!readFully(input, elf)) throw IOException("Truncated archive")
                if (EngineElf.identify(elf) != expected) {
                    throw OfficeEngineInstallException(
                        OfficeEngineFailure.WRONG_ARCHITECTURE,
                        "Engine package architecture does not match $abi",
                    )
                }
                seen += name
                skip(input, padded - elf.size)
                if (seen.size == required.size) return
            } else {
                skip(input, padded)
            }
        }
        throw OfficeEngineInstallException(
            OfficeEngineFailure.VERIFICATION,
            "Engine package is missing native libraries for $abi",
        )
    }

    private fun paddedSize(size: Long): Long {
        if (size < 0 || size > Long.MAX_VALUE - 511) {
            throw IOException("Unsupported archive entry size")
        }
        return (size + 511) / 512 * 512
    }

    private fun parseSize(raw: String): Long {
        val text = raw.trim().trimEnd('\u0000').trim()
        if (text.isEmpty()) return 0
        return try {
            text.toLong(8)
        } catch (e: NumberFormatException) {
            throw IOException("Unsupported archive entry size")
        }
    }

    private fun cString(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var read = 0
        while (read < buf.size) {
            val n = input.read(buf, read, buf.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun copyExactly(input: InputStream, out: OutputStream, size: Long) {
        val buf = ByteArray(1 shl 16)
        var left = size
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Truncated archive")
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun skip(input: InputStream, count: Long) {
        var left = count
        val buf = ByteArray(8192)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Truncated archive")
            left -= n
        }
    }
}
