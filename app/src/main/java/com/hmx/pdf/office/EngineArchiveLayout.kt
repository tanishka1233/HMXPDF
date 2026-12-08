package com.hmx.pdf.office

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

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
    private const val TAR_BLOCK_BYTES = 512L
    private const val MAX_ENTRIES = 4096
    private const val MAX_LONG_NAME_BYTES = 4096L
    private const val BUFFER_BYTES = 1 shl 16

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
     * long names, which is all the engine bundles use. Returns the number of files written.
     */
    fun extractTar(
        input: InputStream,
        root: File,
        abi: String,
        maxExpandedBytes: Long,
        maxExtractedBytes: Long,
        isCancelled: () -> Boolean = { false }
    ): Int {
        require(maxExpandedBytes > 0L)
        require(maxExtractedBytes > 0L)
        val header = ByteArray(512)
        var longName: String? = null
        var entries = 0
        var files = 0
        var expandedBytes = 0L
        var extractedBytes = 0L
        val copyBuffer = ByteArray(BUFFER_BYTES)
        val skipBuffer = ByteArray(8192)
        while (true) {
            if (!readFully(input, header)) break
            expandedBytes += TAR_BLOCK_BYTES
            if (expandedBytes > maxExpandedBytes) throw IOException("Expanded engine exceeds its verified size limit")
            if (header.none { it.toInt() != 0 }) break
            if (isCancelled()) throw java.util.concurrent.CancellationException()
            if (++entries > MAX_ENTRIES) throw IOException("Tar archive contains too many entries")
            val name = longName ?: cString(header, 0, 100)
            longName = null
            val size = cString(header, 124, 12).trim().ifEmpty { "0" }.toLongOrNull(8)
                ?: throw IOException("Invalid tar entry size")
            if (size < 0L || size > maxExpandedBytes) throw IOException("Invalid tar entry size")
            val type = header[156].toInt().toChar()
            if (size > Long.MAX_VALUE - (TAR_BLOCK_BYTES - 1)) throw IOException("Invalid tar entry size")
            val padded = (size + TAR_BLOCK_BYTES - 1) / TAR_BLOCK_BYTES * TAR_BLOCK_BYTES
            if (type == 'L') {
                if (size > MAX_LONG_NAME_BYTES) throw IOException("Tar long-name entry is too large")
                val bytes = ByteArray(size.toInt())
                if (!readFully(input, bytes)) throw IOException("Truncated archive")
                expandedBytes += size
                skip(input, padded - size, skipBuffer, isCancelled).also { expandedBytes += it }
                longName = String(bytes, Charsets.UTF_8).trimEnd('\u0000')
                continue
            }
            val target = if (type == '0' || type == '\u0000') destinationFor(root, abi, name) else null
            if (target == null) {
                skip(input, padded, skipBuffer, isCancelled).also { expandedBytes += it }
                continue
            }
            if (size > maxExtractedBytes - extractedBytes) throw IOException("Extracted engine exceeds its verified size limit")
            val parent = target.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                throw IOException("Cannot create extraction directory")
            }
            target.outputStream().use { output ->
                copyExactly(input, output, size, copyBuffer, isCancelled)
                expandedBytes += size
            }
            skip(input, padded - size, skipBuffer, isCancelled).also { expandedBytes += it }
            extractedBytes += size
            files++
            if (expandedBytes > maxExpandedBytes) throw IOException("Expanded engine exceeds its verified size limit")
        }
        // Consume the complete XZ stream, including tar padding and the XZ check trailer. This
        // makes decoder integrity errors observable instead of stopping at the first zero block.
        val drain = ByteArray(BUFFER_BYTES)
        while (true) {
            if (isCancelled()) throw java.util.concurrent.CancellationException()
            val count = input.read(drain)
            if (count < 0) break
            expandedBytes += count
            if (expandedBytes > maxExpandedBytes) throw IOException("Expanded engine exceeds its verified size limit")
        }
        if (expandedBytes != maxExpandedBytes) throw IOException("Expanded archive size does not match its manifest")
        if (extractedBytes != maxExtractedBytes) throw IOException("Extracted engine size does not match its manifest")
        return files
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
            if (n < 0) {
                if (read == 0) return false
                throw IOException("Truncated archive")
            }
            read += n
        }
        return true
    }

    private fun copyExactly(
        input: InputStream,
        out: OutputStream,
        size: Long,
        buf: ByteArray,
        isCancelled: () -> Boolean
    ) {
        var left = size
        while (left > 0) {
            if (isCancelled()) throw java.util.concurrent.CancellationException()
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Truncated archive")
            out.write(buf, 0, n)
            left -= n
        }
    }

    private fun skip(input: InputStream, count: Long, buf: ByteArray, isCancelled: () -> Boolean): Long {
        var left = count
        while (left > 0) {
            if (isCancelled()) throw java.util.concurrent.CancellationException()
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Truncated archive")
            left -= n
        }
        return count
    }
}
