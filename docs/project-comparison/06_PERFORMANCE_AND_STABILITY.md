# 06 — Performance and Stability

This document compares the performance-relevant architecture and stability mechanisms found in
source. No benchmarks were run; runtime numbers are **Unverified**.

---

## 1. Rendering architecture

### HMXPDF

- **PDF rendering:** Android `PdfRenderer` via `PdfViewerImpl`. `PdfRenderer` is not thread-safe
  and allows one open page at a time, so every interaction is serialized through a `ReentrantLock`.
  The viewer exposes `renderPage` and `renderRegion` (region rendering for zoomed-in sharpness).
- **Viewer:** `PdfViewerScreen.kt` (~178 KB) and `PdfContinuousPage.kt` (~75 KB) manage page
  layout, selection, overlays and a render budget (`PdfRenderBudget`, JVM-tested).
- **Quick Preview:** explicit multi-page lazy renderer with a visible-page window, neighbour
  warming, eviction, request coalescing, target-width tracking, and generation checks.
- **Office:** conversion to PDF happens before rendering; converted output is opened with
  `PdfRenderer`. The optional LibreOffice engine runs in a separate `:office` process.

### Artefact

- **Rendering:** Rust `render` crate (hayro) with tile rendering (`render_page(doc, page, scale,
  tile)`), plus a `RendererCache` and `PageImages` cache in the app. The engine exposes
  `release_memory()`.
- **Threading:** `Engine.commands` = single-thread IO; `Engine.renders` = 2 threads;
  `Engine.thumbnails` = 1 thread. Commands are serialized in order.
- **Viewer:** `PageCanvas`/`PageImages` draw pages and tiles; `onTrimMemory` trims images.
- **Quick Preview:** reuses the same `PageCanvas`/`PageImages` as the viewer.

**Comparison:** HMXPDF relies on a platform renderer with a single lock; Artefact has a
purpose-built Rust renderer with explicit tile and thread budgets. Artefact is likely faster and
more parallel on complex documents, but HMXPDF's design is simpler and adequate for many files.

---

## 2. Memory management

| Mechanism | HMXPDF | Artefact |
|---|---|---|
| Page eviction | Preview: visible window + 1 neighbour; viewer: render budget | Viewer/PageImages cache; `trim(emptySet())` on memory pressure |
| Bitmap caps | Preview: 1200 px wide, 2400 px tall; images 2048 px / 4 MP; text 256 KB; Office 24 MB | Preview image sampling to ~2048 px; engine `release_memory` |
| Large file guards | Preview Office size limit; bounded copies; binary text sniff | Preview Markdown/map < 8 MB; engine handles large PDFs |
| Temp cleanup | Owned files deleted on session release; converter output ownership check | Working copies managed by `DocumentFiles` |
| Process isolation | Office engine in `:office` process | Single process; Rust panic isolation not equivalent to a separate process |

**HMXPDF has more explicit, documented byte/pixel budgets in the preview.** Artefact has a
general engine memory-release path and a viewer cache.

---

## 3. Threading and responsiveness

- **HMXPDF:** view models launch on `Dispatchers.IO`; publish state on `Dispatchers.Main`;
  renderer access serialized with a `Mutex`; page jobs tracked per page; cancellation on new load.
- **Artefact:** `Engine` wraps blocking Rust calls in dispatchers; commands limited to 1, renders
  to 2, thumbnails to 1; `MobileSession` is not called on the main thread.

Both keep heavy work off the main thread. HMXPDF's preview has more granular job cancellation per
page; Artefact's engine centralizes ordering.

---

## 4. Stability mechanisms

### HMXPDF

- Typed error taxonomy in preview (`PASSWORD`, `ACCESS`, `CORRUPT`, `TOO_LARGE`, `UNSUPPORTED`,
  `OTHER`).
- Save recovery (`SaveRecovery`, `AutosaveCoordinator`, `EditorCheckpointStore`, `EditorTempFiles`)
  with JVM tests.
- Password/decrypt sessions tracked with sidecars and age checks (`PdfSecurityService`).
- Office engine isolated in `:office`; download verified by size + SHA-256.
- Release signing guard fails artifact builds without a key.
- CI runs JVM tests, lint, debug build, and a `release-guard`.

### Artefact

- On-device crash report file (`CrashReport`) with device/memory context, offered on next launch.
- Engine returns typed `MobileException` (needs/wrong password, access, command) with user messages.
- Rust `unsafe_code = "forbid"`; extensive crate tests.
- Pinned external engine revisions; reproducible builds.
- Separate preview cleanup scope so closing the card cannot cancel document cleanup.

**Artefact has a stronger crash-forensics story** (on-device crash file). **HMXPDF has stronger
save-recovery and preview error typing.**

---

## 5. Large-document behaviour

| Scenario | HMXPDF | Artefact |
|---|---|---|
| Very large PDF | Preview renders only visible pages; viewer render budget; region rendering | Rust renderer with tiles and cache; engine memory release |
| Very tall page | Preview caps first-page bitmap height | Viewer tile system |
| Huge image | Preview downsamples to 2048 px / 4 MP | Preview downsamples to ~2048 px |
| Office > limit | Preview rejects >24 MB; converter bounded | Engine reads document directly |
| Non-seekable provider | Preview copies to temp and retries | Always copies to working folder |

HMXPDF's provider handling is more explicit; Artefact's engine path is more uniform.

---

## 6. Test coverage relevant to stability

| Suite | HMXPDF | Artefact |
|---|---|---|
| Kotlin/JVM unit tests | ~480 `@Test` (`app` 457, `pdf-core` 23) | 87 `@Test` |
| Instrumentation | 1 smoke test | not found in `androidTest` |
| Rust tests | — | ~3,309 `#[test]`/`#[tokio::test]` |
| Preview-specific tests | 3 (contract, paging, recents) | none found |
| DOCX/XLSX logic tests | extensive | via engine |
| Save recovery tests | yes | engine-level |

HMXPDF's Kotlin tests are concentrated on its in-house DOCX/XLSX/preview/save logic. Artefact's
tests are concentrated in the Rust engine.

---

## 7. Build-time and artifact performance

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Build toolchain | JDK 17 + Android SDK | JDK 21 + Android SDK + Rust + cargo-ndk + NDK |
| Build time | lower | substantially higher (Rust release build per ABI) |
| APK size | smaller (no Rust engine; optional Office) | larger (native `libartefact.so`) |
| Startup | Kotlin/Java init | Rust engine init (`MobileSession`) |
| ABI splits | yes | yes |

Artefact's fidelity and speed are bought with build complexity and app size. HMXPDF's lighter
build is a real advantage for contributors and CI minutes.

---

## 8. Risks observed

**HMXPDF**
- Very large UI files increase the chance of regressions and slow review.
- `allowBackup=true` may include metadata; rules should be audited.
- Optional Office engine download adds a network and native-code failure surface.
- `PdfRenderer` single-page lock can bottleneck heavy parallel rendering.

**Artefact**
- Large native library and Rust build raise contribution and CI cost.
- A single huge `AppViewModel.kt` concentrates state and risk.
- Rust panics must be caught at the UniFFI boundary; a panic in a native thread could still be
  fatal if not contained.
- Pinned external engine revisions mean upgrades require coordinated work.

## 9. Recommendations (detail in 09)

1. Add a shared, testable render/memory policy used by both viewer and preview.
2. Add `onTrimMemory` handling to HMXPDF's preview and a page-cache cap independent of the viewer.
3. Keep HMXPDF's typed preview errors and extend them to the full viewer.
4. Add an on-device crash-report file to HMXPDF (no network).
5. Split the largest HMXPDF UI files into smaller composables/view models where safe.
6. Add regression tests for large files, provider quirks, and save recovery.

## 10. Limitations

- No profiling, frame timing, memory measurement, or device testing was performed.
- Conclusions are architectural; real performance depends on document mix and hardware.
