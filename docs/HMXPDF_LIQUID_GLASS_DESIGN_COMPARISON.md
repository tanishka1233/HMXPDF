# HMXPDF Liquid Glass Design Comparison

| Behavior | Artefact source | HMXPDF implementation | Limitation |
|---|---|---|---|
| Caller remains visible | Translucent Activity + transparent window | Same Activity/window approach | OEM task/window policy varies |
| Backdrop | App's `GlassLayer` records page content, `drawBackdrop` samples it | `PreviewGlassLayer` records the HMXPDF page plane; fixed bands sample the combined page layer | Caller-app pixels are not directly available to Compose |
| Blur | Compose backdrop blur and optional Android cross-window blur | HMXPDF shared effect stack for in-card backdrop; API 31+ blur-behind best-effort | Unsupported/disabled blur falls back to tinted translucent glass and scrim |
| Refraction/highlight | Lens effect + specular highlight | HMXPDF's `glassEffects` + `glassHighlight`, tuned for readable glass | Lens shader only where supported by the library/API/GPU |
| Adaptive tint | Recorded luminance/texture; `PixelCopy` for own window ink; hysteresis | Downsampled preview bitmap luminance; dark ink on light page, white on dark page | Static page-mean reading; not per-control regional sampling |
| Header/footer | Controls composed above page | Explicit fixed header and footer sibling layer | No dynamic blur sample of the external caller |
| Zoom/pan | Content gesture transforms | Focal zoom, fitted-aspect pan bounds, zoom reset and orientation rebounding | Device gesture feel remains unverified without a device |
| Controls | Floating glass controls/menu | Exactly one top-right overflow, one close, one centered bottom Open | Menu is rendered in the card layer, not an OS popup |

## Appearance/fallback policy

Glass remains translucent, with a fine edge and HMXPDF's configurable refraction/highlight. The preview darkens/milks the surface and chooses contrasting ink based on the known page luminance. For loading, failed, or unsupported pages, the app theme supplies a stable guess. On platforms where backdrop effects are unavailable, the controls remain usable with their translucent wash and border; no claim is made that they sample pixels from another application.
