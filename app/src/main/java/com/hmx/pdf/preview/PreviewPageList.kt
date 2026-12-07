package com.hmx.pdf.preview

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/** Fixed-layer floating card: clipped page viewport, fixed glass header, floating Open pill. */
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
internal fun PagedPreviewBody(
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
