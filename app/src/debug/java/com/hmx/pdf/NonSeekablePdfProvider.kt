package com.hmx.pdf

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Debug-only fixture used by the Quick Preview instrumentation tests.
 *
 * It deliberately hands out a pipe instead of a seekable file descriptor, which is the provider
 * shape that forces the preview's bounded private-copy fallback. It is never part of a release
 * artifact; see `src/debug/AndroidManifest.xml`.
 */
class NonSeekablePdfProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "application/pdf"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        val row = cursor.newRow()
        for (column in columns) {
            when (column) {
                OpenableColumns.DISPLAY_NAME -> row.add("non-seekable.pdf")
                OpenableColumns.SIZE -> row.add(null)
                else -> row.add(null)
            }
        }
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val bytes = buildPdf()
        Thread({
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { output ->
                    output.write(bytes)
                    output.flush()
                }
            }
        }, "hmxpdf-non-seekable-pdf").apply { isDaemon = true }.start()
        return pipe[0]
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    /** A valid one-page PDF with a correct cross-reference table, built without PdfBox. */
    private fun buildPdf(): ByteArray {
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 200 280] >>"
        )
        val output = ByteArrayOutputStream()
        output.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))
        val offsets = IntArray(objects.size)
        objects.forEachIndexed { index, body ->
            offsets[index] = output.size()
            output.write("${index + 1} 0 obj\n$body\nendobj\n".toByteArray(Charsets.US_ASCII))
        }
        val xrefStart = output.size()
        output.write("xref\n0 ${objects.size + 1}\n".toByteArray(Charsets.US_ASCII))
        output.write("0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        offsets.forEach { offset ->
            output.write(
                String.format(Locale.US, "%010d 00000 n \n", offset).toByteArray(Charsets.US_ASCII)
            )
        }
        output.write(
            "trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n"
                .toByteArray(Charsets.US_ASCII)
        )
        return output.toByteArray()
    }
}
