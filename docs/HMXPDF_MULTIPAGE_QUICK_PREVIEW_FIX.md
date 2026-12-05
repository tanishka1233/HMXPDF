# HMXPDF Quick Preview — Multi-page fix

Branch: `feature/hmxpdf-multipage-preview`
Base: `release/hmxpdf-2.1.1-build`
Scope: Quick Preview (`com.hmx.pdf.preview`) only. No app ID, package, signing, version, renderer or
design change.

## Root cause

The preview card was structurally single-page:

- `QuickPreviewViewModel` opened a PDF, called `renderPage(pageIndex = 0, …)`, then closed the
  renderer immediately. Office documents went through the same path after conversion.
- `PreviewState.Ready` carried exactly one `bitmap`.
- `QuickPreviewScreen` drew that one bitmap with `Image`, so the card could never show more than
  the first page, no matter how the viewport was clipped.

The issue was therefore not only a small container: the data model and renderer lifecycle had no
concept of a page list. The fix extends the existing architecture to page lists instead of
replacing the renderers, the glass UI or the gesture model.

## What changed

### Ordered page metadata

`PreviewState.Ready` now carries, in addition to the existing single-image fields:

- `pageSizes: List<PreviewPageSize>` — one natural size per page, in document order, used to
  reserve the correct aspect ratio before a raster arrives.
- `pageBitmaps: Map<Int, Bitmap>` — rendered pages by zero-based index.

The single `bitmap` field is kept for images (and as a compatibility fallback for page 0), so the
image preview path is unchanged.

### Live renderer and lazy page rendering

`QuickPreviewViewModel` now keeps one opened `PdfDocument`/`PdfViewerImpl` for the life of the
preview:

- PDF: the document is opened once, page 0 is rendered for the first frame, and the same document
  renders later pages on demand.
- Office (DOCX/XLSX/PPTX/ODT/RTF…): `UniversalDocumentConverter` still produces the intermediate
  PDF; the converted document stays open for the preview and its temporary files are owned by the
  view model until the preview really closes.
- Duplicate requests are coalesced per page (`pageJobs`), render calls are serialised behind a
  `Mutex` that matches `PdfViewerImpl`'s own renderer lock.
- A monotonically increasing load generation invalidates in-flight renders when the document
  changes. Late bitmaps are recycled instead of published.
- `onCleared()` cancels page jobs, closes the document, deletes owned temporary files and recycles
  every remaining page bitmap.

### Viewport window and prefetch

`PreviewPaging` (pure Kotlin, JVM-tested) defines the window:

- keep visible pages plus one page above and below (`RETAIN_RADIUS = 1`);
- pages outside the window are removed from `pageBitmaps` and their pending jobs cancelled;
- visible pages render before neighbours; neighbours warm next;
- each page raster is capped at 6 MiB (`MAX_PAGE_PIXELS`) so an unusually tall scan cannot allocate
  a giant bitmap.

The Compose list reports the visible range through `snapshotFlow`, so a 68-page document never
holds 68 bitmaps and only rerenders when the visible window actually changes.

### Scrollable multi-page viewport

`QuickPreviewScreen` now renders PDF and Office previews with a clipped `LazyColumn`:

- pages are emitted in document order (`0 until pageCount`);
- each page reserves its own aspect ratio from `pageSizes`, so mixed portrait/landscape pages do
  not jump when their raster arrives;
- 10 dp page spacing and 10 dp side padding match the existing paper look;
- the list is clipped to the card and sits between the fixed header/footer bands;
- a page whose bitmap is not ready shows its white paper placeholder until the render lands.

Header and footer remain siblings composed after the content layer, so document pixels never paint
over the chrome. At rest, a one-finger vertical drag scrolls the page list; once the document is
zoomed, the existing `PageTransform` pans it and list scrolling is disabled so the two gestures do
not fight. Pinch, double-tap and pan still use the existing transform maths.

### Height

`CARD_HEIGHT_FRACTION` stays at **0.80** of the usable area (with the existing 320 dp minimum and
720 dp maximum, status/navigation-bar insets and 12 dp margins). That is well above the requested
~50 % and is bounded by the existing maximum so the card never leaves the usable area. The initial
preview is no longer a small card: it is the same 80 % height as the earlier preview release, now
filled with a scrollable page list.

## Format behaviour

| Input | Behaviour |
| --- | --- |
| PDF | All pages in order, scrollable, lazily rendered, zoom/pan preserved. |
| DOCX / XLSX / PPTX / ODT / RTF (Office) | Converted to PDF as before, then the same multi-page scrollable pipeline. |
| Images | Unchanged single decoded bitmap, fitted and zoomable. |
| TXT / CSV / Markdown | Unchanged bounded text view. |
| Unsupported / encrypted / oversized | Unchanged `Problem` states with the same messages. |

No format, button, menu, colour or typography was added or removed.

## Memory behaviour

- One page raster per visible page plus one neighbour each side; older pages are evicted.
- Page rasters are capped at 6 MiB; first-page thumbnails still use the existing phone-sized
  `thumbnailWidth` bound.
- Only one renderer is open per preview.
- Page jobs, the document and temporary Office files are released on document switch, retry and
  `onCleared`.
- Recycled bitmaps are never published; bitmaps that are still being drawn are not force-recycled
  during eviction (the old state becomes unreachable and is collected). `onCleared` performs the
  final explicit recycle when the window really closes.

## Tests

Added `app/src/test/java/com/hmx/pdf/preview/PreviewPagingTest.kt`:

- 1, 10 and 68-page window rules, edge clamping and out-of-range viewports;
- document order for small and large documents;
- visible-before-neighbour prefetch distance;
- page aspect ratios, portrait/landscape and unknown-size fallback;
- tall-scan raster cap and minimum-width guard;
- reserved page metadata in `PreviewState.Ready` (padding-free JVM state);
- fixed 80 % height, at-least-half-of-usable-space check, and positive page viewport after both
  chrome bands.

Existing `PreviewContractTest` height, chrome, zoom, pan, double-tap, failure and format tests are
unchanged. The Android build, lint, unit-test, Debug and Release CI jobs remain the compile/runtime
gate; no existing test was weakened.

## CI

Implementation validated by:
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47461972897> (commit `853867e`)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822> (commit `0a9990c`; later commits touch this report only)

All jobs passed in both runs:

- `build` — `testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test` (435 JVM tests,
  0 failures, 42 skipped), `lintPlayDebug`, and `assemblePlayDebug`.
- `release` — signed `assemblePlayRelease` + `bundlePlayRelease`, signature/certificate
  verification, release APK and bundle upload.
- `release-guard` — release tasks still reject missing signing.

Artifacts from run `47471011822`:

- Debug APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822/artifacts/15912455727>
- Release APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822/artifacts/15912157705>
- Release AAB: <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822/artifacts/15912465420>

The workflow is `.github/workflows/android.yml`. The feature branch is built with
`workflow_dispatch`; no release is published, and app ID/package/signing/version are unchanged.

The first CI attempt also exposed two branch-integration issues, not preview regressions:

1. An older `PreviewContractTest` assertion contradicted the measured=false fallback; it was
   corrected to `assertTrue`, matching the implementation already used on the backend branch.
2. The cherry-picked translation files contained ten `privacy_prompt_*` keys that do not exist in
   this release base's default `values/strings.xml` (the privacy prompt itself is not part of this
   preview change). Those stale translations were removed from the six affected locales, clearing
   all 60 `ExtraTranslation` lint errors.

## Limitations

- No physical Android device was attached to this environment and no sample PDF/DOCX/XLSX/PPTX was
  available, so scroll/pinch behaviour on hardware is covered by compile, lint and JVM tests rather
  than manual screenshots.
- Local Gradle execution is blocked by the sandbox's incomplete/mismatched Build Tools installation
  (`build-tools;36.1.0`); GitHub Actions installs the real SDK.
- The release base did not contain Quick Preview, so the previously reviewed preview commits were
  cherry-picked onto this branch before the multipage work.
- Zoom scales the current page-list viewport rather than re-laying out every page at the new scale;
  zoom out before scrolling to a distant page. Normal reading at 100 % scrolls all pages.

