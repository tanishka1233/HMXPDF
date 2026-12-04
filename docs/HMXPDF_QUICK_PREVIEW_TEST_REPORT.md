# HMXPDF Quick Preview Test Report

## Test coverage added

The JVM preview contract suite now covers intent parsing, MIME/document-kind resolution, URI/name safety, preview limits, cleanup and existing behavior, plus added assertions for:

- positive clipped page viewport and fixed header/footer band geometry;
- focal-point pinch zoom, zoom-out reset, double-tap toggle, and aspect-ratio fitting;
- pan limits based on the fitted page rather than the viewport, and no pan at fitted scale;
- page-pan versus card-dismiss gesture intent and horizontal-drag separation;
- adaptive luminance fallback/hysteresis and alpha-aware bitmap sampling;
- single menu anchor bounds and Quick Preview default setting.

## Runtime behaviors requiring device coverage

- PDF first page, image, text/CSV/Markdown, DOCX/XLSX/PPTX and optional Office-engine handling through existing loaders.
- `ACTION_VIEW`, `ACTION_SEND`, and `ACTION_SEND_MULTIPLE` URI grant continuity; Open, Close, Share, Save, Open with.
- Fixed chrome under pinch/pan, two-finger gesture feel, drag-to-close/open coexistence, aspect ratio, pan boundaries, configuration change.
- Cross-window blur enabled/disabled and manufacturer-specific translucent Activity behavior.
- Low-memory / large-file cleanup and provider behavior.

No device or emulator is available here, so those remain explicitly **not runtime-tested**. No local build was run. GitHub Actions unit-test, lint, debug APK and release-guard outcomes will be appended after the remote workflow completes. No claim of end-to-end or visual device verification is made.
