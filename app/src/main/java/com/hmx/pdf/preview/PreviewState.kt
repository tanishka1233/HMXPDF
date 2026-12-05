package com.hmx.pdf.preview

import android.graphics.Bitmap

/** One page's natural size, in PDF points, used to reserve the right shape before it renders. */
data class PreviewPageSize(val width: Int, val height: Int) {
    /** Width / height; portrait A4 when the renderer could not report a size. */
    val aspect: Float
        get() = if (width > 0 && height > 0) width.toFloat() / height.toFloat() else 1f / 1.414f
}

/**
 * Everything the Quick Preview card can show. The loading/ready/problem split mirrors the three
 * honest outcomes: a preview is being prepared, a real page is on screen, or the app says exactly
 * why it cannot draw one and offers Open.
 */
sealed interface PreviewState {
    val name: String?
    val sizeBytes: Long

    data class Loading(
        override val name: String?,
        override val sizeBytes: Long = -1L
    ) : PreviewState

    data class Ready(
        override val name: String,
        override val sizeBytes: Long,
        val kind: PreviewKind,
        val mimeType: String?,
        /** A single image preview, or the first page when [pageBitmaps] has not been attached yet. */
        val bitmap: Bitmap? = null,
        val text: String? = null,
        val textTruncated: Boolean = false,
        val pageCount: Int? = null,
        /** Natural page sizes, in document order, so every page reserves its own aspect ratio. */
        val pageSizes: List<PreviewPageSize> = emptyList(),
        /** Rendered pages by zero-based index. PDF and Office documents fill this lazily. */
        val pageBitmaps: Map<Int, Bitmap> = emptyMap(),
        val imageWidth: Int = 0,
        val imageHeight: Int = 0
    ) : PreviewState

    data class Problem(
        override val name: String,
        override val sizeBytes: Long,
        val kind: PreviewFailureKind,
        /** Diagnostics only; never rendered. */
        val detail: String? = null
    ) : PreviewState
}
