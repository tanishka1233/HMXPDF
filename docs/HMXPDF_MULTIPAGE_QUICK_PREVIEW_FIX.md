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
- the list is clipped to the card and padded below the fixed header and above the floating pill;
- a page whose bitmap is not ready shows its white paper placeholder until the render lands.

The header and floating action remain siblings composed after the content layer, so document pixels
never paint over them. Vertical list scrolling stays enabled at every zoom level: a one-finger
vertical drag scrolls, a one-finger horizontal drag pans the enlarged plane, and a two-finger drag
pans both axes while pinching. Pinch, double-tap and pan still use the existing `PageTransform`.

### Height

`CARD_HEIGHT_FRACTION` is **0.90**. The card uses `fillMaxHeight(0.90f)` inside a container that
already applies `statusBarsPadding()`, `navigationBarsPadding()` and 12 dp margins, so the fraction
is measured against the *usable* area rather than the raw display. That is comfortably above the
required 80 %. The former `CARD_MAX_HEIGHT_DP = 720 dp` cap stays removed: it silently reduced the
card to roughly 72 % on a common 800 dp-tall phone and to ~60 % on taller/tablet windows, which is
what made the preview look much smaller than the reference. The existing 320 dp minimum is kept only
so a very small window still has room for the header and a usable page area.

No fixed pixel height is used. The same 90 % rule therefore produces a proportionally larger card on
every screen size, and the page viewport receives the card height minus the fixed header and the
bottom reserve for the floating Open pill.

### Zoom in and zoom out

A single existing `PageTransform` now models the whole 0.35×–6× range across PDF, Office (DOCX/PPTX/
ODT/RTF…), images and the paged document list. No second gesture system or zoom UI was added.

- `MIN_SCALE = 0.35`, `MAX_SCALE = 6`, double-tap target `2.5`. At 0.35 roughly three to four A4
  pages fit in a phone-height viewport, matching the zoomed-out reference screenshot.
- **Zoom in (scale > 1):** the full-width page list keeps its layout and the clipped plane is
  enlarged with `graphicsLayer` (`scaleX/scaleY`, `translationX/translationY`). The focal point stays
  under the fingers. Vertical list scrolling is *not* disabled: one-finger vertical drags scroll,
  one-finger horizontal drags pan, and two-finger drags pan both axes.
- **Sharper zoomed text:** once the pinch settles for 300 ms, visible pages are re-rendered at
  `1×–2.5×` the base raster (`PreviewLayout.renderScale`) instead of staying at the fit-width bitmap.
  That is what makes tables, timetables and small text readable when enlarged. Requests are
  debounced and coalesced, so a pinch does not rerender every frame. `PreviewPaging.MAX_PAGE_PIXELS`
  still caps each bitmap at 6 MiB.
- **Zoom out (scale < 1):** `PreviewLayout.pageWidthFraction(scale)` shrinks the *laid-out* page
  width (`fillMaxWidth(fraction)`), so page height shrinks with the same aspect ratio and the
  `LazyColumn` genuinely composes more pages into the viewport. The bitmap is not stretched or
  downsampled: the same raster is simply drawn at a smaller scale. Page gaps shrink by the same
  fraction so the document keeps its visual rhythm.
- **At fit (scale = 1):** pages are full width and centred, and a portrait page now fits completely
  inside the taller card while a landscape page uses the full width with its complete height visible.
- Offsets are cleared whenever the scale reaches fit or below, so crossing 1.0 in either direction
  recentres cleanly instead of leaving a stale pan. Panning while zoomed out is ignored; the list
  performs the scrolling.
- Pinch uses the existing `previewTransformGestures`; the multi-touch detector runs on the initial
  pointer pass so a pinch is not stolen halfway by the list.
- The displayed scale is real, not a panel resize. Zoom-out changes layout scale; zoom-in changes
  display scale and then raises the visible-page raster so detail is real rather than a stretched
  thumbnail.

### Floating Open action

The full-width footer band was removed. The single Open action is now a compact blue capsule:

- centred horizontally, 48 dp high, minimum 132 dp wide, fully rounded (`CircleShape`);
- floating `18 dp` above the card's bottom edge with a subtle 12 dp shadow;
- the existing `Icons.Rounded.OpenInNew` icon and `quick_preview_open` label;
- composed in the fixed chrome layer, so it never scrolls with the document;
- the list reserves `84 dp` at the bottom so the last page can scroll clear of it, while the page
  remains visible behind and around the pill at every other scroll position;
- its click still calls the existing `onOpen`, which runs the existing open animation and launches
  the full document viewer.

## Format behaviour

| Input | Behaviour |
| --- | --- |
| PDF | All pages in order, scrollable, lazily rendered, zoom in/out/pan preserved. |
| DOCX / XLSX / PPTX / ODT / RTF (Office) | Converted to PDF as before, then the same multi-page scrollable and zoomable pipeline; the XLSX conversion/rendering model is unchanged. |
| Images | Unchanged single decoded bitmap, fitted and zoomable in and out through the same transform. |
| TXT / CSV / Markdown | Unchanged bounded text view. |
| Unsupported / encrypted / oversized | Unchanged `Problem` states with the same messages. |

No format, button, menu, colour or typography was added or removed.

## Memory behaviour

- One page raster per visible page plus one neighbour each side; older pages are evicted.
- Page rasters are capped at 6 MiB; first-page thumbnails still use the existing phone-sized
  `thumbnailWidth` bound.
- Zoomed rendering is debounced (300 ms), capped at 2.5× the base width, and reuses the cache: a
  page already rendered at least as wide as the request is not rendered again. The zoom target is
  clamped with the same `MAX_PAGE_PIXELS` rule *before* the cache comparison, so a zoom above the
  cap cannot queue the same render forever.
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
- 90 % height (above the required 80 %), positive page viewport after the header and bottom reserve,
  and the floating pill staying below the header and inside the card;
- 90 % height follows 560–1200 dp usable heights with no fixed cap, and a tablet-height card is
  taller than the removed 720 dp maximum;
- zoomed-out pages use a smaller width fraction, halving a portrait page height at 50 %, while
  zoom-in keeps the full-width plane;
- the zoomed raster multiplier is 1× at/below fit and clamps to 2.5× for larger scales.

`PreviewContractTest` now asserts the new intentional zoom-out contract instead of the old
clamp-at-fit behaviour: 0.35× minimum, centred offsets at/below fit, ignored pan while zoomed out,
no jump when zooming back in, returning to fit clearing offsets, and double-tap from zoomed out
restoring the fitted page. Existing focal-pinch, bound, double-tap, chrome, failure and format tests
are unchanged. The Android build, lint, unit-test, Debug and Release CI jobs remain the
compile/runtime gate; no test was removed.

## CI

Implementation validated by:
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47498769750> (commit `cf65c39`, 90 % height, sharper zoom, floating Open pill)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47488957478> (commit `50aa457`, height + zoom-out change)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822> (earlier multi-page work, commit `0a9990c`)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47461972897> (earlier multi-page work, commit `853867e`)

All jobs passed in run `47498769750` (`release-guard`, `release`, `build`), with the unit tests,
lint and signed release artifacts built from the final source:

- `build` — `testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test` (`BUILD SUCCESSFUL`;
  the preview contract/paging tests include the new height and zoom-out cases), `lintPlayDebug`
  (`BUILD SUCCESSFUL`, 29 warnings/3 hints remaining, baseline-filtered), and
  `assemblePlayDebug` (`BUILD SUCCESSFUL`).
- `release` — signed `assemblePlayRelease` + `bundlePlayRelease` (`BUILD SUCCESSFUL`), with every
  APK/AAB signature verified against the release keystore and both artifacts uploaded.
- `release-guard` — release tasks still reject missing signing.

Artifacts from run `47498769750`:

- Debug APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47498769750/artifacts/15924053076>
- Release APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47498769750/artifacts/15924465236>
- Release AAB: <https://github.com/tanishka1233/HMXPDF/actions/runs/47498769750/artifacts/15923783405>

Earlier height/zoom-out artifacts are in run `47488957478`: Debug `15919722709`, Release APK
`15920072075`, Release AAB `15920002241`. Earlier multi-page artifacts are in run `47471011822`:
Debug `15912455727`, Release APK `15912157705`, Release AAB `15912465420`.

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
  available, so height/scroll/pinch behaviour on hardware is covered by compile, lint and JVM tests
  rather than manual screenshots.
- Local Gradle/APK builds are deliberately not run on this constrained device; GitHub Actions is the
  only build gate and installs the real SDK.
- The release base did not contain Quick Preview, so the previously reviewed preview commits were
  cherry-picked onto this branch before the multipage work.
- Zoom-out re-lays out the `LazyColumn` as the scale changes, which is what makes multiple pages fit.
  Compose keeps only the visible pages composed, so this stays cheap, but a pinch that starts while
  scrolled deep into a long document can shift the scroll anchor by a fraction of one page. Reading
  at 100 % and scrolling work exactly as before.
- Pinch/pan at 0.35×–6×, the 90 % height and the floating pill were validated by JVM maths tests and
  the Android build/lint gates, not by on-device screenshots.
- Zoomed page rasters top out at 2.5× the base width (and the existing 6 MiB cap). Above that the
  display keeps enlarging for inspection, but text cannot gain more source pixels than the cap.
- The floating pill is fixed chrome; it intentionally overlays the page near the bottom, with an
  84 dp list reserve so the last page can scroll above it.

