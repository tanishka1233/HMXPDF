package com.hmx.pdf.preview

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The state of one pannable page, in pixels. Used by the PDF page, the Office/DOCX page and the
 * image preview alike, so pinch, pan and double tap behave identically in all three.
 *
 * Coordinates are *viewport* pixels (the clipped area the page is drawn in). The page is always
 * centred at scale 1 and the pan is clamped to the overflow, so the user can never drag a page into
 * empty space, and zooming back out always returns the page to its fitted place.
 */
data class PageTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
) {
    fun withScale(
        next: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        focusX: Float,
        focusY: Float,
        pageWidth: Float = viewportWidth,
        pageHeight: Float = viewportHeight
    ): PageTransform {
        val target = next.coerceIn(MIN_SCALE, MAX_SCALE)
        if (viewportWidth <= 0f || viewportHeight <= 0f) return copy(scale = target)
        // At or below fit the page is centred and the document scrolls normally; there is no pan
        // overflow to preserve. This also makes crossing back through 1.0 recentre cleanly.
        if (target <= 1.0001f) return PageTransform(scale = target)
        // Coming from a zoomed-out (re-laid-out) page there are no meaningful viewport offsets yet,
        // so start the focal zoom from a centred page instead of inventing a large jump. Starting
        // from fit still uses the normal focal maths.
        if (scale < 0.9999f) return PageTransform(scale = target).bounded(viewportWidth, viewportHeight, pageWidth, pageHeight)
        // Focal-point zoom: the content point under the fingers stays under the fingers. Content is
        // drawn at `scale` about the viewport centre and then moved by the offset, so a point at
        // viewport distance `d` from the centre maps to `d * scale` — the offset has to absorb the
        // difference, scaled from the old zoom to the new one.
        val ratio = target / scale
        val nextX = offsetX * ratio + (focusX - viewportWidth / 2f) * (1f - ratio)
        val nextY = offsetY * ratio + (focusY - viewportHeight / 2f) * (1f - ratio)
        return PageTransform(target, nextX, nextY).bounded(viewportWidth, viewportHeight, pageWidth, pageHeight)
    }

    fun pannedBy(
        dx: Float,
        dy: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        pageWidth: Float = viewportWidth,
        pageHeight: Float = viewportHeight
    ): PageTransform {
        if (scale <= 1.0001f) return copy(offsetX = 0f, offsetY = 0f)
        return copy(offsetX = offsetX + dx, offsetY = offsetY + dy)
            .bounded(viewportWidth, viewportHeight, pageWidth, pageHeight)
    }

    /** Clamps the offset so a zoomed page covers the viewport and stops at its own edges. */
    fun bounded(
        viewportWidth: Float,
        viewportHeight: Float,
        pageWidth: Float = viewportWidth,
        pageHeight: Float = viewportHeight
    ): PageTransform {
        val limitX = max(0f, (pageWidth * scale - viewportWidth) / 2f)
        val limitY = max(0f, (pageHeight * scale - viewportHeight) / 2f)
        return copy(
            offsetX = offsetX.coerceIn(-limitX, limitX),
            offsetY = offsetY.coerceIn(-limitY, limitY)
        )
    }

    /** What a double tap does: zoom in on the tapped point, or back to the fitted page. */
    fun toggledAt(
        focusX: Float,
        focusY: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        pageWidth: Float = viewportWidth,
        pageHeight: Float = viewportHeight
    ): PageTransform =
        if (scale < 0.9999f || scale > 1.05f) PageTransform()
        else PageTransform().withScale(DOUBLE_TAP_SCALE, viewportWidth, viewportHeight, focusX, focusY, pageWidth, pageHeight)

    /** True when the page is zoomed in far enough that a drag should pan it rather than scroll. */
    val isZoomed: Boolean get() = scale > 1.0001f

    /** True when the page is smaller than its fitted size and the list can show more pages. */
    val isZoomedOut: Boolean get() = scale < 0.9999f

    /** Width fraction a paged document should occupy at this scale (see [PreviewLayout]). */
    val layoutScale: Float get() = scale.coerceIn(MIN_SCALE, 1f)

    /** Restored after a rotation: the same zoom, re-clamped to the new viewport. */
    fun rebound(oldWidth: Float, oldHeight: Float, newWidth: Float, newHeight: Float): PageTransform {
        if (newWidth <= 0f || newHeight <= 0f) return PageTransform()
        val sx = if (oldWidth > 0f) newWidth / oldWidth else 1f
        val sy = if (oldHeight > 0f) newHeight / oldHeight else 1f
        val rescaled = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        return PageTransform(rescaled, offsetX * sx, offsetY * sy).bounded(newWidth, newHeight)
    }

    companion object {
        /**
         * Minimum displayed scale. 0.35 puts roughly three to four A4 pages in a phone-height
         * viewport, matching the reference screenshot, without making text unreadably small.
         */
        const val MIN_SCALE = 0.35f
        const val MAX_SCALE = 6f
        const val DOUBLE_TAP_SCALE = 2.5f

        /** The bitmap's fitted rect inside the viewport, preserving its aspect ratio. */
        fun fittedWidth(viewportWidth: Float, viewportHeight: Float, contentWidth: Int, contentHeight: Int): Float {
            if (contentWidth <= 0 || contentHeight <= 0) return viewportWidth
            val contentAspect = contentWidth.toFloat() / contentHeight.toFloat()
            if (contentAspect <= 0f) return viewportWidth
            val viewportAspect = if (viewportHeight > 0f) viewportWidth / viewportHeight else contentAspect
            return if (contentAspect > viewportAspect) viewportWidth
            else max(1f, viewportHeight * contentAspect)
        }

        fun fittedHeight(viewportWidth: Float, viewportHeight: Float, contentWidth: Int, contentHeight: Int): Float {
            if (contentWidth <= 0 || contentHeight <= 0) return viewportHeight
            val contentAspect = contentWidth.toFloat() / contentHeight.toFloat()
            if (contentAspect <= 0f) return viewportHeight
            val viewportAspect = if (viewportHeight > 0f) viewportWidth / viewportHeight else contentAspect
            return if (contentAspect > viewportAspect) max(1f, viewportWidth / contentAspect)
            else viewportHeight
        }
    }
}

/**
 * Whether a vertical drag that started on the page should move the page or the card. A zoomed page
 * always pans (the user is reading); an unzoomed page gives the gesture to the card, which closes on
 * a pull-down and opens on a pull-up, exactly as the header does.
 */
object PreviewGesture {
    fun dragMovesPage(transform: PageTransform): Boolean = transform.isZoomed

    /** A drag that has moved this far horizontally is a pan, never a card dismissal. */
    const val PAN_SLOP_DP = 8f

    fun isHorizontal(dx: Float, dy: Float, density: Float): Boolean {
        if (density <= 0f) return false
        val slop = PAN_SLOP_DP * density
        return abs(dx) > slop && abs(dx) > abs(dy)
    }

    /** Card dismissal follows the dominant vertical movement, never an accidental diagonal. */
    fun shouldDismiss(dx: Float, dy: Float, density: Float): Boolean =
        dy > 0f && !isHorizontal(dx, dy, density)
}

/**
 * Which ink the floating glass should use for the content actually behind it. This is the HMXPDF
 * equivalent of Artefact's adaptive luminance: the preview knows its own pages, so it can measure
 * them once instead of sampling the screen.
 */
object PreviewGlassTint {
    /**
     * 0 (black) … 1 (white) luminance of a bitmap's visible area. [sample] walks the provided ARGB
     * pixels; it skips fully transparent cells, so rounding a picture with transparency does not
     * count as black. Pure and JVM-testable.
     */
    fun luminanceOf(pixels: IntArray, count: Int = pixels.size): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        var used = 0
        val end = min(count, pixels.size)
        for (index in 0 until end) {
            val pixel = pixels[index]
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 8) continue
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            sum += (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
            used++
        }
        if (used == 0) return 0f
        return (sum / used).toFloat()
    }

    /**
     * Dark ink over a light page, white over a dark one. [measured] is false until a real reading
     * exists; then the theme's fallback applies. Hysteresis keeps a mid-grey page from flickering.
     */
    fun isLightBackdrop(luminance: Float, previous: Boolean = false, measured: Boolean = true): Boolean {
        if (!measured) return previous
        return when {
            luminance > 0.60f -> true
            luminance < 0.52f -> false
            else -> previous
        }
    }

    /** The theme's honest guess before any page is measured. */
    fun fallbackIsLight(isDarkTheme: Boolean): Boolean = !isDarkTheme
}

/** The menu's anchor maths, shared by the single top-right menu and its dismissal. */
object PreviewMenuAnchor {
    /** Menu top-left, in card pixels: under the three-dot button, right-aligned inside the card. */
    fun topLeftPx(
        cardWidthPx: Float,
        headerTopPx: Float,
        density: Float
    ): Pair<Float, Float> {
        val width = PreviewLayout.MENU_WIDTH_DP * density
        val x = (cardWidthPx - width - PreviewLayout.MENU_END_GAP_DP * density).coerceAtLeast(0f)
        val y = headerTopPx + PreviewLayout.MENU_TOP_GAP_DP * density
        return x to y
    }
}
