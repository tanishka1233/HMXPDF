# HMXPDF Quick Preview Zoom/Pan Architecture

## Layer tree

1. Transparent full-window Activity and caller scrim.
2. Rounded card with a page-recording backdrop.
3. Clipped page plane: fitted bitmap/text/document preview, transform gestures and scrollable text.
4. Fixed glass header and fixed glass footer composed as siblings above the page plane.
5. The only overflow menu is attached to the top-right header control; the footer contains one centered Open action.

The page plane is clipped to the card. It may move behind the header/footer; it cannot draw above them because the chrome is later in the Compose draw order. Header/footer positions are not part of the page transform.

## Transform model (`PreviewPageTransform.kt`)

`PageTransform` stores uniform scale and x/y offsets in viewport pixels. At scale 1, the page is centered and fitted with its source aspect ratio. Pinch zoom computes the new offset around the gesture centroid so the same content point stays under the fingers. The scale is clamped to 1–6; reaching 1 resets pan. Double tap toggles between fitted size and 2.5× at the tap point.

Bounds are computed from the fitted page dimensions: `maxPanX = max(0, (pageWidth * scale - viewportWidth) / 2)` and similarly for Y. This avoids exposing blank space and prevents portrait/landscape pages from getting excess pan in their letterboxed dimension. A changed viewport re-scales offsets and re-bounds them, retaining zoom when the card rotates/resizes.

At fitted scale, page-area drags are not page pans; the header remains the reliable close/open drag region. While zoomed, the transform gesture owns page movement, preventing a reading pan from dismissing the card. Horizontal movement is not treated as vertical card dismissal.

## Limits

Bitmap previews are bounded by their existing loaders (PDF thumbnail maximum 1200×2400, image maximum 2048 px/4 MP). A larger zoom enlarges that preview bitmap and cannot create detail not present in it; Open launches the existing full viewer. Text remains a scroll view. There is no device/emulator available in this environment, so multi-touch arbitration, animation feel, rotation visuals, and hardware-specific clipping need runtime confirmation.
