# 04 — Quick Preview Comparison

Quick Preview is the feature where both apps are closest in intent but differ most in
implementation. This document compares the two implementations file by file.

---

## 1. File inventory

### HMXPDF (`app/src/main/java/com/hmx/pdf/preview/`, 3,433 lines)

| File | Lines | Role |
|---|---:|---|
| `QuickPreviewActivity.kt` | 368 | Translucent activity, intent parsing, menu actions, window polish, `onTrimMemory` |
| `QuickPreviewViewModel.kt` | 765 | Load, classify, render, lazy paging, bounded cache, memory, recents |
| `QuickPreviewScreen.kt` | 919 | Card UI, header, gestures, pages, states |
| `PreviewContract.kt` | 248 | Request/state/kind/limits/error taxonomy |
| `PreviewPageTransform.kt` | 218 | 2D pan/zoom transform |
| `PreviewGlass.kt` | 333 | Liquid-glass card visuals |
| `PreviewPaging.kt` | 136 | Visible-page window, explicit cache ceiling, target width |
| `PreviewCleanup.kt` | 106 | Temp/owned-file cleanup |
| `PreviewDownloads.kt` | 122 | Save to Downloads/MediaStore |
| `PreviewFileNames.kt` | 103 | Name sanitization, MIME/extension |
| `PreviewIntentParser.kt` | 106 | VIEW/SEND/SEND_MULTIPLE parsing |
| `PreviewLayout.kt` | 108 | Card sizing |
| `PreviewState.kt` | 51 | State types |
| `QuickPreviewRecents.kt` | 86 | Recent Files bridge |

### Artefact (`android/app/src/main/java/com/chethan616/clearpdf/preview/`, 891 lines)

| File | Lines | Role |
|---|---:|---|
| `QuickPreviewActivity.kt` | 323 | Translucent activity, intent, copy, expand/share/save |
| `QuickPreview.kt` | 568 | Card UI, header, gestures, pages, map/markdown/picture/password/failure |

Artefact keeps the preview to two files and reuses the main viewer's `PageCanvas`, `PageImages`,
`ViewerState`, `GlassLayer`, `GlassMenu`, `Pill`, and its Rust engine. HMXPDF has a larger,
self-contained preview stack.

---

## 2. Window and presentation

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Activity type | `ComponentActivity`, translucent theme | `ComponentActivity`, translucent `Theme.Artefact.Preview` |
| Task | `taskAffinity=""`, `launchMode=standard` | `taskAffinity=""`, joins caller's task |
| Recents | `excludeFromRecents=true` | excluded by preview theme/affinity |
| Card height | Configurable layout (`PreviewLayout`) with Liquid Glass | 84% of screen height |
| Insets | Edge-to-edge, nav-bar contrast disabled on Q–U | Edge-to-edge, transparent system bars |
| Blur | `FLAG_BLUR_BEHIND` + `blurBehindRadius` (API 31+, best effort) | Same, animated with card |
| Dim | In-card scrim; tap to close | 32% light / 50% dark scrim; tap to close |
| Corners | Liquid-glass squircle | Screen-corner-aware 24–48 dp, default 34 dp |
| Drag gestures | Header drag; down closes, up opens | Header drag; >110 dp down closes, >88 dp up opens |

Both explicitly document that they are **not** overlays and require no `SYSTEM_ALERT_WINDOW`.

---

## 3. Intent handling

**HMXPDF** (`PreviewIntentParser` + `QuickPreviewActivity.parseIntent`):
- Accepts `ACTION_VIEW` (`intent.data`) and `ACTION_SEND` / `ACTION_SEND_MULTIPLE`
  (`EXTRA_STREAM`, single or list).
- Normalizes to a `PreviewRequest(uri, mimeType, nameHint, itemCount)`.
- Rejects missing/empty/non-`content`/`file` schemes with `PreviewRejection`.
- Registers a single broad intent filter covering PDF, Word, Excel, PowerPoint, OpenDocument,
  RTF, text, Markdown, and `image/*` for both VIEW and SEND.

**Artefact** (`sourceOf`):
- Accepts `ACTION_VIEW` (`i.data`) and `ACTION_SEND` (`EXTRA_STREAM`).
- Does **not** handle `SEND_MULTIPLE` in the preview activity.
- MIME from `intent.type` or `contentResolver.getType(uri)`.
- Registers VIEW and SEND filters for PDF/Word/Excel/PowerPoint/OpenDocument/RTF/text plus OPML
  and Excalidraw.

**Difference:** HMXPDF handles multi-file SEND explicitly (shows the first stream and reports the
count); Artefact does not. HMXPDF's parser is a separate, unit-testable class
(`PreviewContractTest`, `PreviewPagingTest`, `PreviewRecentsTest`).

---

## 4. Loading and format support

### HMXPDF

`QuickPreviewViewModel.runLoad`:
1. Claims a **persistable** read grant (`takePersistableUriPermission`) when possible.
2. Resolves display name and size from `OpenableColumns`, `openAssetFileDescriptor`, or
   `openFileDescriptor`.
3. Classifies via `PreviewKindResolver`: `PDF`, `IMAGE`, `TEXT`, `OFFICE`, `UNSUPPORTED`.
4. Dispatches:
   - **PDF:** `PdfViewerImpl.open` → first page + all page sizes. On non-seekable providers, copies
     to a bounded temp file and retries once. Password/access failures are final.
   - **IMAGE:** `ImageIo.decode` bounded to 2048 px / 4 MP.
   - **TEXT:** reads at most 256 KB, sniffs binary, decodes text.
   - **OFFICE:** rejects >24 MB; streams a bounded copy if size is unknown; converts via
     `UniversalDocumentConverter` (optional LibreOffice, then built-in), opens the PDF, renders page 0.
   - **UNSUPPORTED:** honest problem card.
5. Publishes `PreviewState.Ready` on the main thread with a generation check for every kind, so a
   slow PDF, image or text load cannot overwrite a newer preview.
6. Records the document into Recent Files (`QuickPreviewRecents.record`).

### Artefact

`QuickPreviewActivity.load`:
1. Copies the file into the viewer's working-copy folder on first use (`files.workingCopy`).
2. Detects by name/MIME:
   - **OPML/Excalidraw** → parse mind map (<8 MB).
   - **Markdown** → strict UTF-8 decode (<8 MB) → `markdownOpen`.
   - **Image** → decode with `inSampleSize` down to ~2048 px, apply EXIF rotation.
   - **Everything else** → Rust engine `open(path, password)`, `PageImages`, `ViewerState`.
3. Password and wrong-password exceptions map to a `Password` state; access loss to a `Failed` state.
4. Shares the same engine document with the full viewer on Expand.

**Difference:** HMXPDF's preview supports Office conversion inside the card and has explicit
size/pixel/text budgets plus a provider fallback copy. Artefact's preview is simpler but supports
Markdown and mind maps natively and reuses the engine's renderer rather than converting to PDF.

---

## 5. Rendering and memory

### HMXPDF multi-page renderer

- Keeps the PDF renderer and document open for the lifetime of the preview.
- `onViewportChanged(firstVisible, lastVisible, targetWidthPx)` computes a keep window
  (`PreviewPaging.keepPages`), evicts stale pages, renders visible pages first, then one neighbour.
- An explicit, viewer-independent cache ceiling (`PreviewPaging.MAX_CACHED_PAGES = 6`,
  `MAX_CACHE_BYTES = 48 MiB` for ARGB_8888) is enforced by `PreviewPaging.cacheEvictions`. Visible
  pages are never evicted; the nearest neighbours are kept until the limit is reached and the
  farthest are dropped first.
- `renderPage` coalesces duplicate/in-flight requests, caps target width, tracks rendered widths,
  serializes renderer access with a `Mutex`, and re-renders if a larger width was requested while
  rendering. A result is published only while its load generation, document and retained-page
  membership are still current; an evicted page cannot come back.
- Generation checks also guard image and text loads, so a slow decode cannot overwrite a newer
  preview or write the wrong Recents entry.
- `QuickPreviewActivity.onTrimMemory` delegates to the ViewModel, which keeps the visible window and
  drops every other page and its in-flight job. Visible pages stay because their layout does not
  change and the composition would not request them again.
- `onCleared` cancels jobs, closes the renderer on a background cleanup scope under the render lock,
  deletes owned temp/converted files, and recycles the final bitmaps.
- Viewport and memory-pressure eviction remove references without force-recycling a bitmap that a
  frame may still be drawing; `onCleared` does the final explicit recycle.

### Artefact renderer

- Reuses the full viewer's `PageImages` + `PageCanvas`, which manage page/tile caching.
- `onTrimMemory` calls `PageImages.trim(emptySet())`.
- The engine document is closed on finish via a `SupervisorJob` cleanup scope.
- The preview does not implement its own page-eviction window; it inherits the viewer's.

**Difference:** HMXPDF's preview has an explicit, testable paging and cache policy designed for very
large documents, plus preview-specific memory-pressure handling; Artefact's preview inherits a
mature viewer cache but has no preview-specific bounds or tests. HMXPDF also caps first-page bitmap
height to avoid multi-hundred-megapixel allocations.

---

## 6. File and URI handling

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Working copy | Temp/cache copy only when needed (non-seekable, Office, share) | Always copies into `files/Documents/<hash>/` |
| Durable access | `takePersistableUriPermission` first; `LocalDocumentMirror` fallback when recording recents | Working copy is durable; recents can reopen it |
| Expand to full viewer | New `DocumentActivity` intent with `ClipData` + read grant; original URI preserved | `MainActivity` VIEW with original URI + `EXTRA_LOCAL_COPY` fallback |
| Share | FileProvider cache copy | FileProvider `share/` copy |
| Save | `MediaStore`/Downloads; legacy permission only ≤ API 28 | Save to Downloads |
| Open with | FileProvider cache copy | FileProvider `share/` copy |

**HMXPDF is more defensive** about grants and providers; **Artefact is simpler** because it always
owns a copy.

---

## 7. Recents integration

- **HMXPDF:** `QuickPreviewRecents.record` snapshots the request and the ready state and hands the
  write to an application-scoped worker, so finishing the preview cannot cancel it. It records the
  same `RecentFile` row a direct open would, with MIME, size, page count, and reading position. A
  URI-based dedupe/timestamp update is used.
- **Artefact:** recents are touched by the viewer/engine when the document is opened; the preview
  itself does not add a separate recents row. Reopening relies on the working copy.

**Difference:** HMXPDF explicitly bridges preview → recents (and has a JVM test for it); Artefact
relies on the shared open path.

---

## 8. Error and password UX

| State | HMXPDF | Artefact |
|---|---|---|
| Loading | Skeleton/loader | `GlassLoader` |
| Password required | Card asks, retry, error taxonomy | Card asks, sad mascot on wrong |
| Access lost | `PreviewFailureKind.ACCESS` message | `msg_file_access_lost` |
| Corrupt | `CORRUPT` message | engine message |
| Too large | `TOO_LARGE` (Office >24 MB) | not a distinct state |
| Unsupported | `UNSUPPORTED` with Open action | generic failed card |
| Failed | Problem card with retry/open/close | `FailedCard` with close |

HMXPDF has a richer typed failure taxonomy (`PreviewErrors.classify`); Artefact has a smaller
set of user-facing messages.

---

## 9. Settings and lifecycle

- Both have a Quick Preview toggle (HMXPDF `AppSettingsManager.getQuickPreviewEnabled`; Artefact
  `app` SharedPreferences `quickPreview`). When off, both forward straight to the full viewer.
- HMXPDF loads `GlassSettings` so the preview matches the app's glass tuning.
- HMXPDF matches the app locale in `attachBaseContext`; Artefact uses its global theme.
- Artefact calls `GlassSettings.load(this)` in `onCreate`.

---

## 10. Testing

HMXPDF has dedicated JVM tests:
- `PreviewContractTest` — request/classification/limits.
- `PreviewPagingTest` — visible-page window and target widths.
- `PreviewMemoryPolicyTest` — explicit cache page/byte ceiling and memory-pressure keep set.
- `PreviewRecentsTest` — recents bridge.

It also has `QuickPreviewInstrumentationTest` (cloud-device/debug) for real `file://` and
`content://` loads, a non-seekable provider fallback, a password-protected PDF, activity recreation,
memory-pressure eviction, Back, and the Open hand-off. It skips cleanly when the optional
cloud-device configuration is absent.

Artefact has no preview-specific unit tests in `android/app/src/test`; preview behaviour is
covered indirectly by engine and UI tests.

**Difference:** HMXPDF's preview is better covered at both the JVM and device levels.

---

## 11. Strengths and weaknesses

### HMXPDF Quick Preview

Strengths:
- Explicit multi-page lazy rendering with eviction and generation safety.
- Bounded Office/image/text handling and provider fallback copies.
- Typed failure taxonomy and honest unsupported state.
- Recent Files integration with durable-grant + mirror fallback.
- JVM tests for contract, paging, memory policy and recents, plus preview instrumentation tests.
- Explicit preview cache ceiling and preview-specific `onTrimMemory`.
- Handles SEND_MULTIPLE.

Weaknesses:
- More code and more moving parts to maintain.
- Office preview depends on conversion (and optionally a downloaded engine).
- No native Markdown/mind-map rendering.

### Artefact Quick Preview

Strengths:
- Very compact (2 files) and reuses the full viewer/engine.
- Native Markdown, mind map and image preview.
- Clean gesture/animation model and glass integration.
- Always has a durable working copy.

Weaknesses:
- No SEND_MULTIPLE handling.
- No preview-specific memory bounds or tests.
- No Office conversion inside the card (relies on engine's document model).
- Less granular error taxonomy.

## 12. Conclusion

HMXPDF's Quick Preview is **more defensive and better tested**, and is the stronger implementation
for arbitrary third-party providers and large documents. Artefact's is **leaner and more unified**
with its viewer and supports more preview formats natively. A future improvement should keep
HMXPDF's safety properties while adopting Artefact's "reuse the viewer" discipline to reduce
duplication.
