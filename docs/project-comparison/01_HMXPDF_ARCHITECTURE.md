# 01 — HMXPDF Architecture

**Commit:** `2125c6d1564d503ede16987bcbba46571556c9a4` (default branch `release/hmxpdf-2.1.1-build`)
**Package:** `com.hmx.pdf` · **Version:** 2.1.1 (6) · **Min/target/compile SDK:** 23 / 36 / 36

This document describes the architecture as found in source. It does not repeat marketing claims.

---

## 1. Repository layout

```
Hmxpdf/
├── app/              Android app: Compose UI, navigation, viewers, editors, tools
├── pdf-core/         PDF rendering, page ops, text, security, forms, links, raster
├── ocr-core/         OCR engines + searchable-PDF text stamping
├── backdrop/         Shared liquid-glass surface/motion primitives
├── office_engine/    Optional LibreOffice dynamic-feature module (binaries fetched at build)
├── docs/             Engineering audits, phase reports, website, release intelligence
├── fastlane/         Store metadata
├── fdroid/           F-Droid metadata
├── hmxwebsite/       Static website
├── tools/            Release-intelligence collector
├── gradle/           Version catalog + wrapper
├── build.gradle.kts
└── settings.gradle.kts
```

Gradle modules (`settings.gradle.kts`): `:backdrop`, `:pdf-core`, `:ocr-core`, `:app`, and
`:office_engine` (Play bundle builds only). Root project name: `HMX-PDF`.

## 2. Build configuration

- **Plugins:** Android application, Kotlin Compose, Kotlin serialization.
- **Java/Kotlin toolchain:** JDK 17.
- **Flavors (`distribution`):** `play`, `foss`, `fdroid`.
  - `play`: Google Play; optional Office engine via Play Feature Delivery.
  - `foss`: sideload/F-Droid-style; INTERNET declared for optional engine download and URL→PDF.
  - `fdroid`: free-software build; no Play services/ML Kit, Tesseract OCR fallback, no engine
    download, one APK per ABI with a derived `versionCode`.
- **ABI splits:** enabled for raw APK builds; disabled for bundles and F-Droid; universal APK
  included.
- **Release signing:** read from `key.properties` or `CLEARPDF_UPLOAD_*` environment variables.
  Missing signing fails release-artifact tasks (`assemble`, `build`, `bundle`, etc.) via a Gradle
  guard; debug/test/lint tasks are unaffected.
- **Debug dexing:** routed through R8 because Apache POI's `poifs.nio.CleanerUtil` uses
  `MethodHandle.invokeExact`, which plain D8 cannot dex below API 26.
- **Lint:** `checkReleaseBuilds = true` with a checked-in baseline.
- **Packaging:** excludes duplicate PDFBox/Kotlin metadata; `dependenciesInfo` disabled.

## 3. Main dependencies (app)

| Area | Dependency |
|---|---|
| UI | Compose (foundation, ui, material3, material-icons-extended), navigation-compose, lifecycle |
| Glass | `io.github.kyant0:shapes` (via version catalog) and the local `:backdrop` module |
| PDF | `pdfbox-android`, `:pdf-core`, Android `PdfRenderer` |
| Office | Apache POI 5.4.1 (`poi`, `poi-scratchpad`), in-house OOXML Kotlin code |
| OCR | ML Kit text recognition, Tesseract4Android, `:ocr-core` |
| Camera/scan | CameraX, ML Kit Document Scanner |
| Images | GPUImage, ML Kit subject segmentation, AndroidX ExifInterface |
| Files | `androidx.documentfile`, `FileProvider`, `WorkManager`, `xz` |
| Serialization | `kotlinx.serialization.json` |

## 4. Package structure (`app/src/main/java/com/hmx/pdf`)

| Package | Responsibility |
|---|---|
| `data/model` | Scan models |
| `data/repository` | Preferences/recents, autosave, checkpoints, temp files, mirror, bookmarks, save recovery, signatures, onboarding, service locator |
| `docx` | DOCX model/reader/writer, tables, comments, notes, revisions, page layout, XML |
| `domain/model`, `domain/usecase` | Tool items and stateless PDF use cases |
| `imageeditor` | Image engine + vendored cropper/freecorners/gesture/image code |
| `office` | Optional LibreOffice engine: download, install, runtime, service, manifest, state |
| `preview` | Quick Preview activity, view model, screen, contract, glass, paging, recents |
| `reading` | Reading projection/session |
| `spell` | Offline spell check |
| `ui` | Compose app, components, navigation, screens, view models, theme, selection, utils |
| `util`/`utils` | Converters, HTML/Offline web, DOCX web renderer, XLSX writer/painter |
| `android/print` | Print adapter callbacks |
| `org/libreoffice/kit` | LibreOfficeKit JNI bridge for the optional engine |

`app` has ~83k Kotlin LOC (main + tests), `pdf-core` ~4k, `backdrop` ~2.5k, `ocr-core` ~0.1k.

Within `ui/screen` and `preview`, the three largest screens are split by responsibility while
staying in their original package: Home (`HomeHero.kt`, `HomeLaunchpad.kt`, `HomeRecentsMenu.kt`,
`HomeRecentRow.kt`, `HomeStyle.kt`, `HomeFormatters.kt`), Settings (`SettingsComponents.kt`,
`SettingsGlassTuning.kt`, `SettingsCredits.kt`) and Quick Preview (`PreviewPageList.kt`,
`PreviewHeader.kt`, `PreviewChrome.kt`, `PreviewBodies.kt`, `PreviewVisuals.kt`). These are source
moves, not a new layer: the screen files still own state, navigation and composition. See
`docs/HMXPDF_PHASE5_IMPLEMENTATION_REPORT.md`.

## 5. Navigation and screens

`ui/navigation/DocsNavGraph.kt` declares a single navigation graph with routes for:

- Onboarding, What's New, Home, Tools, Settings, Scan.
- PDF viewer (`pdf_viewer?uri=`), DOCX editor, spreadsheet viewer, image editor.
- Tool screens: merge, split, compress, create, organize, extract text, images→PDF, decrypt,
  encrypt, PDF→images, watermark, extract pages, page numbers, flatten, image tools, HTML→PDF,
  fill form.

`ui/DocsApp.kt` hosts the scaffold, bottom tabs (Home/Tools/Settings), theme/wallpaper state,
glass settings, locale handling, and the document-window variant. External documents open in
`DocumentActivity` (a `MainActivity` subclass) with `documentLaunchMode="intoExisting"` and
`autoRemoveFromRecents="true"`, so each document has its own task/Recents entry.

## 6. Document entry flow

```
Other app (VIEW / SEND / SEND_MULTIPLE)
        │
        ▼
QuickPreviewActivity (exported, translucent, taskAffinity="")
        │  parse intent → PreviewRequest (= DocumentOpenRequest)
        │  if preview disabled → forward to DocumentActivity
        ▼
QuickPreviewViewModel.load()
        │  takePersistableUriPermission (best effort)
        │  resolve name/size/MIME
        │  DocumentResolver.resolve(...) → one format/route/status
        │  classify: PDF | IMAGE | TEXT | OFFICE | UNSUPPORTED
        │
        ├─ PDF    → PdfViewerImpl (PdfRenderer) → first page + page sizes
        ├─ IMAGE  → ImageIo.decode (bounded dimensions/pixels)
        ├─ TEXT   → bounded UTF-8/text peek (binary sniff)
        ├─ OFFICE → UniversalDocumentConverter.convertToPdf (optional LibreOffice → built-in)
        └─ else   → Problem card
        │
        ▼
PreviewState.Ready → QuickPreviewScreen (multi-page lazy renderer)
        │
        ├─ Open      → DocumentActivity (ClipData + read grant)
        ├─ Share     → FileProvider cache copy
        ├─ Save      → MediaStore/Downloads (legacy permission only ≤ API 28)
        └─ Open with → FileProvider cache copy
```

Quick Preview also records the document into Recent Files via `QuickPreviewRecents`, using the
same `RecentFilesManager` as a normal open.

`utils/DocumentResolver` is the single source of truth for extension/MIME classification.
`PreviewKindResolver`, `PreviewIntentParser`, `UniversalDocumentConverter`, `MainActivity` and
the navigation graph all consume a `DocumentOpenRequest`; the precedence policy and deliberate
behaviour corrections are documented in [`../DOCUMENT_OPENING.md`](../DOCUMENT_OPENING.md).

## 7. PDF stack (`pdf-core`)

`com.kyant.pdfcore` exposes stateless operations:

| Package | Classes / purpose |
|---|---|
| `viewer` | `PdfViewer` interface + `PdfViewerImpl` over `PdfRenderer`; region rendering; single-page lock |
| `model` | `PdfDocument`, `CompressionQuality` |
| `editor`, `merger`, `splitter`, `organizer` (app) | Page/document operations |
| `compressor` | `PdfCompressor` |
| `converter` | `PdfConverter` |
| `creator` | `PdfCreator` |
| `flatten` | `PdfFlattener` |
| `form` | `PdfFormService`, `PdfFormWidgets` |
| `image` | `ImageProcessor`, `PdfImageRegions` |
| `link` | `PdfLinks` |
| `pagenumber` | `PdfPageNumberer` |
| `raster` | `PdfRasterizer` |
| `searchable` | `PdfSearchableStamper` |
| `security` | `PdfSecurityService` (password/decrypt sessions) |
| `text` | Bidi, text edit preview, text editor, image fallback, text service |
| `watermark` | `PdfWatermarker` |

Rendering uses Android `PdfRenderer`; editing/parsing uses PDFBox-Android. The `PdfViewer`
interface documents that `PdfRenderer` allows only one open page at a time and is not thread-safe,
so all renderer access is serialized through a lock.

## 8. DOCX and XLSX stacks

- **DOCX:** `docx/` implements a Kotlin model (`DocxModel`), reader/writer, XML helpers, tables,
  comments, notes/footnotes, revisions, page layout, image objects, and image loading/ops. The
  editor exposes rich text, tables, headers/footers, page setup, find/replace, comments, track
  changes, spell check and read-aloud. DOCX→PDF is produced by an in-house writer (`DocxPdfWriter`)
  and/or a sandboxed WebView renderer (`DocxWebRenderer`).
- **XLSX:** `utils/xlsx/` implements a reader/writer, refs, colors, Devanagari handling, and a
  painter; `ui/screen/SpreadsheetGrid.kt` and `SpreadsheetViewerScreen.kt` provide the grid. The
  app edits cells/styles/rows/columns and saves back to XLSX; it does not ship a general formula
  evaluator (documented limit).

## 9. Office engine (`office` + `office_engine`)

- The app can download a pinned LibreOffice-Lite bundle from GitHub releases, verified by size and
  SHA-256 (`OfficeEngineManifest`, `DownloadOfficeEngineInstaller`, `OfficeEngineDownloadWorker`).
- `OfficeEngineService` runs in a separate `:office` process so a native crash cannot take down
  the app.
- `office_engine` is a dynamic-feature module that contains no code, only fetched binaries; it is
  used for Play bundle builds and deliberately not bundled into the APK.
- `UniversalDocumentConverter` tries the engine first, then falls back to built-in renderers.

## 10. Persistence and state

- **Recent files:** `SharedPreferences` (`clearpdf_recents`) storing a JSON list capped at 20,
  with pinned entries exempt from trimming. Cached in memory; `@Synchronized` read-modify-write.
  A pure `mergeRecentList` is unit-tested.
- **Settings:** `AppSettingsManager` (SharedPreferences).
- **Onboarding/locale:** `OnboardingManager`, `LocaleHelper`.
- **Autosave/recovery:** `AutosaveCoordinator`, `EditorCheckpointStore`, `EditorTempFiles`,
  `SaveRecovery`, `LocalDocumentMirror`.
- **Bookmarks/signatures:** `PdfPageBookmarksManager`, `SignatureManager`.
- **Diagnostics:** `CrashReportStore` keeps sanitized, de-duplicated reports under
  `files/crash-reports/` (20 reports / 30 days, atomic writes, corrupt files discarded).
- **App lock:** `AppSettingsManager` stores only an on/off flag; `AppLockSession` holds the
  process unlock/grace state. Authentication is delegated to AndroidX `BiometricPrompt`.
- **No Room database** is used; the app is SharedPreferences + files.

## 11. Security-relevant manifest facts

- `CAMERA`, legacy storage (≤ API 32/28), `POST_NOTIFICATIONS`, foreground-service data-sync.
- Main manifest comments out INTERNET; `foss` and `fdroid` flavor manifests declare it.
- `allowBackup="true"` with `backup_rules.xml` and `data_extraction_rules.xml`.
- `FileProvider` (`${applicationId}.provider`) with cache `scan_images/`, `shared/`, and
  external-files paths.
- `DocumentActivity` is **not exported**; `QuickPreviewActivity` is the external entry point.
- `HmxApplication` installs the local uncaught-exception handler before any Activity starts.
- Optional app lock gates MainActivity, DocumentActivity and QuickPreviewActivity; the setting is
  off by default and HMXPDF never stores a biometric or device credential.
- `files/crash-reports/` is excluded from legacy and API 31+ backups.
- Office engine service is not exported and runs in `:office`.
- WebView Safe Browsing disabled and metrics opted out; local-content WebViews block external
  loads, while URL→PDF intentionally loads the user-entered address.

## 12. CI/CD

Three workflows:

| Workflow | Trigger | Jobs |
|---|---|---|
| `android.yml` | push, PR, dispatch | `build` (JVM tests, lint, debug APK), `release` (signed, gated on tags/dispatch/trusted branch), `release-guard` (asserts missing signing is rejected) |
| `cloud-device-tests.yml` | PR, push, dispatch | build test APKs, resolve cloud config, Device Run, publish report; skipped with notice when unconfigured |
| `release-intelligence.yml` | schedule, dispatch | collect public GitHub release download counts into a static dataset |

## 13. Architectural strengths

- Clear module separation; `pdf-core` is stateless and JVM-testable.
- Flavor separation keeps Google dependencies out of F-Droid.
- Optional Office engine keeps the base app small and isolates native risk.
- Quick Preview is defensively engineered (bounded copies, lazy pages, error taxonomy).
- Release-signing guard and `release-guard` job prevent accidental unsigned releases.

## 14. Architectural limitations

- `PdfRenderer` is read-only and single-page-at-a-time; PDF text editing and advanced rendering
  rely on PDFBox and in-house code, which limits fidelity versus a purpose-built engine.
- DOCX/XLSX support is substantial but not full Word/Excel parity.
- Office fidelity depends on an optional external download.
- App-level classes are large (`PdfViewerScreen.kt` ~178 KB, `DocxEditorScreen.kt` ~157 KB), which
  raises review and test cost.
- No Rust/NDK engine; heavy PDF operations are Java/Kotlin and may be slower on low-end devices.
- `allowBackup=true` means document metadata/settings may be included in platform backups unless
  excluded by rules (rules exist, but should be audited).

## 15. Local diagnostics and optional app lock

- **Crash diagnostics.** `HmxApplication` installs `CrashDiagnostics` as the process
  uncaught-exception handler. A failure becomes a `CrashReport` whose message and stack are
  sanitized (URIs, absolute paths, e-mail addresses, token-like values and long identifiers are
  redacted) and written atomically to `files/crash-reports/`. `CrashReportStore` de-duplicates by
  fingerprint, caps the store at 20 reports / 30 days and deletes corrupt files. Fatal reports are
  offered on the next launch with exactly `Cancel` and `Send Now`; both are local-only. Recoverable
  internal failures (for example an unexpected Quick Preview error) use the same store. Nothing is
  uploaded.
- **Optional app lock.** `AppLockGate` wraps the real content of MainActivity (and therefore
  DocumentActivity) and QuickPreviewActivity. When enabled, an opaque lock screen replaces the
  content until AndroidX `BiometricPrompt` reports success, so external document intents cannot
  draw a document behind the prompt. Device-credential fallback is used where supported.
  `AppLockSession` keeps the process unlocked across the app's own Activities and locks as soon as
  the last one stops; a configuration change is excluded so rotation does not re-prompt. If no
  authenticator is available, the session is unlocked rather than trapping the user. HMXPDF stores
  only the on/off preference.
