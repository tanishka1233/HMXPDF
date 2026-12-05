package com.hmx.pdf.preview

import android.content.Context
import com.hmx.pdf.data.repository.LocalDocumentMirror
import com.hmx.pdf.data.repository.RecentFile
import com.hmx.pdf.data.repository.RecentFilesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Writes a successfully previewed external document into the same Recent Files list the full
 * viewers use. There is no second history store and no UI: this is the existing
 * [RecentFilesManager] entry, keyed by the URI the caller handed us.
 *
 * Access durability is the same strategy the direct-open path already uses:
 *  - claim a persistable read grant when the sender attached one (the ViewModel does this before
 *    loading, while the temporary grant is guaranteed to be alive);
 *  - otherwise refresh [LocalDocumentMirror]'s private durable copy so tapping the entry days later
 *    still works after Android revokes the caller's temporary grant.
 *
 * The write runs on its own application-scoped dispatcher rather than `viewModelScope`, so closing
 * the preview (or tapping Open, which finishes the preview Activity) cannot cancel it halfway.
 */
object QuickPreviewRecents {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Records [ready] once for [request]. Safe to call again: the manager dedupes by URI. */
    fun record(context: Context, request: PreviewRequest, ready: PreviewState.Ready) {
        val app = context.applicationContext
        scope.launch {
            // Timestamp at write time, so a preview that hands off to the full viewer can never
            // overwrite the newer row with an older one.
            val entry = quickPreviewRecent(request, ready, System.currentTimeMillis())
            runCatching {
                if (PreviewUri.schemeOf(request.uri) == "content") {
                    // No-op when the user disabled durable copies; the manager's setting governs it.
                    LocalDocumentMirror.mirrorLater(app, entry.uri, PreviewFileNames.extensionOf(entry.name))
                }
                RecentFilesManager.addRecent(app, entry)
            }
        }
    }
}

/**
 * The display name to store in Recents. Providers sometimes hand over a name without a suffix
 * ("annual report"), and Recents routes by name — so derive the suffix from the resolved MIME type
 * when the name does not already identify a previewable format. Existing extensions are kept
 * verbatim (including formats the name resolver recognises such as `.docm`).
 */
internal fun quickPreviewRecentName(name: String, mimeType: String?): String {
    if (PreviewKindResolver.kindOf(name, null) != PreviewKind.UNSUPPORTED) return name
    val suffix = PreviewShare.extensionFor(mimeType) ?: return name
    // `withExtension` leaves a name like "photo.2024" alone because it looks suffixed; for routing
    // that suffix is not a known format, so complete it from the resolved type instead.
    val base = name.trimEnd('.', ' ')
        .take((PreviewLimits.MAX_NAME_CHARS - suffix.length - 1).coerceAtLeast(1))
    return "$base.$suffix"
}

/**
 * MIME carried into Recents. A generic `application/octet-stream` says nothing useful, so fall
 * back to the extension the caller did give us.
 */
internal fun quickPreviewRecentMime(ready: PreviewState.Ready): String? =
    usableMime(ready.mimeType) ?: PreviewFileNames.mimeForName(ready.name, null)

private fun usableMime(mime: String?): String? = mime
    ?.trim()
    ?.takeIf { it.isNotEmpty() && it != "*/*" && !it.equals("application/octet-stream", true) }

/** Pure mapping from a successful preview to the existing Recents model. */
internal fun quickPreviewRecent(
    request: PreviewRequest,
    ready: PreviewState.Ready,
    timestamp: Long
): RecentFile = RecentFile(
    name = quickPreviewRecentName(ready.name, ready.mimeType),
    uriString = request.uri,
    timestamp = timestamp,
    pageCount = ready.pageCount ?: -1,
    sizeBytes = ready.sizeBytes,
    mimeType = quickPreviewRecentMime(ready)
)
