# Changelog

All notable changes to HMXPDF are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Entries reference the commits that introduced each change.

## [Unreleased]

### Added

- **Final integration:** Phase 5, Phase 6, Phase 7, and the Office Engine installer fix are
  integrated into `release/hmxpdf-2.1.1-build` via PRs #2–#5, in dependency order and using normal
  merge commits. Final default tip: `01b81dbe4fdb120fee438cd6943ac80c42833919`. See
  `docs/HMXPDF_FINAL_INTEGRATION_AND_BUILD_REPORT.md` for cloud CI, artifact validation and device
  testing limits.
- **Phase 6 advanced PDF tools** (`feature/hmxpdf-phase6-advanced-pdf`): CMS signature integrity
  and certificate-trust reporting, static accessibility findings with safe metadata repair,
  fail-closed true redaction, and PDF text insertion/editing. A Liquid Glass document inspector
  surfaces signatures, accessibility and redaction; all shipped locales include inspector strings.
  Generated-PDF JVM tests cover the core byte behavior. Cloud Android workflow `48044420118` passed
  tests, lint, debug APK and instrumentation APK compilation at `9c270d1`; the work is now integrated
  by PR #3. Device execution and public release are not claimed. Details and limits:
  `docs/HMXPDF_PHASE6_IMPLEMENTATION_REPORT.md`.
- **Phase 7 pluggable document conversion engines** (`feature/hmxpdf-phase7-pluggable-document-engines`):
  a common conversion request/adapter contract, a static registry, deterministic format/capability/
  availability/priority selection, and explicit success/decline/failure fallback. Existing
  LibreOfficeKit and HMXPDF built-in conversion paths are adapted without replacing their internals;
  the DOCX editor keeps its live-page-writer fallback order. Resolver/Office extension drift is
  corrected for existing variants including ODG. No engine dependency was added. Audit and API:
  `docs/HMXPDF_PHASE7_ENGINE_ARCHITECTURE_AUDIT.md`,
  `docs/DOCUMENT_ENGINE_ARCHITECTURE.md`.
- **Office Engine installer fix** (`bugfix/office-engine-install-memory-diagnostic`):
  replaces the misleading universal heap ceiling with per-ABI budgets verified against both
  pinned XZ archives, streams and bounds tar extraction, reports actionable resource/archive
  errors, and keeps a working engine active until a new install commits. See
  `docs/HMXPDF_OFFICE_ENGINE_INSTALL_FAILURE_REPORT.md`.
- `DocumentOpenRequest` / `DocumentResolver`: one pure-JVM open contract that classifies a
  document from its extension and MIME type and returns one format, viewer route and support
  state for Quick Preview, the full viewer, the converter and Recents.
- JVM `DocumentResolverTest` covering agreeing, conflicting, missing, generic, unknown,
  unsupported and existing document-opening metadata.
- Quick Preview device instrumentation suite: `file://` and FileProvider `content://` loads, a
  non-seekable provider fallback, a password-protected PDF, activity recreation, memory-pressure
  eviction, Back-to-caller and the Open hand-off.
- Debug-only `NonSeekablePdfProvider` fixture; it is not part of any release artifact.
- JVM `PreviewMemoryPolicyTest` for the explicit page/byte cache ceiling and the memory-pressure
  keep set.

### Changed

- Document classification now uses one deterministic policy: a concrete extension wins, MIME
  fills only opaque or unknown names, generic `*/*`/`application/octet-stream` metadata is
  ignored, and contradictions are exposed instead of silently guessed.
- `PreviewKindResolver`, `PreviewIntentParser`, `UniversalDocumentConverter.classifySource`,
  viewer routing, `MainActivity` and Quick Preview all delegate to the shared resolver; the old
  `docKindOf`/`isDocxDocument` helpers remain as compatibility views over it.
- Quick Preview enforces explicit cache limits (`MAX_CACHED_PAGES`, `MAX_CACHE_BYTES`) independently
  of the viewer while always keeping visible pages.
- `QuickPreviewActivity.onTrimMemory` now forwards process memory pressure to the preview cache,
  which keeps the visible window and releases every other page and in-flight render.
- PDF/Office session teardown runs on a background cleanup scope under the render lock, so a slow
  native close no longer blocks the main thread during a document switch, retry or window close.

### Fixed

- A concrete extension and a conflicting MIME type can no longer send one document to different
  viewers: `.jpg`/`.docx`/`.pdf` conflicts now follow the extension everywhere, and known archives
  such as `.zip` are rejected instead of becoming garbage text PDFs.
- A `.docx` handed over with a PDF MIME now opens in the DOCX editor rather than the PDF path.
- Slow image and text loads now honour the load generation and cannot overwrite a newer preview.
- A page render that finishes after a trim or viewport change can no longer republish an evicted
  page; a cancelled render recycles any bitmap it had already produced, and an older job cannot
  remove a newer job's bookkeeping.
- Preview cache eviction no longer risks recycling a bitmap that Compose may still be drawing.

### Phase 4 — local diagnostics and optional app lock

Integrated into the real default branch `release/hmxpdf-2.1.1-build` through PR #1 with a normal
merge commit (`6b687e9`, parents `b27adb0` + `a962e4e`); the twelve Phase 4 commits are preserved.

- **Local crash diagnostics.** A process-wide handler writes a sanitized, bounded report to
  private storage (`files/crash-reports/`) when HMXPDF crashes or hits an internal problem it
  cannot recover from. Reports are de-duplicated by fingerprint, capped at 20 reports / 30 days,
  written atomically, and stripped of document URIs, paths, e-mail addresses, token-like values
  and long identifiers. Corrupt files are deleted instead of breaking a launch.
- **Local-only prompt.** A fatal report is offered on the next launch; the two actions are exactly
  `Cancel` and `Send Now`. Both stay on the device and keep the report: `Cancel` dismisses the
  prompt and `Send Now` confirms the local save. Only Settings (or the retention limit) deletes
  reports, so dismissing the prompt cannot destroy the diagnostic copy.
- **Optional app lock (off by default).** AndroidX `BiometricPrompt` protects MainActivity,
  DocumentActivity, Quick Preview and external document intents, with device-credential fallback
  where the platform supports it. HMXPDF stores only the on/off flag; it never stores a biometric
  or credential. The app locks as soon as its last Activity stops, so a warm process cannot reopen
  content without authenticating; moving between its own Activities and rotating the device stay
  unlocked. Enabling the switch locks immediately. If the device has no usable authentication, the
  lock is skipped for that session instead of trapping the user.
- JVM tests for the crash store/sanitizer and the app-lock state machine, plus backup exclusions
  for `files/crash-reports/`.
- **App-lock unlock latency and Liquid Glass lock screen** (2026-12-07, `0d4e302`, `8f0f2da`).
  The lock screen is now a self-contained deep-dark Liquid Glass surface (layered gradient, frosted
  panel, illuminated lock mark, translucent tinted Unlock pill) built from the existing
  `liquidGlassPanel` / `LiquidButton` / `GlassSettings` components. It samples only its own
  gradient, never protected content. A successful authentication now reveals content on its first
  frame: the gate marks Home's first-visit entrance as already shown before applying the unlocked
  state, removing the ~0.64 s staggered fade from a blank screen that used to follow the biometric
  prompt. The Unlock action shows a busy state and cannot start a second prompt while the system
  dialog is up. Debug builds log prompt → callback → state → first protected frame through
  `UnlockTrace` (no user data; release builds stay silent). Status/navigation bar icons are light
  over the dark lock surface and return to the content theme on dismissal.

### Phase 5 — UI code modularization

Source organization only; no visual, spacing, colour, typography, icon, animation, navigation or
behaviour change, and no new dependency or module.

- `HomeScreen.kt` (1 388 → 629 lines) is split into `HomeHero.kt`, `HomeLaunchpad.kt`,
  `HomeRecentsMenu.kt`, `HomeRecentRow.kt`, `HomeStyle.kt` and `HomeFormatters.kt`
  (`3d1a67c`).
- `QuickPreviewScreen.kt` (919 → 470 lines) is split into `PreviewPageList.kt`,
  `PreviewHeader.kt`, `PreviewChrome.kt`, `PreviewBodies.kt` and `PreviewVisuals.kt`
  (`cb07966`).
- `SettingsScreen.kt` (1 126 → 724 lines) is split into `SettingsComponents.kt`,
  `SettingsGlassTuning.kt` and `SettingsCredits.kt` (`a3541d2`).
- The duplicated Sour Gummy family definition in Home and the app lock is replaced by one
  `BrandFontFamily` token in `ui/theme/HmxTypography.kt`; the rendered font is unchanged.
- Every area compiled in the cloud Android workflow (JVM tests, lint, debug APK, instrumentation
  APK compilation, release guard): runs `47832746873`, `47840423533`, `47842873236`.
- Phase 5 is **not** merged, tagged or released. Device visual, biometric/PIN, rotation,
  process-death and external-intent checks were not performed and are recorded as open items in
  `docs/HMXPDF_PHASE5_IMPLEMENTATION_REPORT.md`.

## [2.1.1](https://github.com/tanishka1233/HMXPDF/releases/tag/v2.1.1) — 2026-11-18

Application version: `2.1.1` (`versionCode` 6). Default branch:
`release/hmxpdf-2.1.1-build`.

### Added

- **Official website** (2026-11-18, `550cd8a`): static HMXPDF site under
  `hmxwebsite/`, deployed on Vercel with clean URLs, a strict Content Security
  Policy, and security headers. A follow-up (`28f6cfa`) documents the Git-driven
  deployment setup.
- **DOCX Read Aloud** (2026-11-17, `ecd9588`): Android text-to-speech playback
  with speed control and reading highlights, working offline.
- **DOCX offline spell check** (2026-11-17, `ee293ce`): local engine adapter,
  annotation model, suggestions panel, and safe cross-run replacement.
- **DOCX footnotes and endnotes** (2026-11-17, `5958c0c`): note-part model,
  writer support, editing panel, and tests.
- **DOCX advanced tables** (2026-11-17, `e77d229`): row and column operations,
  merge and split, borders, shading, cell margins, and row heights.
- **DOCX and XLSX autosave and recovery** (2026-11-16, `f58a6ec`, `e36abbb`):
  checkpoint scheduling, process-death recovery, and restore flows.
- **DOCX save foundation** (2026-11-16, `c8816c2`): save coordinator, immutable
  save capture, package-inclusive undo, and header/footer namespace preservation.
- **DOCX find and replace, and comments** (2026-10-30, `59e1071`).
- **DOCX track changes** (2026-10-31, `cc421ea`, `f1551ce`): revision model,
  recorded insertions and deletions, revision markers, and a review panel.
- **DOCX page setup and headers/footers** (2026-10-31, `fb920c3`): section
  orientation, sizes, margins, breaks, header and footer parts, and settings.

### Changed

- Spreadsheet saves are immutable and checkpoint retention is bounded; crash
  temporaries are swept (2026-11-17, `a4d7145`).
- DOCX saves capture the source document identity so recovery restores the
  matching package (2026-11-17).
- Website deployment is Git-driven: pushes to `release/hmxpdf-2.1.1-build`
  produce a production deployment on Vercel (2026-11-18).

### Fixed

- DOCX stale replacement safety and offset-aware comment and bookmark markers
  (2026-11-16, `c031c73`).
- DOCX false dirty state when opening a file — the effective settings part is
  compared (2026-11-02, `fefe9a6`).
- Page-break round-trip: the object carries its full run, and settings and
  header/footer state survive (2026-11-01).
- Autosave now retries failed checkpoints, retains newer generations, and detaches
  follow-up scheduling (2026-11-17).
- Recovery preserves published checkpoints and restores source-matching packages
  (2026-11-17).
- Build reliability: R8 dexing for Apache POI, AGP 9 ProGuard configuration, and
  the Gradle wrapper executable bit (2026-10-30).

### Documentation

- Repository documentation overhaul: new README, contribution guide, security
  policy, Contributor Covenant code of conduct, privacy notes, this changelog,
  issue and pull request templates, and audit reports under `docs/`.

### Security

- No security advisories have been published.
- GitHub private vulnerability reporting is enabled; see [SECURITY.md](SECURITY.md).

## Earlier history

The repository begins with `e488aa2` (2026-10-30), which migrated the HMXPDF
codebase with audited fixes and Office Engine reliability improvements. Earlier
development happened outside this repository; no tags or releases were carried
over. Inherited upstream attribution is recorded in [NOTICE](NOTICE),
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), and
[docs/LICENSING_AUDIT.md](docs/LICENSING_AUDIT.md).
