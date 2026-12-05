package com.hmx.pdf.preview

/**
 * The preview card's geometry, kept as plain floats so unit tests can assert the layering rules
 * without a Compose or Android runtime.
 *
 * Fixed layers, drawn in this order:
 *
 *  1. the card surface (paper + the page viewport, clipped to the card);
 *  2. the header band, edge to edge at the top, glass over whatever the page puts under it;
 *  3. the compact floating Open pill near the bottom, above the document.
 *
 * The page viewport covers the whole card and is clipped, so a zoomed page can slide *under* the
 * chrome but can never draw on top of it: the chrome layer is composed after the content layer.
 * At rest the page is fitted to [safeViewportHeightPx] / [safeViewportWidthPx], i.e. the card minus
 * the header and the bottom reserve that keeps the last page clear of the floating pill.
 */
object PreviewLayout {
    /** Continuous card corners; the header band and card share the outer curve. */
    const val CARD_CORNER_DP = 30f

    /** Handle + one row of name/meta and the round controls, with the row's own padding. */
    const val HEADER_HEIGHT_DP = 96f

    /** The floating Open pill: a compact 48 dp capsule, not a full-width footer. */
    const val FLOATING_ACTION_HEIGHT_DP = 48f

    /** Gap between the pill and the card's bottom edge. */
    const val FLOATING_ACTION_BOTTOM_GAP_DP = 18f

    /** Space the last page can scroll clear of: pill height plus a gap above and below. */
    const val VIEWPORT_BOTTOM_RESERVE_DP =
        FLOATING_ACTION_HEIGHT_DP + FLOATING_ACTION_BOTTOM_GAP_DP * 2f

    const val MENU_WIDTH_DP = 236f
    const val MENU_TOP_GAP_DP = 6f
    const val MENU_END_GAP_DP = 12f

    const val CARD_MAX_WIDTH_DP = 680f

    /**
     * Card width as a fraction of the usable area. Raised from 0.94 to 0.96 with the outer
     * horizontal margin reduced to [CARD_SIDE_MARGIN_DP], so the document gains a little width
     * without ever reaching the screen edges or losing balanced left/right insets.
     */
    const val CARD_WIDTH_FRACTION = 0.96f

    /** Balanced left/right margin outside the card, on top of the system insets. */
    const val CARD_SIDE_MARGIN_DP = 10f

    /**
     * Initial card height as a fraction of the usable area (screen minus status/navigation bars and
     * the card's own margins). Responsive by construction: there is deliberately no fixed maximum,
     * so the card tracks the available height on phones, foldables and tablets alike.
     */
    const val CARD_HEIGHT_FRACTION = 0.90f
    const val CARD_MIN_HEIGHT_DP = 320f

    /**
     * Upper bound on the raster scale requested while pinch-zooming in. The display can still zoom
     * to [PageTransform.MAX_SCALE]; this keeps the visible pages sharp without allocating an
     * unbounded bitmap on a low-RAM device. [PreviewPaging.MAX_PAGE_PIXELS] is the hard safety cap.
     */
    const val MAX_ZOOM_RENDER_SCALE = 2.5f

    /** Bottom inset between the card and the navigation bar, as in the app's sheets. */
    const val CARD_SCREEN_MARGIN_DP = 10f

    /** Height the card should take from [usableHeightPx] (already inset and padded). */
    fun cardHeightPx(usableHeightPx: Float): Float =
        (usableHeightPx * CARD_HEIGHT_FRACTION).coerceAtLeast(0f)

    /**
     * The fraction of the list width one page occupies at [scale]. Zooming in keeps the existing
     * full-width page (the plane is transformed by graphicsLayer); zooming out shrinks the laid-out
     * page so the `LazyColumn` genuinely fits more pages on screen instead of only shrinking the
     * current viewport.
     */
    fun pageWidthFraction(scale: Float): Float =
        scale.coerceIn(PageTransform.MIN_SCALE, 1f)

    /** Raster multiplier used for visible pages while zoomed in; never below the 1× base render. */
    fun renderScale(scale: Float): Float =
        scale.coerceIn(1f, MAX_ZOOM_RENDER_SCALE)

    /** Vertical space the page may use at rest: the card minus the header and bottom reserve. */
    fun safeViewportHeightPx(cardHeightPx: Float, density: Float): Float {
        if (density <= 0f) return 0f
        return (cardHeightPx - (HEADER_HEIGHT_DP + VIEWPORT_BOTTOM_RESERVE_DP) * density)
            .coerceAtLeast(0f)
    }

    /** Horizontal space the page may use at rest. The card's own horizontal padding lives outside. */
    fun safeViewportWidthPx(cardWidthPx: Float): Float = cardWidthPx.coerceAtLeast(0f)

    /** The header band, in card pixels. */
    fun headerBandPx(cardWidthPx: Float, density: Float): FloatArray =
        floatArrayOf(0f, 0f, cardWidthPx, HEADER_HEIGHT_DP * density)

    /** Top of the floating pill, in card pixels. It is horizontally centred by the caller. */
    fun floatingActionTopPx(cardHeightPx: Float, density: Float): Float =
        cardHeightPx - (FLOATING_ACTION_BOTTOM_GAP_DP + FLOATING_ACTION_HEIGHT_DP) * density

    /** True when the header and a usable page area fit inside a card of [cardHeightPx]. */
    fun fitsInside(cardHeightPx: Float, density: Float): Boolean =
        safeViewportHeightPx(cardHeightPx, density) > 0f &&
            HEADER_HEIGHT_DP * density + VIEWPORT_BOTTOM_RESERVE_DP * density <= cardHeightPx
}
