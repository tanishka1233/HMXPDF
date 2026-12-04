# Artefact Liquid Glass Implementation Analysis

**Source reviewed:** `/tmp/opencode/artefact`, especially `android/app/src/main/java/com/chethan616/clearpdf/preview/QuickPreview.kt`, `QuickPreviewActivity.kt`, `ui/glass/Surfaces.kt`, `AdaptiveGlass.kt`, `AdaptiveInk.kt`, `Backdrops.kt`, and `docs/quick-preview.md`.

## What the source actually does

- Quick Preview is a regular translucent Activity, not an Android overlay. The theme sets a transparent window, no system dim, and no entry/exit window animation. Android continues drawing the calling Activity below it. API 31+ cross-window blur is requested best-effort; `WindowManager.isCrossWindowBlurEnabled` can disable it.
- `QuickPreview.kt` composes the page/card as one draw layer using `GlassLayer`: `rememberLayerBackdrop()` records the lower content; `rememberCombinedBackdrop(below, layer)` makes that content available to glass controls composed above it. The floating menu is in that upper composition, so its `drawBackdrop` can sample the card/page.
- The glass material uses the app's `drawBackdrop` pipeline: color/vibrancy, blur, lens/refraction, specular highlight, and translucent wash. `GlassSettings` scales those effects. The glass is local to Artefact's Compose window; it does not directly sample another application's pixels.
- Adaptive luminance (`AdaptiveGlass.kt`) records the surface backdrop into a small `GraphicsLayer`, downsamples to a 12×12 bitmap, computes luminance and texture, and animates the wash/effect response. Ink switches with hysteresis. `AdaptiveInk.kt` separately uses `PixelCopy` on API 26+ to sample a downscaled copy of its own Activity window; API 25 and lower use the theme fallback. This sampler is not a reliable cross-app backdrop sampler.
- The card/header/footer/menu are distinct Compose layers. `PageCanvas` and picture/map content apply their own transforms; menu and controls are siblings over the content. This is the relevant fixed-control pattern; copying Artefact's PDF renderer would not be relevant to HMXPDF.

## Android limits and faithful adaptation

HMXPDF's preview can sample its own page bitmap/layer, which is both more precise and less expensive than repeatedly reading the caller's window. It cannot promise live cross-window sampling of WhatsApp, Gmail, or a file manager. Cross-window blur is OS/vendor/battery dependent and is a separate window effect, not Compose backdrop blur. API 31+ blur-behind remains best-effort; when absent, the caller is dimmed but not blurred. The HMXPDF glass still renders over its own document on supported GPU/API paths; its tint uses the known preview-page luminance, with a theme fallback while loading and on failures.

## Porting boundary

Adapted concepts: translucent Activity, caller-preserving close, one explicit Open hand-off, recorded local page backdrop, translucent wash, blur/lens/highlight, adaptive ink, fixed chrome over clipped content. Not copied: Artefact's app identity/assets, document engines, unrelated glass controls, or its runtime screen sampler. HMXPDF continues to use its existing PDF, Office, image, and text loaders and its existing FileProvider/security configuration.
