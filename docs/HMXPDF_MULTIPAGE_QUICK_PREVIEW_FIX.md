# HMXPDF Quick Preview — Multi-page fix

Branch: `feature/hmxpdf-multipage-preview`
Base: `release/hmxpdf-2.1.1-build`
Scope: Quick Preview (`com.hmx.pdf.preview`) plus its bridge into the existing Recent Files list. No
app ID, package, signing, version or renderer change; the Liquid Glass pass and 2D-pan fix are
visual/gesture refinements on top of the existing multi-page preview. History reuses the existing
`RecentFilesManager` and `LocalDocumentMirror`; no new history storage or UI was added.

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
never paint over them. At fit scale the `LazyColumn` owns vertical scrolling exactly as before. Once
zoomed in, the gesture layer takes over both axes (see *Full 2D panning* below): the vertical part
drives the list first and pans the transform with the remainder, while the horizontal part pans
freely. Pinch, double-tap and pan still use the existing `PageTransform`.

### Width

`CARD_WIDTH_FRACTION` is **0.96** (was 0.94), and the outer horizontal margin is now
`CARD_SIDE_MARGIN_DP = 10 dp` (was 12 dp). The card therefore gains roughly 3–4 % width on a phone
while keeping equal left/right margins, the 30 dp corners and the existing internal 10 dp page
padding. `CARD_MAX_WIDTH_DP` moved from 640 dp to 680 dp so wide/tablet windows do not look cramped,
but the card still stops well short of edge-to-edge. Height stays exactly **0.90** of the usable
area and no horizontal overflow is introduced: the fraction is applied inside the inset/padded
container and clamped by the maximum width.

### Height

`CARD_HEIGHT_FRACTION` is **0.90**. The card uses `fillMaxHeight(0.90f)` inside a container that
already applies `statusBarsPadding()`, `navigationBarsPadding()`, 12 dp vertical margins and the
10 dp `CARD_SIDE_MARGIN_DP` horizontal margins, so the fraction is measured against the *usable*
area rather than the raw display. That is comfortably above the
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
  under the fingers. One-finger drags pan both axes: the vertical component scrolls the page list
  when it has room and pans the transform with any remainder, so a single short page can reach its
  top and bottom edges. Two-finger drags pan both axes while pinching.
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

The full-width footer band was removed. The single Open action remains a compact capsule with the
same position, size, label, icon, click path and bottom reserve, but it is now a liquid-glass
control rather than a flat blue fill:

- centred horizontally, 48 dp high, minimum 132 dp wide, fully rounded (`CircleShape`);
- floating `18 dp` above the card's bottom edge with an 18 dp / 16 %-alpha glass shadow;
- the glass samples the preview's own page layer, so the translucent accent tint (42 % over a light
  page, 30 % over a dark one) shifts with whatever is behind it;
- ink is adaptive (`PreviewGlassState.ink`): dark over a light page, white over a dark one, keeping
  the label and icon readable through the wash;
- the shared specular highlight, fine rim and refraction come from `PreviewGlass.kt`;
- composed in the fixed chrome layer, so it never scrolls with the document;
- its click still calls the existing `onOpen`, which runs the existing open animation and launches
  the full document viewer.

### Liquid Glass system

The preview already had a real backdrop implementation (`PreviewGlass.kt` + the vendored
`backdrop` module). This pass makes it consistent across every surface instead of only the header
and round buttons:

- **Main card:** a layered paper surface (`0.86–0.90` alpha in light, `0.88–0.92` in dark) over the
  dimmed app, a single 1 dp white rim, a 24 dp soft shadow, continuous 30 dp corners, and a layered
  page surface inside. Document bitmaps stay fully opaque; only the card's paper margin is
  translucent.
- **Header:** the same `previewGlass` backdrop blur/refraction as before, with the bottom stroke
  suppressed so it transitions into the page without a separator. Filename/meta continue to use the
  adaptive dark/white ink.
- **Three-dot and close buttons:** the existing circular `previewGlassCircle` surfaces, now with a
  subtle 14 dp shadow so they read as floating controls. Size, icon and click actions are unchanged.
- **Menu:** unchanged glass panel; it already uses the same stack with a heavier frost.
- **Pages:** the rendered bitmap is untouched; only a 1 dp 6 %-alpha hairline separates the white
  page from the card surface, so no page pixels are tinted or blurred.
- **Consistency:** all surfaces share `GlassSettings.style`, the same wash/tint rules, the same
  highlight, one rim thickness and the same adaptive ink. No new colours, gradients, toolbars or
  controls were introduced.

### Android blur compatibility and fallback

The glass is real, but it samples the preview's **own** layer (`rememberLayerBackdrop` over the page),
not the screen behind the window. That means no `SYSTEM_ALERT_WINDOW`, no screen capture, no
services and no new permissions. The vendored `backdrop` module applies `RenderEffect` blur only on
Android 12+ (API 31) and the AGSL lens only on Android 13+ (API 33); on older versions those passes
are skipped by the library. The fallback is intentionally still glass: translucent layered wash,
dynamic ink/tint, specular highlight, fine edge, refraction-free depth and shadow remain, so the
interface looks coherent without advanced blur. Because the backdrop is the page layer already
being drawn, there is no continuous bitmap capture or repeated screenshot work; the adaptive tint is
a single tiny luminance sample when the page changes.

### Black header line — cause and fix

The line was not an image artifact; it had two real sources at the header/document boundary:

1. `Header` ended with an explicit `Box(Modifier.fillMaxWidth().height(1.dp)
   .background(glass.inkFaint.copy(alpha = 0.65f)))`. `inkFaint` is dark ink over a light page, so
   this drew a near-black 1 dp rule.
2. `previewGlass` strokes the whole shape outline with `glass.edge`. The header uses a
   top-rounded shape, so that stroke also ran along the header's bottom edge, producing a second dark
   hairline where the glass met the page.

The fix removes the explicit `Box` entirely and adds `bottomEdge = false` to `previewGlass`, which
clips the bottom 1 dp of the outline stroke while keeping the top and side glass rim. Nothing is
covered by another surface, and no border/divider was added to replace it.

### Full 2D panning

Root cause: the one-finger branch of `previewTransformGestures` forwarded only `pan.x` and left
`pan.y` to the `LazyColumn`. That was acceptable for a long multi-page list, but a single-page
document with no scroll range received no vertical movement at all, and a zoomed page could not be
inspected top-to-bottom.

The corrected model keeps one gesture system and extends `PageTransform`:

- At fit scale the detector does not consume anything; the `LazyColumn` scrolls normally.
- Zoomed in, `userScrollEnabled = false` and the detector owns one-finger drags. Horizontal delta is
  a transform pan. Vertical delta is first dispatched to the list in layout pixels
  (`-dy / scale`). A one-page document then receives whatever the list could not consume as a true
  vertical pan; a multi-page document stops at its list boundary instead of panning into blank
  space. Both components are combined into one transform update, so diagonal drags cannot overwrite
  themselves. This gives true 2D panning on single pages and still traverses long PDFs.
- Multi-touch keeps the existing focal-point pinch and pans on both axes; no second gesture system
  was added.
- Bounds remain `PageTransform.bounded`: X is limited by `(pageWidth × scale − viewportWidth) / 2`,
  Y by `(pageHeight × scale − viewportHeight) / 2`. `pageWidth` is the real inner page width. For a
  one-page document the page is centred in the list and `pageHeight` is that page's own laid-out
  height, so all four edges are reachable without extra blank space. Multi-page documents use the
  card height for the transform plane and rely on list scrolling for document length.
- At/below fit, offsets are reset to zero, so the page recentres and normal scrolling resumes.

### Recent Files integration

Root cause: Quick Preview rendered the document but never wrote it to Recents. A preview opened
from WhatsApp/Gmail/a file manager was therefore invisible in HMXPDF's Home list; only tapping Open
and reaching the full viewer created a history row.

The bridge reuses the existing storage and opening architecture rather than adding a second history:

- `QuickPreviewViewModel.publishReady` now calls `QuickPreviewRecents.record` exactly when a page is
  actually on screen (PDF/Office) or the image/text has decoded. A `Problem` state does not record.
- `QuickPreviewRecents` maps the preview to the existing `RecentFile` model and calls
  `RecentFilesManager.addRecent` — the same SharedPreferences-backed list Home already renders, with
  its existing sort, pin, trim and thumbnail/icon behaviour. There is no new screen, tab or button.
- The entry stores the original URI as the stable identity, the resolved display name, the MIME type,
  the last-opened timestamp, page count (for paged documents) and size. The write happens on an
  application-scoped dispatcher so closing the card or tapping Open cannot cancel it.
- Duplicates are the existing URI dedupe: reopening the same document replaces the row, updates its
  timestamp and keeps its pin, reading position and known MIME type. The merge rule was extracted to
  the pure `mergeRecentList` so it is JVM-tested.
- A display name without a suffix ("annual report") gets one derived from the resolved MIME type, so
  Recents routes it back to the same viewer. `navigateToDocument` also consults the stored MIME type,
  which covers providers whose `DISPLAY_NAME` has no extension.

Unable access is handled with the same two-layer strategy as a direct open:

1. The view model calls `takePersistableUriPermission` on `content://` before loading, while the
   caller's temporary grant is guaranteed to be alive. This is the only durable grant available for
   senders that attached `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`.
2. For senders that did not, `QuickPreviewRecents` refreshes `LocalDocumentMirror`'s private copy in
   app storage, keyed by the original URI. `PdfViewerViewModel`/the editors already call
   `LocalDocumentMirror.resolve` when opening, so a later Recents tap reads the copy after the
   original grant expires. Originals are never modified or overwritten, and the copy respects the
   existing "Keep local copies for reopening" setting.

Reopening from Home uses the existing `navigateToDocument` route and `LocalDocumentMirror.resolve`
unchanged; expired or deleted sources still fall into the existing "couldn't open" recovery path.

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

- One page raster per visible page plus one neighbour each side; older pages are evicted by the
  viewport window.
- `PreviewPaging` also enforces an explicit, viewer-independent cache ceiling:
  `MAX_CACHED_PAGES = 6` and `MAX_CACHE_BYTES = 48 MiB` (ARGB_8888). Visible pages are never
  evicted; the nearest neighbours are kept until the page/byte budget is met and the farthest are
  dropped first. A single page render is still capped at 6 MiB of pixels; first-page thumbnails use
  the existing phone-sized `thumbnailWidth` bound.
- `QuickPreviewActivity.onTrimMemory` forwards process memory pressure to
  `QuickPreviewViewModel.onTrimMemory`. The last visible window is always kept (or page 0 before the
  first viewport), and every other page is dropped with its in-flight job cancelled. Visible pages
  are never dropped: their layout does not change, so the composition would not request them again
  and the card would stay blank. Dropped bitmaps become collectable; they are not recycled while a
  frame may still be drawing them.
- Zoomed rendering is debounced (300 ms), capped at 2.5× the base width, and reuses the cache: a
  page already rendered at least as wide as the request is not rendered again. The zoom target is
  clamped with the same `MAX_PAGE_PIXELS` rule *before* the cache comparison, so a zoom above the
  cap cannot queue the same render forever.
- Only one renderer is open per preview. PDF/Office session teardown (renderer close plus temp-file
  deletion) runs on a background cleanup scope, so a native render cannot block the main thread
  during a document switch, retry or `onCleared`.
- Page jobs, the document and temporary Office files are released on document switch, retry and
  `onCleared`. A render result is published only when its load generation, document URI and
  retained-page membership are still current; stale results are recycled instead of re-adding an
  evicted page.
- A page render cancelled by a trim or viewport change recycles a bitmap it had already produced,
  and job bookkeeping is identity-checked so an older job cannot remove a newer job's entry.
- Image and text loads now check the load generation before publishing, so a slow decode cannot
  overwrite a newer preview or record the wrong Recents entry.
- Recycled bitmaps are never published; bitmaps that are still being drawn are not force-recycled
  during viewport or memory-pressure eviction (the old state becomes unreachable and is collected).
  `onCleared` performs the final explicit recycle when the window really closes.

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
- the zoomed raster multiplier is 1× at/below fit and clamps to 2.5× for larger scales;
- the card width is 0.96, strictly wider than 0.94 but never edge-to-edge, with a positive side
  margin and a bounded maximum width;
- one-finger pan updates both `offsetX` and `offsetY`, can reach all four edges, and portrait and
  landscape pages both have real vertical pan range when enlarged.

Added `app/src/test/java/com/hmx/pdf/preview/PreviewMemoryPolicyTest.kt`:

- the explicit page limit keeps visible pages and evicts farthest pages first;
- nearest neighbours win over distant ones;
- the byte budget evicts in the same order and visible pages are never evicted even when they are
  over budget;
- empty and out-of-range caches are handled without crashing;
- the memory-pressure keep set contains the visible window, or page 0 before a viewport exists;
- the cache constants are explicit and smaller than a 68-page document.

Added `app/src/androidTest/java/com/hmx/pdf/QuickPreviewInstrumentationTest.kt` (on-device/cloud):

- `file://` PDF loads, shows page 0, and still survives `ActivityScenario.recreate()`;
- a `content://` URI supplied by the app's FileProvider loads;
- the debug-only `NonSeekablePdfProvider` pipe exercises the bounded private-copy fallback;
- a password-protected PDF reports `PreviewFailureKind.PASSWORD`;
- `onViewportChanged` renders page 1, then `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)` drops it while
  keeping visible page 0;
- Back finishes the preview, and the Open button hands off to `DocumentActivity`.
- The instrumentation APK is compiled by the regular `build` job; the cloud
  `Cloud device tests` job still skips cleanly (and reports "not a test pass") when the optional
  GCP secrets are not configured, so a skipped cloud run is never presented as a pass.

`PreviewContractTest` now asserts the new intentional zoom-out contract instead of the old
clamp-at-fit behaviour: 0.35× minimum, centred offsets at/below fit, ignored pan while zoomed out,
no jump when zooming back in, returning to fit clearing offsets, and double-tap from zoomed out
restoring the fitted page. Existing focal-pinch, bound, double-tap, chrome, failure and format tests
are unchanged. The Android build, lint, unit-test, Debug and Release CI jobs remain the
compile/runtime gate; no test was removed.

Added `PreviewRecentsTest` and `RecentFilesMergeTest`:

- a successful PDF preview maps to the existing `RecentFile` (URI, name, timestamp, page count,
  size, MIME);
- extensionless DOCX/XLSX/PPTX/image/text names gain the suffix their resolved MIME type implies,
  while known suffixes (including `.docm`) are kept verbatim and unknown suffixes are completed;
- generic `application/octet-stream` falls back to the name's MIME, and a document with no hint is
  still recorded honestly (`pageCount = -1`, `sizeBytes = -1`);
- reopening the same URI keeps one row, advances its timestamp, and carries pin, reading position
  and the previously known MIME type forward;
- newest-first ordering, the 20-row trim, and pinned entries surviving the trim are covered.

## CI

### Recent Files integration result (run `47518515735`)

- Code commit `6e0f3d2` (`Record Quick Preview documents in Recent Files`).
- `build` — JVM unit tests (including the new `PreviewRecentsTest` and `RecentFilesMergeTest`),
  Android lint, and the Debug APK all passed.
- `release` — signed release APK and AAB built, then signature-verified against the release key.
- `release-guard` — release tasks still reject missing signing.
- No release was published; app ID/package/signing/version are unchanged.

Artifacts from run `47518515735`:

- Debug APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47518515735/artifacts/15932562140>
- Release APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47518515735/artifacts/15931912936>
- Release AAB: <https://github.com/tanishka1233/HMXPDF/actions/runs/47518515735/artifacts/15931808581>

Run: <https://github.com/tanishka1233/HMXPDF/actions/runs/47518515735> (`build`, `release`,
`release-guard` all successful).

### Regression result (run `47502542836`)

- `build` — all JVM unit tests passed (including the unchanged focal-point, bound, zoom-out and
  multi-page suites plus the new width and 2D-pan cases), Android lint passed, debug APK built.
- `release` — signed release APK and AAB built, then signature-verified against the release key.
- `release-guard` — release tasks still reject missing signing.
- The 90 % height, 0.96 width, page aspect ratios, multi-page ordering/lazy window, zoom ranges and
  pan bounds are covered by JVM maths tests; the header-line removal and glass rendering are
  compile/lint-gated because no device was available.

Implementation validated by:
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47502542836> (commit `1f1dbd1`, Liquid Glass pass + full 2D panning)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47498769750> (commit `cf65c39`, 90 % height, sharper zoom, floating Open pill)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47488957478> (commit `50aa457`, height + zoom-out change)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47471011822> (earlier multi-page work, commit `0a9990c`)
- <https://github.com/tanishka1233/HMXPDF/actions/runs/47461972897> (earlier multi-page work, commit `853867e`)

All jobs passed in run `47502542836` (`build`, `release`, `release-guard`), with the existing
unit tests plus the new width/2D-pan cases, lint and signed release artifacts built from the final
source:

- `build` — `testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test` (`BUILD SUCCESSFUL`;
  the preview contract/paging tests include the new height and zoom-out cases), `lintPlayDebug`
  (`BUILD SUCCESSFUL`, 29 warnings/3 hints remaining, baseline-filtered), and
  `assemblePlayDebug` (`BUILD SUCCESSFUL`).
- `release` — signed `assemblePlayRelease` + `bundlePlayRelease` (`BUILD SUCCESSFUL`), with every
  APK/AAB signature verified against the release keystore and both artifacts uploaded.
- `release-guard` — release tasks still reject missing signing.

Artifacts from run `47502542836`:

- Debug APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47502542836/artifacts/15926100599>
- Release APK: <https://github.com/tanishka1233/HMXPDF/actions/runs/47502542836/artifacts/15926080985>
- Release AAB: <https://github.com/tanishka1233/HMXPDF/actions/runs/47502542836/artifacts/15926080999>

Earlier height/zoom-out artifacts are in run `47498769750`: Debug `15924053076`, Release APK
`15924465236`, Release AAB `15923783405`. Earlier multi-page artifacts are in run `47471011822`:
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
- Persistable-grant persistence and provider behaviour (WhatsApp/Gmail/Downloads), app/device
  restart, and deleted-source recovery need a real device with real provider documents. The JVM
  tests cover the mapping/dedupe rules; the Android build gate covers compilation. The fallback copy
  is the app's existing, already-device-tested `LocalDocumentMirror` path.
- When the caller did not attach a persistable grant *and* the user has turned off "Keep local
  copies for reopening", there is intentionally no hidden second copy; reopening such a Recents row
  after Android revokes the grant follows the existing failure/recovery path. Quick Preview never
  writes outside its own storage or modifies the original.
- Local Gradle/APK builds are deliberately not run on this constrained device; GitHub Actions is the
  only build gate and installs the real SDK.
- The release base did not contain Quick Preview, so the previously reviewed preview commits were
  cherry-picked onto this branch before the multipage work.
- Zoom-out re-lays out the `LazyColumn` as the scale changes, which is what makes multiple pages fit.
  Compose keeps only the visible pages composed, so this stays cheap, but a pinch that starts while
  scrolled deep into a long document can shift the scroll anchor by a fraction of one page. Reading
  at 100 % and scrolling work exactly as before.
- Pinch/pan at 0.35×–6×, the 90 % height, the 0.96 width, the floating pill and the glass surfaces
  were validated by JVM maths tests and the Android build/lint gates, not by on-device screenshots.
- Backdrop blur/refraction is only active on Android 12/13+; older devices get the documented
  translucent fallback. No device was available to photograph either path.
- On a multi-page document, one-finger vertical movement scrolls the page list and stops at the
  document boundary; it does not add a separate vertical transform pan there. That preserves
  long-document traversal and avoids blank space. Single-page documents get the full 2D transform
  pan, and two-finger panning moves both axes directly on every document.
- Zoomed page rasters top out at 2.5× the base width (and the existing 6 MiB cap). Above that the
  display keeps enlarging for inspection, but text cannot gain more source pixels than the cap.
- The floating pill is fixed chrome; it intentionally overlays the page near the bottom, with an
  84 dp list reserve so the last page can scroll above it.

