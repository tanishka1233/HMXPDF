# HMXPDF Quick Preview Test Report

## Test coverage added

The JVM preview contract suite now covers intent parsing, MIME/document-kind resolution, URI/name safety, preview limits, cleanup and existing behavior, plus added assertions for:

- positive clipped page viewport and fixed header/footer band geometry;
- focal-point pinch zoom, zoom-out reset, double-tap toggle, and aspect-ratio fitting;
- pan limits based on the fitted page rather than the viewport, and no pan at fitted scale;
- page-pan versus card-dismiss gesture intent and horizontal-drag separation;
- adaptive luminance fallback/hysteresis and alpha-aware bitmap sampling;
- single menu anchor bounds and Quick Preview default setting.

## Phase 2 additions

- `app/src/test/java/com/hmx/pdf/preview/PreviewMemoryPolicyTest.kt` (JVM): proves the explicit
  page-count and byte ceilings keep the visible window, prefer nearest neighbours, evict
  farthest-first, tolerate empty/out-of-range caches, and never evict visible pages even when they
  exceed the byte budget. It also proves the memory-pressure keep set is the visible window (or
  page 0 before a viewport).
- `app/src/androidTest/java/com/hmx/pdf/QuickPreviewInstrumentationTest.kt` (debug/cloud):
  - `file://` PDF loads page 0 and survives `ActivityScenario.recreate()`;
  - a `content://` URI supplied by the app FileProvider loads;
  - a non-seekable provider pipe exercises the bounded private-copy fallback;
  - a password-protected PDF reports `PreviewFailureKind.PASSWORD`;
  - after rendering a neighbour, `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` drops it while keeping
    the visible page;
  - Back finishes the preview and Open hands off to `DocumentActivity`.
- `app/src/debug/java/com/hmx/pdf/NonSeekablePdfProvider.kt` plus a debug manifest entry: a
  test-only provider that deliberately returns a pipe. It is not in any release artifact.
- The regular `build` job compiles `assemblePlayDebugAndroidTest`, so instrumentation code cannot
  rot even when cloud execution is skipped.

## Runtime behaviors requiring device coverage

- Image, text/CSV/Markdown, DOCX/XLSX/PPTX and optional Office-engine handling through existing
  loaders; `ACTION_SEND`/`ACTION_SEND_MULTIPLE` grant continuity; Share, Save and Open with.
- Fixed chrome under pinch/pan, two-finger gesture feel, drag-to-close/open coexistence, aspect
  ratio, pan boundaries and cross-window blur on real manufacturers.
- Large-file cleanup beyond the synthetic fixtures, and optional Office-engine availability.

The Phase 2 instrumentation suite covers `file://`/`content://`, non-seekable providers, password
failure, activity recreation, memory pressure, Back and Open. It requires a device/emulator; the
cloud workflow runs it only when the optional GCP secrets exist and otherwise skips cleanly. No
local APK or device build was run here. JVM, lint, debug, instrumentation-compile and release-guard
outcomes are recorded in `docs/project-comparison/PHASE_2_IMPLEMENTATION_REPORT.md`. A skipped cloud
run is never counted as a pass, and no claim of visual verification is made.
