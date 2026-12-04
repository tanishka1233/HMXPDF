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

No device or emulator is available here, so those remain explicitly **not runtime-tested**. No local build was run. No claim of end-to-end or visual device verification is made.

## GitHub Actions validation

- Repository: [`tanishka1233/HMXPDF`](https://github.com/tanishka1233/HMXPDF)
- Existing feature branch: `feature/hmxpdf-backend-integration`
- Quick Preview integration commit: `ade495ddb5dfeaf6882b326d83f7a8ede9ff06be`
- Final branch tip tested: `af765e8d9bfac45830636f25ce5b7ef8526f5a2b`
- Workflow run: [Android build #47402625488](https://github.com/tanishka1233/HMXPDF/actions/runs/47402625488) on the final branch tip — **success**
- JVM unit tests: **535 tests, 0 failures, 0 errors, 42 skipped**; the full JVM unit-test step also passed.
- Android lint: **passed** (`lintPlayDebug`).
- Debug APK build and upload: **passed** (`assemblePlayDebug`).
- APK artifact: [hmx-pdf-debug-apk](https://github.com/tanishka1233/HMXPDF/actions/runs/47402625488/artifacts/15879001602)
- Release guard: **passed**. No release was published; release and staging jobs were skipped.

The test-result artifact is available from the same workflow run. These are cloud CI results; no APK build was run locally.
