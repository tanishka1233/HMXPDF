# Phase 2 implementation report — Quick Preview stability and tests

Status: implemented, validated by cloud CI, and merged into the default branch by
fast-forward at `2411583`. Not released.
Date: 2026-12-06

## Scope

Phase 2 covers exactly the two approved items:

| Item | Requirement | Result |
|---|---|---|
| R1 | Preview-specific memory-pressure handling and an explicit page-cache limit | Implemented |
| R5 | Instrumentation tests for Quick Preview file/lifecycle paths | Implemented |

Phase 3 was not part of this work. The release tag and the app version were not
modified.

## Baseline

- Repository: `https://github.com/tanishka1233/HMXPDF.git`
- Default branch: `release/hmxpdf-2.1.1-build`
- Starting commit: `ee48f84d6d95e62320df9cc5971e5ecfc80739ab` (Phase 1 merge)
- Topic branch: `feature/hmxpdf-phase2-preview-stability`
- App version unchanged: 2.1.1 (6); package name, architecture, PDF engine, Quick
  Preview layout and Liquid Glass styling unchanged.

The branch was created from the updated default branch, not from the Phase 1
topic branch.

## R1 — cache ceiling and memory pressure

### Pure policy (`PreviewPaging.kt`)

- `MAX_CACHED_PAGES = 6` and `MAX_CACHE_BYTES = 48 MiB` (ARGB_8888) are explicit,
  viewer-independent ceilings.
- `cacheEvictions(cachedPages, firstVisible, lastVisible, pageCount, allocations,
  maxPages, maxBytes)` returns the pages to release. Visible pages are never
  returned; neighbours are kept closest-first until either limit would be
  exceeded and the farthest are dropped first. The limits are parameters, so the
  policy is deterministic and unit-testable.
- `memoryPressureKeepPages(firstVisible, lastVisible, pageCount)` returns the
  visible window, or page 0 before the first viewport.

### ViewModel (`QuickPreviewViewModel.kt`)

- Tracks the reported viewport and a `retainedPages` set.
- `onViewportChanged` applies the explicit cache ceiling in addition to the
  existing visible-plus-one window.
- `onTrimMemory` keeps the visible window and drops every other page, cancelling
  its in-flight render. Visible pages are deliberately kept: their layout does
  not change, so the composition would not request them again and the card would
  stay blank. Dropped references become collectable; bitmaps are not recycled
  while a frame may still be drawing them.
- `renderPage` refuses to start or publish a page that is no longer retained, so
  a native render that finishes after a trim cannot re-add an evicted page.

### Activity (`QuickPreviewActivity.kt`)

- `onTrimMemory(level)` forwards the process signal to the ViewModel. No UI,
  gesture, colour or layout code changed.

## R5 — instrumentation coverage

`QuickPreviewInstrumentationTest` (debug/cloud) launches the real Activity and
covers:

- a `file://` PDF loads page 0 and survives `ActivityScenario.recreate()`;
- a `content://` URI supplied by the app FileProvider loads;
- the debug-only `NonSeekablePdfProvider` pipe exercises the bounded private-copy
  fallback;
- a password-protected PDF reports `PreviewFailureKind.PASSWORD`;
- a rendered neighbour is dropped by `onTrimMemory(TRIM_MEMORY_RUNNING_LOW)`
  while the visible page survives;
- Back finishes the preview;
- the Open action hands off to `DocumentActivity`.

`NonSeekablePdfProvider` and its manifest entry live in `app/src/debug/`, so they
are never part of a release artifact. The fixture generates its PDF bytes in the
test; no user file is read.

## Render, job and generation safety

This item was required by the Phase 2 scope and is implemented even though it is
not a separate roadmap item:

- Image and text loads now receive the load generation and check it on the main
  thread before publishing. A slow decode can no longer overwrite a newer
  preview or record the wrong Recents entry.
- PDF/Office publish paths check both the generation and the closed flag.
- A page result is published only while its load generation, document URI and
  retained-page membership are current; stale results are recycled.
- A page render cancelled by a trim or viewport change recycles a bitmap it had
  already produced. Job bookkeeping is identity-checked so an older job cannot
  remove a newer job's entry or its pending width.
- PDF/Office session teardown (renderer close plus temporary-file deletion) runs
  on a dedicated cleanup scope, not on the main thread. `closeSession` takes the
  same `renderLock` as page renders, so a native render cannot overlap a close.

## Preserved behaviour

- HMXPDF branding, package name `com.hmx.pdf`, version 2.1.1 (6), architecture,
  features and PDF engine are unchanged.
- Quick Preview layout, Liquid Glass styling and interactions are unchanged.
- No Artefact code was copied.
- No local APK build was run.
- The existing full-viewer cache policy and release pipeline were not changed.

## Tests added

### JVM

`app/src/test/java/com/hmx/pdf/preview/PreviewMemoryPolicyTest.kt`:

- explicit page limit keeps the visible window and evicts farthest pages first;
- nearest neighbours win over distant ones;
- the byte budget evicts in the same order and never evicts visible pages even
  when they exceed the budget;
- empty and out-of-range caches are handled safely;
- the memory-pressure keep set is the visible window, or page 0 before a
  viewport exists;
- the cache constants are explicit and smaller than a 68-page document.

### Instrumentation

`app/src/androidTest/java/com/hmx/pdf/QuickPreviewInstrumentationTest.kt` plus
`app/src/debug/java/com/hmx/pdf/NonSeekablePdfProvider.kt` and
`app/src/debug/AndroidManifest.xml`, as described above.

The regular `build` job now runs `assemblePlayDebugAndroidTest`, so the
instrumentation source set is compiled even when cloud execution is unavailable.

## Validation

CI validated the code tip `7e7b744`. An earlier tip, `2c1780b`, was also green;
the final runs below include the cancelled-render recycle and job-bookkeeping
guard. The merged tip `2411583` then passed run `47613896392` after the final
documentation-only commit.

### Android build run

Run `47613202710` (commit `7e7b744`), dispatched with
`build_signed_release=false`:

- `build` — passed (`7m30s`): Gradle wrapper checksum check,
  `testPlayDebugUnitTest :pdf-core:test :ocr-core:test` (including
  `PreviewMemoryPolicyTest`), `lintPlayDebug`, `assemblePlayDebug`,
  `assemblePlayDebugAndroidTest`, and the debug APK upload.
- `release-guard` — passed (`29s`): release and aggregate tasks still reject
  missing signing.
- `release` — skipped by design because the dispatch did not request a signed
  release artifact.

The earlier implementation run `47612352042` (commit `2c1780b`) passed the same
required jobs (`build` `9m12s`, `release-guard` `39s`). No signed release
artifact was produced and no release was published. The only annotations were
the pre-existing Node.js 20 / action-version deprecation warnings; they did not
fail any job.

### Cloud device workflow

Run `47613206144` (commit `7e7b744`), dispatched with
`confirm_paid_run=false`:

- `Build debug and instrumentation APKs` — passed (`5m41s`). It ran
  `assemblePlayDebug assemblePlayDebugAndroidTest`, found both APKs, verified the
  app package `com.hmx.pdf`, the test package `com.hmx.pdf.test` and
  `versionName='2.1.1'`, and uploaded the artifacts.
- `Resolve cloud configuration` — passed and reported that
  `GCP_WORKLOAD_IDENTITY_PROVIDER`, `GCP_SERVICE_ACCOUNT` and `GCP_PROJECT_ID`
  are not set.
- `Run instrumentation on cloud devices` — skipped. The workflow annotation
  states: "The cloud job will be skipped; this is not a test pass."

No device session started and no on-device test result is claimed. This run
validates the instrumentation APK build and the clean-skip path only.

## Files changed

Preview logic:

- `app/src/main/java/com/hmx/pdf/preview/PreviewPaging.kt`
- `app/src/main/java/com/hmx/pdf/preview/QuickPreviewViewModel.kt`
- `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt`

Tests and fixtures:

- `app/src/test/java/com/hmx/pdf/preview/PreviewMemoryPolicyTest.kt`
- `app/src/androidTest/java/com/hmx/pdf/QuickPreviewInstrumentationTest.kt`
- `app/src/debug/java/com/hmx/pdf/NonSeekablePdfProvider.kt`
- `app/src/debug/AndroidManifest.xml`

Build and CI:

- `app/build.gradle.kts`
- `app/proguard-test-debug.pro`
- `gradle/libs.versions.toml`
- `.github/workflows/android.yml`

Documentation:

- `CHANGELOG.md`
- `docs/HMXPDF_MULTIPAGE_QUICK_PREVIEW_FIX.md`
- `docs/HMXPDF_QUICK_PREVIEW_TEST_REPORT.md`
- `docs/project-comparison/04_QUICK_PREVIEW_COMPARISON.md`
- `docs/project-comparison/09_RECOMMENDED_IMPROVEMENTS.md`
- `docs/project-comparison/10_IMPLEMENTATION_ROADMAP.md`
- `docs/project-comparison/PHASE_2_IMPLEMENTATION_REPORT.md`

## Commits on the topic branch

| Commit | Message |
|---|---|
| `428d48e` | fix(preview): bound page cache and handle memory pressure |
| `f194528` | test(preview): add device coverage and instrumentation build |
| `2c1780b` | docs: update Quick Preview memory and test evidence |
| `526e71f` | fix(preview): recycle cancelled renders and guard job bookkeeping |
| `3e3eb97` | test(preview): keep instrumentation classes and wait robustly |
| `7e7b744` | docs: record Phase 2 validation and update Phase 1 status |

The validated code tip is `7e7b744`. The final documentation-only tip
`2411583` was also validated by run `47613896392` and is the commit merged into
the default branch.

## Merge

The remote default branch was `release/hmxpdf-2.1.1-build` at `ee48f84` when
Phase 2 started. It did not advance during Phase 2, so the integration was a
fast-forward with no conflicts and no unrelated commits rewritten:

- before: `ee48f84d6d95e62320df9cc5971e5ecfc80739ab`
- merged: `2411583435d1a22009335545dcd1835a12a5fd4b`
- default branch after merge: `release/hmxpdf-2.1.1-build` at `2411583`
- Phase 2 validation: run `47613896392` (`build`, `release-guard`)
- Phase 2 tip is an ancestor of the remote default branch.

No force-push, reset or release tag was used.

## Known limitations

1. The instrumentation suite needs a device/emulator. If the optional cloud
   configuration is absent, it is skipped; the report never treats that as a
   pass.
2. Cache limits are code-level constants with parameterised policy functions,
   not a user-facing setting. Adding a setting would change the UI and is out of
   Phase 2 scope.
3. Office preview still depends on conversion and the optional downloaded engine;
   that behaviour is unchanged.
4. Phase 2 is merged. Release tagging and Phase 3 remain separate,
   explicitly approved steps.
