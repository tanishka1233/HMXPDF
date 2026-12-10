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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hmx.pdf.R
import com.hmx.pdf.ui.theme.LiquidGlassColors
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
