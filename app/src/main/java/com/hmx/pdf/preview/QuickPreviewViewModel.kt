package com.hmx.pdf.preview

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hmx.pdf.diagnostics.CrashDiagnostics
import com.hmx.pdf.imageeditor.engine.ImageIo
import com.hmx.pdf.utils.DocumentResolver
import com.hmx.pdf.utils.UniversalDocumentConverter
import com.kyant.pdfcore.model.PdfDocument
import com.kyant.pdfcore.viewer.PdfViewerImpl
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Loads one Quick Preview document off the main thread and keeps the page bitmap alive across
 * configuration changes. Nothing is parsed twice: a re-created Activity calls [load] with the same
 * request and the existing state is reused.
 *
 * Resource discipline:
 *  - the PDF renderer is kept only for this preview session and closed off the main thread;
 *  - Office conversion output written by [UniversalDocumentConverter] is deleted after rendering;
 *  - page bitmaps are bounded by an explicit cache policy and released in [onCleared], which runs
 *    when the preview window really goes.
 */
class QuickPreviewViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<PreviewState>(PreviewState.Loading(null))
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private var job: Job? = null
    private var loadedKey: String? = null
    private var lastRequest: PreviewRequest? = null

    /** The live PDF renderer and document, shared by every lazily rendered preview page. */
    private var viewer: PdfViewerImpl? = null
    private var document: PdfDocument? = null
    private val ownedFiles = mutableListOf<File>()
    private val pageJobs = HashMap<Int, Job>()
    private val pendingWidths = HashMap<Int, Int>()
    private val renderedWidths = HashMap<Int, Int>()
    private val renderLock = Mutex()
    private var loadGeneration = 0

    /** Viewport reported by the composition; used to decide what memory pressure may release. */
    private var firstVisiblePage: Int? = null
    private var lastVisiblePage: Int? = null

    /**
     * Pages whose bitmaps the preview is allowed to publish. `null` means "no ready document yet";
     * an empty set means memory pressure asked for everything to be released.
     */
    private var retainedPages: Set<Int>? = null
    private var closed = false

    /**
     * Closing a [PdfViewerImpl] can wait for a native render that is already holding its lock, so
     * session teardown never runs on the main thread. This scope outlives [viewModelScope] because
     * the last close happens in [onCleared], after the ViewModel scope has been cancelled.
     */
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun load(request: PreviewRequest) {
        val key = "${request.uri}|${request.mimeType}|${request.itemCount}"
        if (key == loadedKey) return
        loadedKey = key
        lastRequest = request
        val generation = ++loadGeneration
        job?.cancel()
        job = null
        val previous = detachSession()
        previous?.let { session -> cleanupScope.launch { closeSession(session) } }
        firstVisiblePage = null
        lastVisiblePage = null
        retainedPages = null
        _state.value = PreviewState.Loading(request.nameHint)
        job = viewModelScope.launch(Dispatchers.IO) { runLoad(request, key, generation) }
    }

    fun retry() {
        val request = lastRequest ?: return
        loadedKey = null
        load(request)
    }

    private suspend fun runLoad(request: PreviewRequest, key: String, generation: Int) {
        val app = getApplication<Application>()
        val uri = Uri.parse(request.uri)
        var displayName = PreviewFileNames.sanitize(request.nameHint, "document")
        var displaySize = -1L

        // Claim a durable read grant before the temporary one that came with the intent can
        // expire. Senders that never attached FLAG_GRANT_PERSISTABLE_URI_PERMISSION reject this and
        // are covered by LocalDocumentMirror's private copy when the entry is recorded below.
        if (uri.scheme == "content") {
            runCatching {
                app.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }

        try {
            val identity = queryIdentity(app, uri, request)
            displayName = identity.first
            displaySize = identity.second
            currentCoroutineContext().ensureActive()

            val mime = request.mimeType ?: runCatching { app.contentResolver.getType(uri) }.getOrNull()
            // Resolve once here, with the provider's real display name, and carry the resolver's
            // MIME forward. Preview, the full viewer, Recents and share copies then describe the
            // same document even when the sender's type conflicted with the name.
            val resolved = DocumentResolver.resolve(
                request.copy(nameHint = displayName, mimeType = mime)
            )
            val effectiveMime = resolved.mimeType ?: mime
            when (PreviewKindResolver.kindOf(resolved)) {
                PreviewKind.PDF -> loadPdf(app, uri, displayName, displaySize, effectiveMime, generation)
                PreviewKind.IMAGE -> loadImage(app, uri, displayName, displaySize, effectiveMime, generation)
                PreviewKind.TEXT -> loadText(app, uri, displayName, displaySize, effectiveMime, generation)
                PreviewKind.OFFICE -> loadOffice(app, uri, displayName, displaySize, effectiveMime, generation)
                PreviewKind.UNSUPPORTED -> withContext(Dispatchers.Main) {
                    if (!closed && generation == loadGeneration) {
                        publishProblem(
                            displayName,
                            displaySize,
                            PreviewFailureKind.UNSUPPORTED,
                            null
                        )
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            if (closed || generation != loadGeneration) return
            val kind = PreviewErrors.classify(failure)
            Log.w("QuickPreview", "Preview failed for $key (${failure.javaClass.simpleName})", failure)
            if (kind == PreviewFailureKind.OTHER) {
                CrashDiagnostics.reportRecoverable(app, failure, "quick_preview")
            }
            withContext(Dispatchers.Main) {
                if (!closed && generation == loadGeneration) {
                    publishProblem(displayName, displaySize, kind, failure.message)
                }
            }
        }
    }

    // ── PDF ──────────────────────────────────────────────────────────────────

    private suspend fun loadPdf(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?,
        generation: Int
    ) {
        val viewer = PdfViewerImpl()
        var openedDoc: PdfDocument? = null
        var fallbackCopy: File? = null
        try {
            try {
                openedDoc = viewer.open(app, uri)
            } catch (failure: Throwable) {
                // A few providers hand over a non-seekable stream. PdfRenderer needs a seekable
                // descriptor, so stream a private copy and try once more. Password/corrupt/denied
                // failures are final and copying would only waste time and disk.
                val finalFailure = PreviewErrors.classify(failure)
                if (finalFailure == PreviewFailureKind.PASSWORD ||
                    finalFailure == PreviewFailureKind.ACCESS
                ) {
                    throw failure
                }
                // A provider that cannot hand over a seekable descriptor often reports
                // FileNotFoundException even though openInputStream works, so let the bounded
                // fallback copy try; if it also fails, the original failure is rethrown below.
                fallbackCopy = copyToTemp(app, uri, "pdf") ?: throw failure
                openedDoc = viewer.open(app, Uri.fromFile(fallbackCopy))
            }

            val opened = openedDoc ?: throw IOException("PDF could not be opened")
            if (generation != loadGeneration) return
            val pageCount = opened.pageCount
            val sizes = pageSizes(viewer, opened)
            val bitmap = viewer.renderPage(
                opened,
                0,
                thumbnailWidth(viewer, opened)
            ) ?: throw IOException("PDF page could not be rendered")

            // Adopt and publish on the main thread: load()/detachSession() also run there, so a
            // document switch can never interleave between the generation check and adoption.
            try {
                withContext(Dispatchers.Main) {
                    if (closed || generation != loadGeneration) {
                        bitmap.recycle()
                        return@withContext
                    }
                    adoptSession(viewer, opened, listOfNotNull(fallbackCopy))
                    openedDoc = null
                    fallbackCopy = null
                    publishReady(
                        PreviewState.Ready(
                            name = name,
                            sizeBytes = size,
                            kind = PreviewKind.PDF,
                            mimeType = mime ?: "application/pdf",
                            pageCount = pageCount,
                            pageSizes = sizes,
                            pageBitmaps = mapOf(0 to bitmap)
                        )
                    )
                }
            } catch (cancelled: CancellationException) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw cancelled
            }
        } finally {
            openedDoc?.let { runCatching { viewer.close(it) } }
            fallbackCopy?.let { runCatching { it.delete() } }
        }
    }

    private suspend fun loadOffice(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?,
        generation: Int
    ) {
        if (!PreviewLimits.officePreviewAllowed(size)) {
            withContext(Dispatchers.Main) {
                if (!closed && generation == loadGeneration) {
                    publishProblem(name, size, PreviewFailureKind.TOO_LARGE, null)
                }
            }
            return
        }

        var officeCopy: File? = null
        var convertedFile: File? = null
        var viewer: PdfViewerImpl? = null
        var openedDoc: PdfDocument? = null
        try {
            // The converter reads OOXML packages into memory. A known size is already gated above;
            // when the provider hides the size, stream a bounded copy first so a huge file can
            // never be pulled into the heap by the converter.
            val source = if (size >= 0L) {
                uri
            } else {
                officeCopy = copyToTemp(
                    app,
                    uri,
                    PreviewFileNames.extensionOf(name)
                        ?: PreviewShare.extensionFor(mime)
                        ?: "bin",
                    PreviewLimits.MAX_OFFICE_PREVIEW_BYTES
                ) ?: throw IOException("Office source unavailable")
                Uri.fromFile(officeCopy)
            }

            val converted = UniversalDocumentConverter.convertToPdf(app, source)
            convertedFile = converted.path?.let(::File)
            val sessionViewer = PdfViewerImpl()
            viewer = sessionViewer
            val opened = sessionViewer.open(app, converted)
                ?: throw IOException("Converted PDF could not be opened")
            openedDoc = opened
            if (generation != loadGeneration) return

            val sizes = pageSizes(sessionViewer, opened)
            val bitmap = sessionViewer.renderPage(
                opened,
                0,
                thumbnailWidth(sessionViewer, opened)
            ) ?: throw IOException("Converted page could not be rendered")

            val owned = buildList {
                officeCopy?.let(::add)
                convertedFile?.takeIf { ownedByConverter(app, it) }?.let(::add)
            }
            try {
                withContext(Dispatchers.Main) {
                    if (closed || generation != loadGeneration) {
                        bitmap.recycle()
                        return@withContext
                    }
                    adoptSession(sessionViewer, opened, owned)
                    openedDoc = null
                    viewer = null
                    officeCopy = null
                    convertedFile = null
                    publishReady(
                        PreviewState.Ready(
                            name = name,
                            sizeBytes = size,
                            kind = PreviewKind.OFFICE,
                            mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                            pageCount = opened.pageCount,
                            pageSizes = sizes,
                            pageBitmaps = mapOf(0 to bitmap)
                        )
                    )
                }
            } catch (cancelled: CancellationException) {
                if (!bitmap.isRecycled) bitmap.recycle()
                throw cancelled
            }
        } finally {
            openedDoc?.let { doc -> viewer?.let { runCatching { it.close(doc) } } }
            officeCopy?.let { runCatching { it.delete() } }
            if (convertedFile != null && ownedByConverter(app, convertedFile)) {
                runCatching { convertedFile.delete() }
            }
        }
    }

    // ── Images ───────────────────────────────────────────────────────────────

    private suspend fun loadImage(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?,
        generation: Int
    ) {
        val bitmap = ImageIo.decode(
            app,
            uri,
            PreviewLimits.IMAGE_PREVIEW_MAX_DIM,
            PreviewLimits.IMAGE_PREVIEW_MAX_PIXELS
        ) ?: throw IOException("Image could not be decoded")

        try {
            withContext(Dispatchers.Main) {
                if (closed || generation != loadGeneration) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                    return@withContext
                }
                publishReady(
                    PreviewState.Ready(
                        name = name,
                        sizeBytes = size,
                        kind = PreviewKind.IMAGE,
                        mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                        bitmap = bitmap,
                        imageWidth = bitmap.width,
                        imageHeight = bitmap.height
                    )
                )
            }
        } catch (cancelled: CancellationException) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw cancelled
        }
    }

    // ── Text ─────────────────────────────────────────────────────────────────

    private suspend fun loadText(
        app: Application,
        uri: Uri,
        name: String,
        size: Long,
        mime: String?,
        generation: Int
    ) {
        val peek = readTextPeek(app, uri)
        withContext(Dispatchers.Main) {
            if (closed || generation != loadGeneration) return@withContext
            if (peek.looksBinary) {
                publishProblem(name, size, PreviewFailureKind.UNSUPPORTED, "binary payload")
                return@withContext
            }
            publishReady(
                PreviewState.Ready(
                    name = name,
                    sizeBytes = size,
                    kind = PreviewKind.TEXT,
                    mimeType = mime ?: PreviewFileNames.mimeForName(name, null),
                    text = peek.text,
                    textTruncated = peek.truncated
                )
            )
        }
    }

    // ── Multi-page rendering ─────────────────────────────────────────────────

    /**
     * The preview viewport reports the pages it can see. Visible pages render first, one neighbor
     * above and below warms next, and pages farther away are released — so a 68-page PDF never
     * keeps 68 bitmaps in memory.
     */
    fun onViewportChanged(firstVisible: Int, lastVisible: Int, targetWidthPx: Int) {
        if (closed) return
        val ready = _state.value as? PreviewState.Ready ?: return
        if (!ready.isPaged) return
        val count = ready.pageCount ?: return
        if (count <= 0) return

        val first = firstVisible.coerceIn(0, count - 1)
        val last = lastVisible.coerceIn(first, count - 1)
        firstVisiblePage = first
        lastVisiblePage = last

        val keep = PreviewPaging.keepPages(first, last, count)
        val allocations = ready.pageBitmaps.mapValues { (_, bitmap) ->
            if (bitmap.isRecycled) 0L else bitmap.allocationByteCount.toLong()
        }
        val overLimit = PreviewPaging.cacheEvictions(
            cachedPages = ready.pageBitmaps.keys,
            firstVisible = first,
            lastVisible = last,
            pageCount = count,
            allocations = allocations
        )
        val retained = keep - overLimit
        retainedPages = retained
        trimPages(retained)

        for (page in first..last) renderPage(page, targetWidthPx)
        for (page in retained) {
            if (page < first || page > last) renderPage(page, targetWidthPx)
        }
    }

    /**
     * React to process memory pressure by releasing every page outside the visible window and
     * cancelling their renders. The visible window is deliberately never dropped: its layout does
     * not change, so the composition would not ask for those pages again and the card would stay
     * blank after the trim. Dropping the references is enough for the garbage collector; re-cycling
     * a bitmap here could break a frame that Compose is still drawing. The Activity forwards this
     * from its own `onTrimMemory`.
     */
    fun onTrimMemory(@Suppress("UNUSED_PARAMETER") level: Int) {
        val ready = _state.value as? PreviewState.Ready ?: return
        if (!ready.isPaged) return
        val count = ready.pageCount ?: return
        if (count <= 0) return

        val keep = PreviewPaging.memoryPressureKeepPages(
            firstVisiblePage,
            lastVisiblePage,
            count
        )
        retainedPages = keep
        trimPages(keep)
    }

    /** Requests one page at [targetWidthPx]; duplicate/in-flight requests are coalesced. */
    fun renderPage(pageIndex: Int, targetWidthPx: Int) {
        if (closed) return
        val state = _state.value as? PreviewState.Ready ?: return
        if (!state.isPaged) return
        val count = state.pageCount ?: return
        if (pageIndex !in 0 until count) return
        val retained = retainedPages
        if (retained != null && pageIndex !in retained) return
        val liveViewer = viewer ?: return
        val liveDocument = document ?: return

        // Cap the requested raster before it is compared with the cache. Otherwise a zoom target
        // above MAX_PAGE_PIXELS would never look "satisfied" and each request would rerender the
        // same page forever.
        val requested = targetWidthPx.coerceAtLeast(1)
        val size = state.pageSizes.getOrNull(pageIndex)
        val target = PreviewPaging.widthForPage(requested, size?.width ?: 0, size?.height ?: 0)
        val cached = state.pageBitmaps[pageIndex]
        if (cached != null && !cached.isRecycled && (renderedWidths[pageIndex] ?: 0) >= target) return
        if (pageJobs.containsKey(pageIndex)) {
            pendingWidths[pageIndex] = maxOf(pendingWidths[pageIndex] ?: 0, target)
            return
        }

        val generation = loadGeneration
        val documentUri = liveDocument.uri
        pageJobs[pageIndex] = viewModelScope.launch {
            val self = currentCoroutineContext()[Job]
            var usedWidth = target
            var rendered: Bitmap? = null
            try {
                withContext(Dispatchers.IO) {
                    renderLock.withLock {
                        if (generation != loadGeneration) return@withLock
                        rendered = runCatching {
                            liveViewer.renderPage(liveDocument, pageIndex, usedWidth)
                        }.getOrNull()
                    }
                }
                val bitmap = rendered ?: return@launch
                if (closed || generation != loadGeneration || document?.uri != documentUri) {
                    bitmap.recycle()
                    return@launch
                }
                // A trim or a viewport update can happen while the native render is running.
                // Re-check on the main thread before publishing so an evicted page cannot come
                // back, and so a cleared ViewModel never publishes a bitmap it no longer owns.
                if (retainedPages?.contains(pageIndex) != true) {
                    bitmap.recycle()
                    return@launch
                }
                val current = _state.value as? PreviewState.Ready
                if (current == null || !current.isPaged) {
                    bitmap.recycle()
                    return@launch
                }
                val updated = current.pageBitmaps.toMutableMap()
                updated[pageIndex] = bitmap
                renderedWidths[pageIndex] = usedWidth
                _state.value = current.copy(pageBitmaps = updated)
            } catch (cancelled: CancellationException) {
                // The native call cannot be interrupted, but its result must not be left for the
                // collector when the job was cancelled by a trim or a viewport change.
                rendered?.let { if (!it.isRecycled) it.recycle() }
                throw cancelled
            } finally {
                if (!closed && pageJobs[pageIndex] === self) {
                    pageJobs.remove(pageIndex)
                    val pending = pendingWidths.remove(pageIndex)
                    if (pending != null && generation == loadGeneration &&
                        (renderedWidths[pageIndex] ?: 0) < pending
                    ) {
                        renderPage(pageIndex, pending)
                    }
                }
            }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private val PreviewState.Ready.isPaged: Boolean
        get() = kind == PreviewKind.PDF || kind == PreviewKind.OFFICE

    private fun pageSizes(viewer: PdfViewerImpl, document: PdfDocument): List<PreviewPageSize> =
        (0 until document.pageCount).map { page ->
            val size = runCatching { viewer.pageSize(document, page) }.getOrNull()
            PreviewPageSize(size?.width ?: 0, size?.height ?: 0)
        }

    private fun adoptSession(viewer: PdfViewerImpl, document: PdfDocument, files: List<File>) {
        this.viewer = viewer
        this.document = document
        ownedFiles += files
    }

    private data class PreviewSession(
        val viewer: PdfViewerImpl,
        val document: PdfDocument?,
        val files: List<File>
    )

    /** Detach the live session on the main thread; closing it happens on the cleanup scope. */
    private fun detachSession(): PreviewSession? {
        pageJobs.values.forEach { it.cancel() }
        pageJobs.clear()
        pendingWidths.clear()
        renderedWidths.clear()
        val session = viewer?.let { liveViewer ->
            PreviewSession(liveViewer, document, ownedFiles.toList())
        }
        viewer = null
        document = null
        ownedFiles.clear()
        return session
    }

    /**
     * Close the renderer under the same lock as page renders: a native render that is already
     * running must finish before its document is released. The caller is on [cleanupScope], so a
     * slow native close can never block the main thread.
     */
    private suspend fun closeSession(session: PreviewSession) {
        renderLock.withLock {
            session.document?.let { doc -> runCatching { session.viewer.close(doc) } }
        }
        session.files.forEach { runCatching { it.delete() } }
    }

    /**
     * Drop cached pages outside [keep], their jobs and their width bookkeeping. Bitmaps are not
     * recycled here: the just-published state is immutable, so an in-flight frame may still draw
     * the old bitmap. Removing the references makes them collectable, and [onCleared] recycles the
     * final state when the window is really gone.
     */
    private fun trimPages(keep: Set<Int>) {
        val ready = _state.value as? PreviewState.Ready ?: return
        if (!ready.isPaged) return
        val stale = ready.pageBitmaps.keys.filter { it !in keep }
        if (stale.isEmpty()) return
        val remaining = ready.pageBitmaps - stale.toSet()
        _state.value = ready.copy(pageBitmaps = remaining)
        stale.forEach { page ->
            pageJobs.remove(page)?.cancel()
            pendingWidths.remove(page)
            renderedWidths.remove(page)
        }
    }

    /**
     * Keep the first-page bitmap phone-sized. Width alone is not enough: a very tall page (a long
     * poster, a receipt) would otherwise allocate a multi-hundred-megapixel bitmap and fail.
     */
    private fun thumbnailWidth(viewer: PdfViewerImpl, document: PdfDocument): Int {
        val size = runCatching { viewer.pageSize(document, 0) }.getOrNull() ?: return PreviewLimits.PDF_THUMBNAIL_WIDTH_PX
        if (size.width <= 0 || size.height <= 0) return PreviewLimits.PDF_THUMBNAIL_WIDTH_PX
        val heightBound = (PreviewLimits.PDF_THUMBNAIL_MAX_HEIGHT_PX.toLong() * size.width / size.height)
            .toInt()
            .coerceAtLeast(1)
        return minOf(PreviewLimits.PDF_THUMBNAIL_WIDTH_PX, heightBound)
    }

    private fun queryIdentity(
        app: Application,
        uri: Uri,
        request: PreviewRequest
    ): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            app.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        name = cursor.getString(nameIndex)
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        }
        if (size < 0L) {
            runCatching {
                app.contentResolver.openAssetFileDescriptor(uri, "r")?.use { descriptor ->
                    if (descriptor.length >= 0L) size = descriptor.length
                }
            }
        }
        if (size < 0L) {
            runCatching {
                app.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    if (descriptor.statSize >= 0L) size = descriptor.statSize
                }
            }
        }
        return PreviewFileNames.sanitize(name ?: request.nameHint, "document") to size
    }

    private fun readTextPeek(app: Application, uri: Uri): TextPeek {
        val input = app.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
        input.use { stream ->
            val buffer = ByteArray(PreviewLimits.MAX_TEXT_PREVIEW_BYTES + 1)
            var total = 0
            while (total < buffer.size) {
                val read = stream.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            val bounded = total.coerceAtMost(PreviewLimits.MAX_TEXT_PREVIEW_BYTES)
            val peek = PreviewText.decode(buffer, bounded)
            return if (total > PreviewLimits.MAX_TEXT_PREVIEW_BYTES) {
                peek.copy(truncated = true)
            } else {
                peek
            }
        }
    }

    private fun copyToTemp(
        app: Application,
        uri: Uri,
        extension: String,
        maxBytes: Long = PreviewLimits.MAX_PREVIEW_COPY_BYTES
    ): File? {
        val directory = File(app.cacheDir, "preview").apply { mkdirs() }
        val target = File(directory, "preview_${System.nanoTime()}.$extension")
        return try {
            val input = app.contentResolver.openInputStream(uri) ?: return null
            input.use { source ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            throw PreviewTooLargeException()
                        }
                        output.write(buffer, 0, read)
                    }
                }
            }
            target.takeIf { it.length() > 0L } ?: run {
                target.delete()
                null
            }
        } catch (failure: Throwable) {
            runCatching { target.delete() }
            // A cancelled load must stay cancelled; a size/OOM condition is an honest problem.
            if (failure is CancellationException) throw failure
            if (failure is PreviewTooLargeException) throw failure
            null
        }
    }

    private fun ownedByConverter(app: Application, file: File): Boolean = runCatching {
        val root = File(app.cacheDir, "converted_pdfs").canonicalPath
        file.canonicalPath.startsWith(root + File.separator)
    }.getOrDefault(false)

    private fun publishReady(next: PreviewState.Ready) {
        // Never recycle the previous bitmap here: a frame that is already being drawn may still
        // reference it. The old state becomes unreachable and is collected; onCleared releases the
        // one the card owns when the window really closes.
        _state.value = next
        retainedPages = if (next.isPaged) setOf(0) else emptySet()
        // A preview that actually rendered is a successfully opened document: give it the same
        // Recents row a direct open would. The write is snapshotted and handed to an
        // application-scoped worker so finishing the preview cannot cancel it.
        lastRequest?.let { request ->
            QuickPreviewRecents.record(getApplication<Application>(), request, next)
        }
    }

    private fun publishProblem(
        name: String,
        size: Long,
        kind: PreviewFailureKind,
        detail: String?
    ) {
        _state.value = PreviewState.Problem(name, size, kind, detail)
    }

    override fun onCleared() {
        closed = true
        job?.cancel()
        job = null
        val session = detachSession()
        retainedPages = emptySet()
        val current = _state.value as? PreviewState.Ready
        current?.pageBitmaps?.values
            ?.distinctBy { System.identityHashCode(it) }
            ?.forEach { if (!it.isRecycled) it.recycle() }
        current?.bitmap?.let { if (!it.isRecycled) it.recycle() }
        session?.let { live -> cleanupScope.launch { closeSession(live) } }
        super.onCleared()
    }
}
