package com.hmx.pdf.ui.screen

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hmx.pdf.R
import com.hmx.pdf.ui.components.GlassMotion
import com.hmx.pdf.ui.utils.liquidPressGlow
import com.hmx.pdf.ui.components.chipGlassSurface
import com.hmx.pdf.ui.utils.DocumentOpenOrigin
import com.hmx.pdf.utils.DocKind
import com.hmx.pdf.utils.docKindOf
import kotlinx.coroutines.launch

/** Fraction of the row width a swipe must cross to commit the delete. */
private const val SwipeCommitFraction = 0.40f

/**
 * How "armed" a swipe of [travel] px looks on a row [width] px wide: 0 until the swipe is well
 * underway, ramping to 1 right at [SwipeCommitFraction]. Drives the delete icon's scale.
 */
private fun armProgress(travel: Float, width: Float): Float {
    if (width <= 0f) return 0f
    val p = (travel / width).coerceIn(0f, 1f)
    return ((p - (SwipeCommitFraction - 0.22f)) / 0.22f).coerceIn(0f, 1f)
}

/** Fraction of the row width over which the slab reaches its full red. */
private const val RedRampFraction = 0.25f

/** The pale red the slab starts on, so the first quarter of the swipe reads as a hint. */
private val SwipeRedLight = Color(0xFFEF7B7B).copy(alpha = 0.55f)

/** The committed red. Reached at [RedRampFraction] and held for the rest of the travel. */
private val SwipeRedFull = Color(0xFFE53935)

/**
 * The slab colour for a swipe of [travel] px on a row [width] px wide.
 *
 * Separate from [armProgress] on purpose. The icon is allowed to hold back and then pop right at
 * the commit point, but the colour is the thing you read first, and ramping it against a 0.40
 * threshold meant the row stayed almost neutral through most of the gesture and then went red in a
 * rush. Full red by a quarter of the width instead: pale while you are still deciding, unambiguous
 * well before you have to commit, and flat afterwards so the last half of the travel does not keep
 * shifting under the finger.
 */
private fun swipeRed(travel: Float, width: Float): Color {
    if (width <= 0f) return SwipeRedLight
    val t = (travel / (width * RedRampFraction)).coerceIn(0f, 1f)
    return lerp(SwipeRedLight, SwipeRedFull, t)
}

/**
 * Row geometry, deliberately **not** snapshot state.
 *
 * `onGloballyPositioned` fires for a row whenever it is re-placed, and a delete re-places every row
 * below the one collapsing on every frame of the animation. Writing these into `mutableStateOf`
 * therefore recomposed most of the list ~60 times a second for the length of the delete — each of
 * those recompositions re-running `docKindOf`, the size/date formatting and the badge lookup for a
 * row whose contents had not changed at all. Nothing observes these reactively: the long-press and
 * the drag both read them at gesture time, long after they are set.
 */
private class RowMetrics {
    var leftX = 0f
    var topY = 0f
    var height = 0f
    var width = 1f
}

/**
 * One recents entry. Liquid-glass press: no grey ripple; the row eases down with a soft
 * spring while held (like an Apple button), then springs back on release. It reports its
 * root-space position on long-press so the reaction pill can anchor to it.
 */
@Composable
internal fun RecentRow(
    recent: com.hmx.pdf.data.repository.RecentFile,
    backdrop: com.kyant.backdrop.Backdrop,
    isLight: Boolean,
    textColor: Color,
    secondaryColor: Color,
    // True once the long-press menu's "Remove" targets this row: it plays the same exit a swipe does.
    pendingDelete: Boolean,
    // True while this row's context menu is open: it lifts slightly above the dimmed screen.
    lifted: Boolean,
    onClick: () -> Unit,
    onLongClick: (bounds: androidx.compose.ui.geometry.Rect) -> Unit,
    onDelete: () -> Unit
) {
    val metrics = remember { RowMetrics() }
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    // Held: eases down. Menu opens: springs UP past rest (the iOS context-menu "lift"), so the
    // row reads as picked up out of the list the menu grows from.
    val rowScale by animateFloatAsState(
        when {
            lifted -> 1.025f
            rowPressed -> 0.96f
            else -> 1f
        },
        if (lifted) GlassMotion.morph() else spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
        label = "recentPress"
    )
    // Swipe-to-delete. Left only: a rightward drag has no meaning here, and allowing it would
    // just expose empty space behind the row.
    val swipeX = remember { Animatable(0f) }
    // Opacity of the row AND its red slab together. The card and the slab fade as ONE object so the
    // red can never outlive the card it belongs to (the old "bare red band" overlap glitch). The gap
    // the row leaves behind is now closed by the container's `animateContentSize` spring, not by the
    // row collapsing its own height — so the exit here is a single, clean fade with no layout phase
    // fighting the drag, and no per-row re-blur tail.
    val exitAlpha = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    // The single exit animation, shared by the swipe commit and the menu's "Remove". Guarded so the
    // two paths can't both fire it. A quick fade, then hand back to the parent to drop the row —
    // whereupon the container springs the gap shut.
    val exiting = remember { mutableStateOf(false) }
    suspend fun runExit() {
        if (exiting.value) return
        exiting.value = true
        exitAlpha.animateTo(0f, tween(140, easing = FastOutLinearInEasing))
        onDelete()
    }
    LaunchedEffect(pendingDelete) { if (pendingDelete) runExit() }

    Box(
        Modifier
            .fillMaxWidth()
            // Read inside the lambda, so the fade invalidates draw only. Wraps both the slab and
            // the card, which is the whole point — see [exitAlpha]. The gap-close is the container's
            // job now (its `animateContentSize` spring), so this row never animates its own height.
            .graphicsLayer { alpha = exitAlpha.value }
            .clip(RoundedCornerShape(16.dp))
            .onGloballyPositioned {
                val pos = it.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                metrics.leftX = pos.x
                metrics.topY = pos.y
                metrics.height = it.size.height.toFloat()
                metrics.width = it.size.width.toFloat().coerceAtLeast(1f)
            }
    ) {
        // The delete slab behind the row. Every read of `swipeX` here happens inside a draw
        // lambda, so a drag invalidates draw only — it never recomposes the row.
        Row(
            Modifier
                .matchParentSize()
                // Ease the slab in over the first sliver of travel instead of snapping it fully
                // opaque the instant the finger moves (the old `if (swipeX < 0) 1 else 0` toggle —
                // that hard flip, plus the pale red appearing at full strength, was the "red
                // glitching" pop). Now it fades up with the drag and fades back out cleanly on a
                // spring-back, so a half-swipe that is released leaves no red flash behind.
                .graphicsLayer {
                    val travel = -swipeX.value
                    alpha = (travel / (metrics.width * 0.10f)).coerceIn(0f, 1f)
                }
                .drawBehind {
                    // Pale for the first quarter of the travel, solid red from there on. See
                    // [swipeRed] — the ramp is deliberately much earlier than the commit point.
                    drawRect(swipeRed(-swipeX.value, size.width))
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            Icon(
                Icons.Rounded.DeleteOutline,
                stringResource(R.string.recents_swipe_delete),
                Modifier
                    .padding(end = 20.dp)
                    .size(22.dp)
                    // Reads `swipeX` inside the layer block, so the drag invalidates draw only.
                    .graphicsLayer {
                        val travel = -swipeX.value
                        val w = metrics.width
                        val t = armProgress(travel, w)
                        val s = 0.82f + 0.33f * t
                        scaleX = s; scaleY = s
                        // Without this the icon is fully formed after one pixel of drag.
                        alpha = (travel / (w * 0.12f)).coerceIn(0f, 1f)
                    },
                Color.White
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationX = swipeX.value
                    scaleX = rowScale
                    scaleY = rowScale
                }
                // Each row is a chip of the same glass as the title pills.
                .chipGlassSurface(
                    backdrop,
                    shape = { com.kyant.shapes.RoundedRectangle(16.dp) },
                    surface = if (isLight) Color.White.copy(0.45f) else Color.White.copy(0.08f)
                )
                .clip(RoundedCornerShape(16.dp))
                .liquidPressGlow(rowInteraction, onLight = isLight)
                .combinedClickable(
                    interactionSource = rowInteraction,
                    indication = null,
                    onClick = {
                        // The viewer grows out of this row (see DocumentOpenOrigin).
                        val vw = view.width.toFloat()
                        val vh = view.height.toFloat()
                        if (vw > 0f && vh > 0f) {
                            DocumentOpenOrigin.set(
                                (metrics.leftX + metrics.width / 2f) / vw,
                                (metrics.topY + metrics.height / 2f) / vh
                            )
                        }
                        onClick()
                    },
                    onLongClick = {
                        onLongClick(
                            androidx.compose.ui.geometry.Rect(
                                metrics.leftX, metrics.topY, metrics.leftX + metrics.width, metrics.topY + metrics.height
                            )
                        )
                    }
                )
                // A pinned row is an explicit "keep this" — it doesn't swipe away.
                .then(
                    if (recent.pinned) Modifier else Modifier.pointerInput(Unit) {
                        val velocityTracker = VelocityTracker()
                        // Both live in the gesture scope, not in composition, so neither the arming
                        // tick nor the drag itself recomposes the row.
                        var wasArmed = false
                        // The authoritative drag offset. Reading it back off `swipeX` instead was a
                        // lag bug: `snapTo` is suspending, so it lands on the next dispatch, and
                        // every pointer event that arrived in the same frame computed its target
                        // from the same stale value — the row fell behind a fast finger.
                        var offset = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                velocityTracker.resetTracking()
                                wasArmed = false
                                offset = swipeX.value
                            },
                            onDragEnd = {
                                val vx = velocityTracker.calculateVelocity().x
                                val commitAt = metrics.width * SwipeCommitFraction
                                // Commit on distance OR on a fast flick. Requiring 40% of the row
                                // every time made a quick, confident swipe spring back.
                                if (-offset > commitAt || vx < -900f) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                                    scope.launch {
                                        // Carry the swipe's momentum: keep sliding the card off to the
                                        // left while it dissolves, so the gesture never stalls into a
                                        // "stop, then fade" hitch. The slide and the fade run together;
                                        // the fade (140ms, inside runExit) finishes first and hands the
                                        // removal back to the parent, at which point the container's
                                        // animateContentSize spring closes the gap with its bounce. The
                                        // slab fades as one object with the card (exitAlpha), so no bare
                                        // red is ever left shrinking on its own.
                                        launch { swipeX.animateTo(-metrics.width, tween(190, easing = FastOutLinearInEasing)) }
                                        runExit()
                                    }
                                } else {
                                    scope.launch { swipeX.animateTo(0f, spring(dampingRatio = 0.68f, stiffness = 420f)) }
                                }
                            },
                            onDragCancel = {
                                scope.launch { swipeX.animateTo(0f, spring(dampingRatio = 0.68f, stiffness = 420f)) }
                            }
                        ) { change, dragAmount ->
                            // Consume horizontal only, so the LazyColumn keeps its vertical scroll.
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val width = metrics.width
                            val commitAt = width * SwipeCommitFraction
                            // Past the commit point the row gets heavier — further travel moves it
                            // at a third speed. The threshold becomes something you feel through the
                            // resistance rather than a number you cross blind.
                            val resisted =
                                if (-offset > commitAt && dragAmount < 0f) dragAmount * 0.32f else dragAmount
                            offset = (offset + resisted).coerceIn(-width, 0f)
                            val nowArmed = -offset > commitAt
                            if (nowArmed != wasArmed) {
                                wasArmed = nowArmed
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            val target = offset
                            scope.launch { swipeX.snapTo(target) }
                        }
                    }
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Icon + badge reflect the ORIGINAL file type (from its name), so a
            // recents list of mixed docx/xlsx/pptx/images reads at a glance.
            val kind = docKindOf(recent.name)
            val (kIcon, kColor, kLabel) = kindVisual(kind)
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(kColor.copy(alpha = if (isLight) 0.14f else 0.25f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(kIcon, null, Modifier.size(23.dp), kColor)
            }
            Column(Modifier.weight(1f)) {
                BasicText(
                    recent.name,
                    style = TextStyle(textColor, 14.sp, FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val timeStr = formatTimestamp(recent.timestamp)
                val sizeStr = if (recent.sizeBytes > 0) " · ${formatFileSize(recent.sizeBytes)}" else ""
                // A spreadsheet has sheets, not pages — the count is the same number, the noun isn't.
                val countStr = when {
                    recent.pageCount <= 0 -> ""
                    kind == DocKind.Excel -> " · ${stringResource(R.string.recents_sheet_count, recent.pageCount)}"
                    else -> " · ${stringResource(R.string.recents_page_count, recent.pageCount)}"
                }
                BasicText("$timeStr$sizeStr$countStr", style = TextStyle(secondaryColor, 11.sp))
            }

            // Pinned marker. Contained in the same kind of translucent tinted chip the rest of the
            // app uses so it reads as an intentional status badge rather than a stray glyph. The mark
            // itself is a shield-with-check ("kept") — cleaner and more legible at this size than the
            // old leaning pushpin, and it no longer needs a rotation to look deliberate.
            if (recent.pinned) {
                val pinOrange = Color(0xFFFF9500)
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(50))
                        .background(pinOrange.copy(alpha = if (isLight) 0.16f else 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.ic_pinned_badge),
                        stringResource(R.string.recents_unpin),
                        Modifier.size(15.dp),
                        pinOrange
                    )
                }
            }

            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(kColor.copy(0.12f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                BasicText(kLabel, style = TextStyle(kColor, 9.sp, FontWeight.Bold))
            }
        }
    }
}
