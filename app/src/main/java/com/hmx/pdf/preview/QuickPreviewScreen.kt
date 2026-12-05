package com.hmx.pdf.preview

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
@Composable
fun QuickPreviewScreen(
    state: PreviewState,
    isDark: Boolean,
    onClose: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenWith: () -> Unit,
    onRenderPage: (Int, Int) -> Unit = { _, _ -> },
    onViewportChanged: (Int, Int, Int) -> Unit = { _, _, _ -> }
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val appear = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    var menuOpen by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val glass = rememberPreviewGlassState(isDark)
    val closeLabel = stringResource(R.string.quick_preview_close)
    val moreLabel = stringResource(R.string.quick_preview_more)
    val accent = LiquidGlassColors.Blue
    val paper = previewPaper(isDark)

    fun close() {
        if (leaving) return
        leaving = true
        scope.launch {
            drag.animateTo(with(density) { 520.dp.toPx() }, tween(180, easing = FastOutSlowInEasing))
            appear.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
            onClose()
        }
    }
    fun open() {
        if (leaving) return
        leaving = true
        scope.launch {
            drag.animateTo(with(density) { (-260).dp.toPx() }, tween(170, easing = FastOutSlowInEasing))
            appear.animateTo(0f, tween(140, easing = FastOutSlowInEasing))
            onOpen()
        }
    }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
    LaunchedEffect(state) {
        val ready = state as? PreviewState.Ready
        val bitmap = ready?.pageBitmaps?.get(0) ?: ready?.bitmap
        if (bitmap != null && !bitmap.isRecycled) {
            val sample = BitmapLuminance.sample(bitmap)
            glass.update(sample, PreviewGlassTint.isLightBackdrop(sample, glass.onLight), true)
        } else {
            glass.update(if (isDark) 0.14f else 0.86f, !isDark, false)
        }
    }
    BackHandler(onBack = ::close)

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = appear.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = if (isDark) 0.50f else 0.32f))
                .clickable(remember { MutableInteractionSource() }, null) { close() }
        )

        Box(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = PreviewLayout.CARD_SIDE_MARGIN_DP.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val cardShape = RoundedCornerShape(PreviewLayout.CARD_CORNER_DP.dp)
            val cardSurface = paper.copy(alpha = if (isDark) 0.92f else 0.90f)
            BoxWithConstraints(
                Modifier.widthIn(max = PreviewLayout.CARD_MAX_WIDTH_DP.dp)
                    .heightIn(min = PreviewLayout.CARD_MIN_HEIGHT_DP.dp)
                    .fillMaxWidth(PreviewLayout.CARD_WIDTH_FRACTION)
                    .fillMaxHeight(PreviewLayout.CARD_HEIGHT_FRACTION)
                    .graphicsLayer {
                        translationY = drag.value + (1f - appear.value) * size.height
                        alpha = appear.value.coerceIn(0f, 1f)
                        val pull = (-drag.value / size.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        scaleX = 1f + pull * 0.02f
                        scaleY = 1f + pull * 0.02f
                    }
                    .shadow(
                        24.dp,
                        cardShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.16f),
                        spotColor = Color.Black.copy(alpha = 0.20f)
                    )
                    .clip(cardShape)
                    .background(cardSurface)
                    .border(1.dp, Color.White.copy(alpha = if (isDark) 0.16f else 0.62f), cardShape)
            ) {
                val cardWidthPx = constraints.maxWidth.toFloat()
                val cardHeightPx = constraints.maxHeight.toFloat()
                val backdrop = remember { emptyBackdrop() }
                val ready = state as? PreviewState.Ready
                val page = ready?.pageBitmaps?.get(0) ?: ready?.bitmap
                val pageCount = ready?.pageCount ?: 0
                val paged = ready != null &&
                    (ready.kind == PreviewKind.PDF || ready.kind == PreviewKind.OFFICE) &&
                    pageCount > 0
                val documentKey = remember(ready?.name, ready?.mimeType, ready?.kind) {
                    "${ready?.name}|${ready?.mimeType}|${ready?.kind}"
                }
                var transform by remember(documentKey) { mutableStateOf(PageTransform()) }
                var viewport by remember { mutableStateOf(Offset.Zero) }
                val listState = remember(documentKey) { LazyListState() }
                val baseRenderWidthPx = (cardWidthPx - with(density) { 20.dp.toPx() })
                    .coerceAtLeast(1f)
                // Re-render the visible pages at a higher raster only after the pinch settles. This
                // keeps pinch frames cheap while making text/tables genuinely sharper when zoomed in.
                var zoomRenderScale by remember(documentKey) { mutableStateOf(1f) }
                LaunchedEffect(documentKey, paged, transform.scale) {
                    if (!paged || transform.scale <= 1.001f) {
                        zoomRenderScale = 1f
                    } else {
                        delay(300)
                        zoomRenderScale = PreviewLayout.renderScale(transform.scale)
                    }
                }
                val renderWidthPx = (baseRenderWidthPx * zoomRenderScale)
                    .toInt().coerceAtLeast(1)
                val chromeHeightPx = with(density) {
                    (PreviewLayout.HEADER_HEIGHT_DP + PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP).dp.toPx()
                }
                val safeHeight = (cardHeightPx - chromeHeightPx).coerceAtLeast(1f)
                val fitW = PageTransform.fittedWidth(
                    cardWidthPx, safeHeight,
                    page?.width ?: cardWidthPx.toInt(), page?.height ?: safeHeight.toInt()
                )
                val fitH = PageTransform.fittedHeight(
                    cardWidthPx, safeHeight,
                    page?.width ?: cardWidthPx.toInt(), page?.height ?: safeHeight.toInt()
                )
                // A paged document is one full-size scroll plane; a single image keeps its fitted box.
                // For one-page documents the list page is centred, so its own layout height (not the
                // whole card) is the correct vertical pan bound and every page edge stays reachable.
                val pageInsetPx = with(density) { 20.dp.toPx() }
                val pagedPageWidthPx = (cardWidthPx - pageInsetPx).coerceAtLeast(1f)
                val firstAspect = ready?.pageSizes?.firstOrNull()?.aspect
                    ?.takeIf { it > 0f } ?: (1f / 1.414f)
                val pagedSinglePageHeightPx = (pagedPageWidthPx / firstAspect).coerceAtLeast(1f)
                val gesturePageW = rememberUpdatedState(if (paged) pagedPageWidthPx else fitW)
                val gesturePageH = rememberUpdatedState(
                    if (paged) {
                        if (pageCount <= 1) pagedSinglePageHeightPx else cardHeightPx
                    } else {
                        fitH
                    }
                )
                val latestTransform = rememberUpdatedState(transform)
                // Vertical one-finger drag: scroll the page list first (in its own layout pixels,
                // divided by the current display scale). A one-page document has no list length to
                // scroll, so whatever the list cannot consume becomes a real vertical pan and both
                // page edges stay reachable; a multi-page document stops cleanly at its boundary.
                val onVerticalDrag = rememberUpdatedState<(Float) -> Float> { dy ->
                    if (!paged || dy == 0f) {
                        dy
                    } else {
                        val scale = latestTransform.value.scale.coerceAtLeast(0.01f)
                        val consumedLayout = listState.dispatchRawDelta(-dy / scale)
                        // Multi-page documents end at the list boundary; panning further would only
                        // reveal blank. A one-page document has no document length to scroll, so the
                        // remainder becomes a true vertical pan and both page edges are reachable.
                        if (pageCount <= 1) dy + consumedLayout * scale else 0f
                    }
                }
                val contentKey = when (state) {
                    is PreviewState.Loading -> "loading"
                    is PreviewState.Ready -> "ready:${state.kind}:${state.name}"
                    is PreviewState.Problem -> "problem:${state.kind}"
                }
                PreviewGlassLayer(
                    backdrop = backdrop,
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        // All document pixels live in this clipped plane. Header and floating Open
                        // pill are siblings composed afterwards: zoomed content continues underneath
                        // them, but can never paint on top of the fixed controls.
                        Box(Modifier.fillMaxSize().clip(cardShape).background(paper.copy(alpha = if (isDark) 0.88f else 0.86f))) {
                            Box(
                                Modifier.fillMaxSize()
                                    .onGloballyPositioned {
                                        val next = Offset(it.size.width.toFloat(), it.size.height.toFloat())
                                        if (viewport.x > 0f && viewport.y > 0f && viewport != next) {
                                            transform = transform.rebound(viewport.x, viewport.y, next.x, next.y)
                                        }
                                        viewport = next
                                    }
                                    .pointerInput(documentKey, viewport) {
                                        detectTapGestures(onDoubleTap = { point ->
                                            transform = transform.toggledAt(
                                                point.x, point.y,
                                                size.width.toFloat(), size.height.toFloat(),
                                                gesturePageW.value, gesturePageH.value
                                            )
                                        })
                                    }
                                    .pointerInput(documentKey, viewport) {
                                        previewTransformGestures(
                                            transform = { latestTransform.value },
                                            onVerticalDrag = { dy -> onVerticalDrag.value(dy) },
                                            onGesture = { centroid, pan, zoom, w, h ->
                                                val next = latestTransform.value.withScale(
                                                    latestTransform.value.scale * zoom,
                                                    w, h, centroid.x, centroid.y,
                                                    gesturePageW.value, gesturePageH.value
                                                )
                                                transform = next.pannedBy(
                                                    pan.x, pan.y, w, h,
                                                    gesturePageW.value, gesturePageH.value
                                                )
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                AnimatedContent(
                                    targetState = contentKey,
                                    modifier = Modifier.fillMaxSize(),
                                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                                    label = "previewContent"
                                ) { key ->
                                    when {
                                        key == "loading" -> LoadingBody(LiquidGlassColors.secondary(isDark))
                                        key.startsWith("problem:") -> ProblemBody(
                                            (state as? PreviewState.Problem)?.kind ?: PreviewFailureKind.OTHER,
                                            glass.ink, glass.inkSoft
                                        )
                                        else -> {
                                            val current = state as? PreviewState.Ready
                                            when {
                                                current == null -> LoadingBody(LiquidGlassColors.secondary(isDark))
                                                paged -> PagedPreviewBody(
                                                    state = current,
                                                    listState = listState,
                                                    transform = transform,
                                                    renderWidthPx = renderWidthPx,
                                                    onRenderPage = onRenderPage,
                                                    onViewportChanged = onViewportChanged,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                                current.bitmap != null -> {
                                                    val image = remember(current.bitmap) { current.bitmap.asImageBitmap() }
                                                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                                        val safeHeight = (with(density) { maxHeight.toPx() } - with(density) {
                                                            (PreviewLayout.HEADER_HEIGHT_DP + PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP).dp.toPx()
                                                        }).coerceAtLeast(1f)
                                                        val widthPx = with(density) { maxWidth.toPx() }
                                                        val fitW = PageTransform.fittedWidth(widthPx, safeHeight, current.bitmap.width, current.bitmap.height)
                                                        val fitH = PageTransform.fittedHeight(widthPx, safeHeight, current.bitmap.width, current.bitmap.height)
                                                        Image(
                                                            image, current.name,
                                                            Modifier.size(with(density) { fitW.toDp() }, with(density) { fitH.toDp() })
                                                                .graphicsLayer {
                                                                    scaleX = transform.scale
                                                                    scaleY = transform.scale
                                                                    translationX = transform.offsetX
                                                                    translationY = transform.offsetY
                                                                },
                                                            contentScale = ContentScale.Fit
                                                        )
                                                    }
                                                }
                                                current.text != null -> TextBody(current.text, current.textTruncated, isDark, glass.ink, glass.inkSoft)
                                                else -> LoadingBody(LiquidGlassColors.secondary(isDark))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        LaunchedEffect(page, transform, viewport) {
                            if (page != null && !page.isRecycled && viewport.x > 0f && viewport.y > 0f) {
                                val measured = BitmapLuminance.sampleUnderBands(
                                    page, transform, viewport.x, viewport.y, fitW, fitH,
                                    with(density) { PreviewLayout.HEADER_HEIGHT_DP.dp.toPx() },
                                    with(density) { PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP.dp.toPx() },
                                    if (isDark) 0.14f else 0.86f
                                )
                                glass.update(measured, PreviewGlassTint.isLightBackdrop(measured, glass.onLight), true)
                            }
                        }
                    },
                    above = { glassBackdrop ->
                        // Fixed header: neither scrolls nor transforms with the document. Its glass
                        // samples the page layer, so the material changes as zoomed content moves.
                        Header(
                            state = state,
                            isDark = isDark,
                            glass = glass,
                            backdrop = glassBackdrop,
                            closeLabel = closeLabel,
                            moreLabel = moreLabel,
                            menuOpen = menuOpen,
                            onMenuOpenChange = { menuOpen = it },
                            onDrag = { amount -> scope.launch {
                                drag.snapTo((drag.value + amount).coerceIn(-with(density) { 220.dp.toPx() }, with(density) { 360.dp.toPx() }))
                            } },
                            onDragEnd = {
                                when (PreviewDrag.outcome(drag.value, density.density)) {
                                    PreviewDragOutcome.CLOSE -> close()
                                    PreviewDragOutcome.OPEN -> open()
                                    PreviewDragOutcome.NONE -> scope.launch { drag.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) }
                                }
                            },
                            onClose = ::close,
                        )
                        if (menuOpen && state is PreviewState.Ready) {
                            PreviewMenu(
                                backdrop = glassBackdrop,
                                glass = glass,
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .padding(
                                        end = PreviewLayout.MENU_END_GAP_DP.dp,
                                        top = PreviewLayout.HEADER_HEIGHT_DP.dp + PreviewLayout.MENU_TOP_GAP_DP.dp
                                    ),
                                onShare = { menuOpen = false; onShare() },
                                onSave = { menuOpen = false; onSave() },
                                onOpenWith = { menuOpen = false; onOpenWith() }
                            )
                        }
                        FloatingOpenAction(
                            backdrop = glassBackdrop,
                            glass = glass,
                            accent = accent,
                            onOpen = ::open,
                            modifier = Modifier.align(Alignment.BottomCenter)
                                .padding(bottom = PreviewLayout.FLOATING_ACTION_BOTTOM_GAP_DP.dp)
                        )
                    }
                )
            }
        }
    }
}

/**
 * The scrollable document plane. Pages reserve their natural aspect ratio from [PreviewState.Ready.pageSizes]
 * before their raster arrives, so the list never jumps and a 68-page PDF can be scrolled at once while
 * only the visible pages and one neighbour on each side keep bitmaps.
 *
 * At fit scale the `LazyColumn` owns vertical scrolling exactly as before. Once zoomed in, list
 * scrolling is handed to the gesture layer so a one-finger drag can pan both axes: the vertical part
 * scrolls the page list and any remainder pans the transform, while the horizontal part pans freely.
 * Multi-touch pinches and pans both axes with the focal point preserved.
 */
@Composable
private fun PagedPreviewBody(
    state: PreviewState.Ready,
    listState: LazyListState,
    transform: PageTransform,
    renderWidthPx: Int,
    onRenderPage: (Int, Int) -> Unit,
    onViewportChanged: (Int, Int, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val count = (state.pageCount ?: 0).coerceAtLeast(0)
    val zoomed = transform.isZoomed
    // Zooming in transforms the whole plane exactly as before. Zooming out instead shrinks each
    // laid-out page, so the LazyColumn composes more pages into the same viewport; this is a real
    // scale change, not a stretched bitmap or a lower-resolution render.
    val pageWidthFraction = transform.layoutScale

    LaunchedEffect(state.name, state.kind, count, renderWidthPx) {
        if (count > 0) onRenderPage(0, renderWidthPx)
    }
    LaunchedEffect(listState, count, renderWidthPx) {
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()?.index
            val last = info.visibleItemsInfo.lastOrNull()?.index
            if (first == null || last == null) null else first to last
        }
            .distinctUntilChanged()
            .collect { range ->
                if (range != null) onViewportChanged(range.first, range.second, renderWidthPx)
            }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize()
            .graphicsLayer {
                if (zoomed) {
                    scaleX = transform.scale
                    scaleY = transform.scale
                    translationX = transform.offsetX
                    translationY = transform.offsetY
                }
            },
        contentPadding = PaddingValues(
            start = 10.dp,
            top = PreviewLayout.HEADER_HEIGHT_DP.dp,
            end = 10.dp,
            // Symmetric top/bottom insets for a single page centre it in the card, which also makes
            // the transform's vertical pan bound exact. Multi-page documents keep the smaller
            // reserve so the last page can scroll clear of the floating pill.
            bottom = if (count == 1) {
                PreviewLayout.HEADER_HEIGHT_DP.dp
            } else {
                PreviewLayout.VIEWPORT_BOTTOM_RESERVE_DP.dp
            }
        ),
        // A single page is centred in the space between header and reserve, so its own layout
        // height is also the correct pan bound. Multiple pages keep the truthful document flow.
        verticalArrangement = if (count == 1) {
            Arrangement.Center
        } else {
            Arrangement.spacedBy(10.dp * pageWidthFraction)
        },
        userScrollEnabled = !zoomed
    ) {
        items(count) { index ->
            PreviewPage(
                state = state,
                index = index,
                renderWidthPx = renderWidthPx,
                widthFraction = pageWidthFraction,
                onRenderPage = onRenderPage
            )
        }
    }
}

@Composable
private fun PreviewPage(
    state: PreviewState.Ready,
    index: Int,
    renderWidthPx: Int,
    widthFraction: Float,
    onRenderPage: (Int, Int) -> Unit
) {
    val size = state.pageSizes.getOrNull(index)
    val aspect = size?.aspect ?: (1f / 1.414f)
    val bitmap = state.pageBitmaps[index]?.takeIf { !it.isRecycled }
    val pageShape = RoundedCornerShape(10.dp)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth(widthFraction)
                .aspectRatio(aspect)
                .clip(pageShape)
                .background(Color.White)
                // A hairline, not a border box: it separates the page from the glass surface
                // without touching the rendered pixels inside the page.
                .border(1.dp, Color.Black.copy(alpha = 0.06f), pageShape)
        ) {
            if (bitmap != null) {
                val image = remember(bitmap) { bitmap.asImageBitmap() }
                Image(
                    image,
                    contentDescription = state.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else {
                LaunchedEffect(index, renderWidthPx) { onRenderPage(index, renderWidthPx) }
            }
        }
    }
}

/**
 * One gesture system for the whole zoom range.
 *
 * - At fit (scale ≤ 1) this detector stays out of the way: the `LazyColumn` keeps its normal
 *   vertical scrolling and no pan offsets exist.
 * - Multi-touch always owns the gesture: pinch plus two-finger translation in both axes, with the
 *   focal point preserved.
 * - Zoomed in, a one-finger drag pans the enlarged document in both axes. For a single-page
 *   document the vertical component first drives the page list and the remainder pans the
 *   transform, so both page edges are reachable; a multi-page document scrolls through its list and
 *   stops cleanly at the document boundary.
 *
 * The detector runs on the initial pass so a pinch is never stolen halfway, and consumes only when
 * it actually moved something, leaving double-tap and normal scrolling intact.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.previewTransformGestures(
    transform: () -> PageTransform,
    onVerticalDrag: (Float) -> Float,
    onGesture: (centroid: Offset, pan: Offset, zoom: Float, width: Float, height: Float) -> Unit
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var multiTouch = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } > 1) multiTouch = true
            val pan = event.calculatePan()
            val zoom = event.calculateZoom()
            when {
                multiTouch -> {
                    if (pan != Offset.Zero || zoom != 1f) {
                        onGesture(
                            event.calculateCentroid(useCurrent = true),
                            pan,
                            zoom,
                            size.width.toFloat(),
                            size.height.toFloat()
                        )
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                }
                transform().isZoomed -> {
                    // Scrolling the list counts as movement even when it consumes the whole
                    // delta; the leftover (if any) becomes a real vertical transform pan. The
                    // horizontal component is always a transform pan. They are combined into a
                    // single update so a diagonal drag cannot overwrite itself.
                    val leftoverY = if (pan.y != 0f) onVerticalDrag(pan.y) else 0f
                    val panX = pan.x
                    if (panX != 0f || leftoverY != 0f) {
                        onGesture(
                            event.calculateCentroid(useCurrent = true),
                            Offset(panX, leftoverY),
                            1f,
                            size.width.toFloat(),
                            size.height.toFloat()
                        )
                    }
                    if (panX != 0f || pan.y != 0f) {
                        event.changes.forEach { if (it.pressed) it.consume() }
                    }
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

@Composable
private fun Header(
    state: PreviewState,
    isDark: Boolean,
    glass: PreviewGlassState,
    backdrop: Backdrop,
    closeLabel: String,
    moreLabel: String,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onClose: () -> Unit
) {
    val glyph = glyphFor(state)
    val typeLabel = typeLabelFor(state)
    val sizeLabel = formatPreviewSize(state.sizeBytes)
    Column(
        Modifier.fillMaxWidth()
            .height(PreviewLayout.HEADER_HEIGHT_DP.dp)
            .previewGlass(backdrop, glass, RoundedCornerShape(topStart = PreviewLayout.CARD_CORNER_DP.dp, topEnd = PreviewLayout.CARD_CORNER_DP.dp), blur = 12.dp, bottomEdge = false)
            .pointerInput(Unit) {
                detectVerticalDragGestures(onDragEnd = onDragEnd, onDragCancel = onDragEnd) { change, amount ->
                    change.consume()
                    onDrag(amount)
                }
            }
    ) {
        Box(Modifier.fillMaxWidth().height(17.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(38.dp).height(5.dp).clip(CircleShape).background(glass.inkFaint))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TypeGlyph(glyph.icon, glyph.color, isDark)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(state.name ?: stringResource(R.string.quick_preview_loading), style = TextStyle(glass.ink, 16.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                BasicText(metaLine(state, typeLabel, sizeLabel), style = TextStyle(glass.inkSoft, 12.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(6.dp))
            if (state is PreviewState.Ready) {
                PreviewGlassButton(Icons.Rounded.MoreVert, moreLabel, { onMenuOpenChange(!menuOpen) }, backdrop, glass, size = 40.dp)
                Spacer(Modifier.width(4.dp))
            }
            PreviewGlassButton(Icons.Rounded.Close, closeLabel, onClose, backdrop, glass, size = 40.dp)
        }
    }
}

@Composable
private fun PreviewMenu(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    modifier: Modifier = Modifier,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenWith: () -> Unit
) {
    val menuShape = RoundedCornerShape(20.dp)
    Column(
        modifier.width(PreviewLayout.MENU_WIDTH_DP.dp)
            .previewGlass(backdrop, glass, menuShape, blur = 16.dp, refractionHeight = 14.dp, refractionAmount = 20.dp)
            .clip(menuShape)
            .padding(vertical = 6.dp)
    ) {
        MenuRow(Icons.Rounded.Share, stringResource(R.string.quick_preview_share), glass.ink, onShare)
        MenuRow(Icons.Rounded.Download, stringResource(R.string.quick_preview_save_downloads), glass.ink, onSave)
        MenuRow(Icons.Rounded.OpenInNew, stringResource(R.string.quick_preview_open_with), glass.ink, onOpenWith)
    }
}

/**
 * The single Open action: a liquid-glass capsule floating over the page near the bottom. It is not
 * a footer band, so document content stays visible through and around it. Position and click path
 * are unchanged; only the surface moved from a flat accent fill to the shared glass stack.
 */
@Composable
private fun FloatingOpenAction(
    backdrop: Backdrop,
    glass: PreviewGlassState,
    accent: Color,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier
) {
    PreviewOpenButton(
        onClick = onOpen,
        label = stringResource(R.string.quick_preview_open),
        accent = accent,
        backdrop = backdrop,
        glass = glass,
        modifier = modifier
            .height(PreviewLayout.FLOATING_ACTION_HEIGHT_DP.dp)
            .widthIn(min = 132.dp),
        icon = Icons.Rounded.OpenInNew
    )
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = ink.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        BasicText(text, style = TextStyle(ink, 14.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LoadingBody(sub: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        CircularProgressIndicator(Modifier.size(30.dp), color = LiquidGlassColors.Blue, strokeWidth = 3.dp)
        BasicText(stringResource(R.string.quick_preview_loading), style = TextStyle(sub, 13.sp, FontWeight.Medium))
    }
}

@Composable
private fun TextBody(text: String, truncated: Boolean, isDark: Boolean, ink: Color, sub: Color) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxSize().clip(shape).background(if (isDark) Color(0xFF0E0E10) else Color.White)
            .border(1.dp, Color.Black.copy(if (isDark) 0f else 0.08f), shape)
            .verticalScroll(rememberScrollState()).padding(16.dp)
    ) {
        BasicText(text, style = TextStyle(color = ink, fontSize = 12.sp, fontFamily = FontFamily.Monospace))
        if (truncated) {
            Spacer(Modifier.height(14.dp))
            BasicText(stringResource(R.string.quick_preview_text_truncated), style = TextStyle(sub, 11.sp, FontWeight.Medium))
        }
    }
}

@Composable
private fun ProblemBody(kind: PreviewFailureKind, ink: Color, sub: Color) {
    val icon = when (kind) {
        PreviewFailureKind.PASSWORD -> Icons.Rounded.Lock
        PreviewFailureKind.ACCESS -> Icons.Rounded.FolderOff
        PreviewFailureKind.TOO_LARGE -> Icons.Rounded.Memory
        PreviewFailureKind.UNSUPPORTED -> Icons.Rounded.VisibilityOff
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER -> Icons.Rounded.ErrorOutline
    }
    val title = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_title)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_title)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_title)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_title)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_title)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_title)
    }
    val body = when (kind) {
        PreviewFailureKind.PASSWORD -> stringResource(R.string.quick_preview_password_body)
        PreviewFailureKind.ACCESS -> stringResource(R.string.quick_preview_access_body)
        PreviewFailureKind.TOO_LARGE -> stringResource(R.string.quick_preview_too_large_body)
        PreviewFailureKind.UNSUPPORTED -> stringResource(R.string.quick_preview_unsupported_body)
        PreviewFailureKind.CORRUPT -> stringResource(R.string.quick_preview_corrupt_body)
        PreviewFailureKind.OTHER -> stringResource(R.string.quick_preview_error_body)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, tint = sub, modifier = Modifier.size(38.dp))
        BasicText(title, style = TextStyle(ink, 16.sp, FontWeight.SemiBold, textAlign = TextAlign.Center))
        BasicText(body, style = TextStyle(sub, 13.sp, textAlign = TextAlign.Center))
    }
}

@Composable
private fun TypeGlyph(icon: ImageVector, color: Color, isDark: Boolean) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = if (isDark) 0.22f else 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
    }
}

private data class Glyph(val icon: ImageVector, val color: Color)

private fun glyphFor(state: PreviewState): Glyph = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> Glyph(Icons.Rounded.PictureAsPdf, LiquidGlassColors.Red)
        PreviewKind.IMAGE -> Glyph(Icons.Rounded.Photo, LiquidGlassColors.Purple)
        PreviewKind.TEXT -> Glyph(Icons.Rounded.TextSnippet, LiquidGlassColors.Teal)
        PreviewKind.OFFICE -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
        PreviewKind.UNSUPPORTED -> Glyph(Icons.Rounded.InsertDriveFile, LiquidGlassColors.Orange)
    }
    is PreviewState.Problem -> when (state.kind) {
        PreviewFailureKind.PASSWORD -> Glyph(Icons.Rounded.Lock, LiquidGlassColors.Orange)
        PreviewFailureKind.ACCESS -> Glyph(Icons.Rounded.FolderOff, LiquidGlassColors.Orange)
        PreviewFailureKind.TOO_LARGE -> Glyph(Icons.Rounded.Memory, LiquidGlassColors.Purple)
        PreviewFailureKind.UNSUPPORTED -> Glyph(Icons.Rounded.VisibilityOff, LiquidGlassColors.Orange)
        PreviewFailureKind.CORRUPT, PreviewFailureKind.OTHER -> Glyph(Icons.Rounded.ErrorOutline, LiquidGlassColors.Red)
    }
    is PreviewState.Loading -> Glyph(Icons.Rounded.Description, LiquidGlassColors.Blue)
}

@Composable
private fun typeLabelFor(state: PreviewState): String = when (state) {
    is PreviewState.Ready -> when (state.kind) {
        PreviewKind.PDF -> stringResource(R.string.quick_preview_type_pdf)
        PreviewKind.IMAGE -> stringResource(R.string.quick_preview_type_image)
        PreviewKind.TEXT -> stringResource(R.string.quick_preview_type_text)
        PreviewKind.OFFICE, PreviewKind.UNSUPPORTED -> stringResource(R.string.quick_preview_type_document)
    }
    is PreviewState.Problem -> stringResource(R.string.quick_preview_type_document)
    is PreviewState.Loading -> stringResource(R.string.quick_preview_loading)
}

@Composable
private fun metaLine(state: PreviewState, typeLabel: String, sizeLabel: String?): String {
    val parts = ArrayList<String>(3)
    parts += typeLabel
    if (state is PreviewState.Ready) {
        state.pageCount?.takeIf { it > 0 }?.let { parts += stringResource(R.string.quick_preview_pages, it) }
        if (state.kind == PreviewKind.IMAGE && state.imageWidth > 0 && state.imageHeight > 0) parts += "${state.imageWidth} × ${state.imageHeight}"
    }
    parts += sizeLabel ?: stringResource(R.string.quick_preview_size_unknown)
    return parts.joinToString(" • ")
}

/** A downsampled bitmap read for adaptive tint; tiny and bounded even for a maximum-size image. */
private object BitmapLuminance {
    fun sample(bitmap: android.graphics.Bitmap): Float = runCatching {
        val w = 12
        val h = 16
        val scaled = android.graphics.Bitmap.createScaledBitmap(bitmap, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        if (scaled !== bitmap) scaled.recycle()
        PreviewGlassTint.luminanceOf(pixels)
    }.getOrDefault(0.5f)

    /**
     * Samples the pixels actually visible beneath the fixed header/footer after the current zoom
     * and pan. Points outside the fitted page use the page's paper fallback, matching what the
     * backdrop layer really contains there. A tiny grid is enough for the ink/wash decision.
     */
    fun sampleUnderBands(
        bitmap: android.graphics.Bitmap,
        transform: PageTransform,
        viewportWidth: Float,
        viewportHeight: Float,
        fittedWidth: Float,
        fittedHeight: Float,
        headerHeight: Float,
        footerHeight: Float,
        fallback: Float
    ): Float = runCatching {
        val pixels = IntArray(40)
        val cx = viewportWidth / 2f
        val cy = viewportHeight / 2f
        var index = 0
        for (row in 0 until 2) {
            val top = if (row == 0) 0f else viewportHeight - footerHeight
            val bandHeight = if (row == 0) headerHeight else footerHeight
            for (yStep in 0 until 4) {
                for (xStep in 0 until 5) {
                    val x = viewportWidth * (xStep + 0.5f) / 5f
                    val y = top + bandHeight * (yStep + 0.5f) / 4f
                    val contentX = (x - cx - transform.offsetX) / transform.scale + fittedWidth / 2f
                    val contentY = (y - cy - transform.offsetY) / transform.scale + fittedHeight / 2f
                    val inside = contentX >= 0f && contentX < fittedWidth &&
                        contentY >= 0f && contentY < fittedHeight
                    pixels[index++] = if (inside) {
                        val bx = (contentX / fittedWidth * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                        val by = (contentY / fittedHeight * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                        bitmap.getPixel(bx, by)
                    } else {
                        val channel = (fallback * 255f).toInt().coerceIn(0, 255)
                        (0xFF shl 24) or (channel shl 16) or (channel shl 8) or channel
                    }
                }
            }
        }
        PreviewGlassTint.luminanceOf(pixels)
    }.getOrDefault(fallback)
}
