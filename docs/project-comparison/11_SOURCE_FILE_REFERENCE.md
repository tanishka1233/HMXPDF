# 11 — Source File Reference

A navigational index of the source files that matter for this comparison. Paths are relative to
each repository root. HMXPDF root: `/mnt/sdcard/AIProjects/Hmxpdf`. Artefact root:
`/mnt/sdcard/AIProjects/Hmxpdf/reference/Artefact`.

---

## 1. HMXPDF — build and configuration

| File | Role |
|---|---|
| `settings.gradle.kts` | Modules `:backdrop`, `:pdf-core`, `:ocr-core`, `:app`, `:office_engine` |
| `build.gradle.kts` | Root build |
| `gradle.properties` | JVM args, AndroidX, caching, configuration cache |
| `gradle/libs.versions.toml` | Version catalog |
| `app/build.gradle.kts` | App config, flavors (`play`/`foss`/`fdroid`), signing guard, splits, deps |
| `pdf-core/build.gradle.kts` | PDF module |
| `ocr-core/build.gradle.kts` | OCR module |
| `backdrop/build.gradle.kts` | Glass module |
| `office_engine/build.gradle.kts` | Optional LibreOffice binaries, verified download |
| `app/src/main/AndroidManifest.xml` | Permissions, Quick Preview, DocumentActivity, FileProvider, Office service |
| `app/src/foss/AndroidManifest.xml` | INTERNET + largeHeap for FOSS |
| `app/src/fdroid/AndroidManifest.xml` | INTERNET for URL→PDF |
| `app/src/main/res/xml/file_paths.xml` | FileProvider paths |
| `app/src/main/res/xml/backup_rules.xml` | Backup exclusions |
| `app/src/main/res/xml/data_extraction_rules.xml` | Data-extraction exclusions |
| `app/src/main/res/xml/locales_config.xml` | Per-app languages |
| `app/src/main/res/xml/shortcuts.xml` | App shortcuts |
| `key.properties.example` | Signing template |
| `.github/workflows/android.yml` | Build, release, release-guard |
| `.github/workflows/cloud-device-tests.yml` | Optional Device Run |
| `.github/workflows/release-intelligence.yml` | Download intelligence |

## 2. HMXPDF — app entry and navigation

| File | Role |
|---|---|
| `app/src/main/java/com/hmx/pdf/MainActivity.kt` | Main Compose host, document-window flag |
| `app/src/main/java/com/hmx/pdf/DocumentActivity.kt` | Document window (`intoExisting`, auto-remove) |
| `app/src/main/java/com/hmx/pdf/ui/DocsApp.kt` | Scaffold, tabs, theme, glass settings |
| `app/src/main/java/com/hmx/pdf/ui/navigation/DocsNavGraph.kt` | All routes and destinations |
| `app/src/main/java/com/hmx/pdf/ui/screen/HomeScreen.kt` | Home/recents/tools |
| `app/src/main/java/com/hmx/pdf/ui/screen/ToolsScreen.kt` | Tool catalogue |
| `app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt` | Settings and sub-pages |
| `app/src/main/java/com/hmx/pdf/ui/screen/OnboardingScreen.kt` | Onboarding |
| `app/src/main/java/com/hmx/pdf/ui/screen/WhatsNewScreen.kt` | What's New |
| `app/src/main/java/com/hmx/pdf/ui/components/DocsBottomTabs.kt` | Bottom tabs |
| `app/src/main/java/com/hmx/pdf/ui/utils/LocaleHelper.kt` | Locale handling |

## 3. HMXPDF — Quick Preview

| File | Role |
|---|---|
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt` | Translucent activity, intent, actions, blur |
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewViewModel.kt` | Load, classify, render, paging, recents |
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewScreen.kt` | Card UI and states |
| `app/src/main/java/com/hmx/pdf/preview/PreviewContract.kt` | Request/state/kind/limits/errors |
| `app/src/main/java/com/hmx/pdf/preview/PreviewIntentParser.kt` | VIEW/SEND parsing |
| `app/src/main/java/com/hmx/pdf/preview/PreviewPaging.kt` | Visible window + target width |
| `app/src/main/java/com/hmx/pdf/preview/PreviewPageTransform.kt` | Pan/zoom transform |
| `app/src/main/java/com/hmx/pdf/preview/PreviewGlass.kt` | Glass visuals |
| `app/src/main/java/com/hmx/pdf/preview/PreviewLayout.kt` | Card sizing |
| `app/src/main/java/com/hmx/pdf/preview/PreviewState.kt` | State types |
| `app/src/main/java/com/hmx/pdf/preview/PreviewCleanup.kt` | Temp cleanup |
| `app/src/main/java/com/hmx/pdf/preview/PreviewDownloads.kt` | Save to Downloads |
| `app/src/main/java/com/hmx/pdf/preview/PreviewFileNames.kt` | Names/MIME |
| `app/src/main/java/com/hmx/pdf/preview/QuickPreviewRecents.kt` | Recents bridge |

## 4. HMXPDF — PDF, DOCX, XLSX, Office

| File | Role |
|---|---|
| `pdf-core/src/main/java/com/kyant/pdfcore/viewer/PdfViewer.kt` | Renderer interface + `PdfViewerImpl` |
| `pdf-core/src/main/java/com/kyant/pdfcore/editor/PdfEditor.kt` | Editing |
| `pdf-core/src/main/java/com/kyant/pdfcore/merger/PdfMerger.kt` | Merge |
| `pdf-core/src/main/java/com/kyant/pdfcore/splitter/PdfSplitter.kt` | Split |
| `pdf-core/src/main/java/com/kyant/pdfcore/compressor/PdfCompressor.kt` | Compress |
| `pdf-core/src/main/java/com/kyant/pdfcore/security/PdfSecurityService.kt` | Encrypt/decrypt/sessions |
| `pdf-core/src/main/java/com/kyant/pdfcore/form/PdfFormService.kt` | Forms |
| `pdf-core/src/main/java/com/kyant/pdfcore/text/PdfTextEditor.kt` | Text edit |
| `pdf-core/src/main/java/com/kyant/pdfcore/text/PdfTextEditPreview.kt` | Text edit preview |
| `pdf-core/src/main/java/com/kyant/pdfcore/watermark/PdfWatermarker.kt` | Watermark |
| `pdf-core/src/main/java/com/kyant/pdfcore/pagenumber/PdfPageNumberer.kt` | Page numbers |
| `pdf-core/src/main/java/com/kyant/pdfcore/raster/PdfRasterizer.kt` | Raster |
| `pdf-core/src/main/java/com/kyant/pdfcore/searchable/PdfSearchableStamper.kt` | Searchable PDF |
| `pdf-core/src/main/java/com/kyant/pdfcore/link/PdfLinks.kt` | Links |
| `pdf-core/src/main/java/com/kyant/pdfcore/converter/PdfConverter.kt` | Convert |
| `pdf-core/src/main/java/com/kyant/pdfcore/creator/PdfCreator.kt` | Create |
| `pdf-core/src/main/java/com/kyant/pdfcore/flatten/PdfFlattener.kt` | Flatten |
| `app/src/main/java/com/hmx/pdf/docx/` | DOCX model/reader/writer/tables/comments/notes/revisions/layout/XML |
| `app/src/main/java/com/hmx/pdf/utils/xlsx/` | XLSX model/writer/refs/colors/painter |
| `app/src/main/java/com/hmx/pdf/utils/UniversalDocumentConverter.kt` | Office/text/image → PDF |
| `app/src/main/java/com/hmx/pdf/utils/DocxWebRenderer.kt` | Sandboxed DOCX WebView |
| `app/src/main/java/com/hmx/pdf/utils/PptxRenderer.kt` | PPTX rendering |
| `app/src/main/java/com/hmx/pdf/office/` | Engine download/install/runtime/service/manifest/state |
| `app/src/main/java/com/hmx/pdf/reading/` | Reading session + TTS |
| `app/src/main/java/com/hmx/pdf/spell/` | Offline spell check |
| `app/src/main/java/com/hmx/pdf/imageeditor/` | Image engine + cropper/freecorners |

## 5. HMXPDF — data and UI screens

| File | Role |
|---|---|
| `app/src/main/java/com/hmx/pdf/data/repository/Preferences.kt` | Recents, settings, merge logic |
| `app/src/main/java/com/hmx/pdf/data/repository/LocalDocumentMirror.kt` | Durable URI fallback |
| `app/src/main/java/com/hmx/pdf/data/repository/AutosaveCoordinator.kt` | Autosave |
| `app/src/main/java/com/hmx/pdf/data/repository/EditorCheckpointStore.kt` | Checkpoints |
| `app/src/main/java/com/hmx/pdf/data/repository/EditorTempFiles.kt` | Temp files |
| `app/src/main/java/com/hmx/pdf/data/repository/SaveRecovery.kt` | Save recovery |
| `app/src/main/java/com/hmx/pdf/data/repository/SignatureManager.kt` | Signatures |
| `app/src/main/java/com/hmx/pdf/data/repository/PdfPageBookmarksManager.kt` | Bookmarks |
| `app/src/main/java/com/hmx/pdf/ui/screen/PdfViewerScreen.kt` | Viewer |
| `app/src/main/java/com/hmx/pdf/ui/screen/PdfContinuousPage.kt` | Continuous page |
| `app/src/main/java/com/hmx/pdf/ui/screen/PdfViewerBottomToolbar.kt` | Viewer toolbar |
| `app/src/main/java/com/hmx/pdf/ui/screen/PdfViewerDialogs.kt` | Viewer dialogs |
| `app/src/main/java/com/hmx/pdf/ui/screen/PdfViewerInternals.kt` | Viewer internals |
| `app/src/main/java/com/hmx/pdf/ui/screen/DocxEditorScreen.kt` | DOCX editor |
| `app/src/main/java/com/hmx/pdf/ui/screen/SpreadsheetViewerScreen.kt` | XLSX editor |
| `app/src/main/java/com/hmx/pdf/ui/screen/SpreadsheetGrid.kt` | Grid |
| `app/src/main/java/com/hmx/pdf/ui/screen/ImageEditorScreen.kt` | Image editor |
| `app/src/main/java/com/hmx/pdf/ui/screen/ScanDocumentScreen.kt` | Scan |
| `app/src/main/java/com/hmx/pdf/ui/screen/*PdfScreen.kt` | One screen per PDF tool |
| `app/src/main/java/com/hmx/pdf/ui/viewmodel/PdfViewerViewModel.kt` | Viewer state |
| `app/src/main/java/com/hmx/pdf/ui/viewmodel/DocxEditorViewModel.kt` | DOCX state |
| `app/src/main/java/com/hmx/pdf/ui/viewmodel/SpreadsheetViewModel.kt` | XLSX state |
| `app/src/main/java/com/hmx/pdf/ui/viewmodel/PdfRenderBudget.kt` | Render budget |
| `app/src/main/java/com/hmx/pdf/ui/theme/` | Theme |
| `app/src/main/java/com/hmx/pdf/ui/components/` | Glass and shared components |
| `app/src/main/java/com/hmx/pdf/ui/selection/` | PDF selection/transform |

## 6. HMXPDF — tests

| File | Covers |
|---|---|
| `app/src/test/.../preview/PreviewContractTest.kt` | Request/classification/limits |
| `app/src/test/.../preview/PreviewPagingTest.kt` | Paging window/width |
| `app/src/test/.../preview/PreviewRecentsTest.kt` | Recents bridge |
| `app/src/test/.../docx/*` | DOCX round-trip, tables, comments, notes, layout, revisions |
| `app/src/test/.../utils/xlsx/*` | XLSX writer/refs/colors/Devanagari |
| `app/src/test/.../data/repository/*` | Recents merge, save recovery, autosave, checkpoints, temp files |
| `app/src/test/.../office/*` | Engine download/state/errors/PPTX fix |
| `app/src/test/.../ui/screen/*` | Viewer internals, copy, share, text edit, word snap |
| `app/src/test/.../ui/viewmodel/*` | DOCX/XLSX/viewer/Office state |
| `app/src/test/.../reading/*` | Reading projection/session |
| `app/src/test/.../spell/*` | Spell check |
| `app/src/test/.../kyant/pdfcore/security/*` | Decrypt sessions/startup |
| `app/src/androidTest/.../AppLaunchSmokeTest.kt` | Launch smoke |

---

## 7. Artefact — build and configuration

| File | Role |
|---|---|
| `android/settings.gradle.kts` | `:app`, `:backdrop` |
| `android/build.gradle.kts` | Root |
| `android/gradle.properties` | ABIs, version/versionCode, cert fingerprint |
| `android/gradle/libs.versions.toml` | Version catalog |
| `android/app/build.gradle.kts` | Rust tasks, signing, reproducibility, deps |
| `engine/Cargo.toml` | Workspace, 32 crates + mobile |
| `engine/rust-toolchain.toml` | Rust version |
| `android/app/src/main/AndroidManifest.xml` | Permissions, activities, providers, services |
| `android/app/src/main/res/xml/file_paths.xml` | FileProvider paths |
| `.github/workflows/ci.yml` | Rust + Android CI |
| `.github/workflows/release.yml` | Signed release pipeline |

## 8. Artefact — app entry and engine bridge

| File | Role |
|---|---|
| `android/app/src/main/java/com/chethan616/clearpdf/MainActivity.kt` | Activity, print, pickers |
| `android/app/src/main/java/com/chethan616/clearpdf/ArtefactApplication.kt` | App, engine init |
| `android/app/src/main/java/com/chethan616/clearpdf/ui/ClearApp.kt` | Whole app host |
| `android/app/src/main/java/com/chethan616/clearpdf/ui/AppViewModel.kt` | Central state (~222 KB) |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/Engine.kt` | Engine wrapper/dispatchers |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/DocumentTypes.kt` | MIME/extension/kind |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/DocumentFiles.kt` | Working copies |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/LocalFiles.kt` | Local files |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/RecentFiles.kt` | Recents JSON |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/UserBookmarks.kt` | Bookmarks |
| `android/app/src/main/java/com/chethan616/clearpdf/engine/DigitalIds.kt` | Digital IDs |
| `android/app/src/main/java/com/chethan616/clearpdf/CrashReport.kt` | On-device crash file |
| `android/app/src/main/java/com/chethan616/clearpdf/ReadAloudService.kt` | TTS playback |
| `android/app/src/main/java/com/chethan616/clearpdf/WindowActivity.kt` | Window helper |

## 9. Artefact — preview, notes, todo, UI

| File | Role |
|---|---|
| `.../preview/QuickPreviewActivity.kt` | Preview activity |
| `.../preview/QuickPreview.kt` | Preview card UI |
| `.../notes/Notes.kt` | Note model/store |
| `.../notes/Folders.kt` | Folders |
| `.../notes/Thoughts.kt` | Thought of the day |
| `.../notes/AudioExport.kt` | Voice export |
| `.../todo/QuickTodo.kt` | Todo model |
| `.../todo/QuickTodoActivity.kt` | Todo activity |
| `.../todo/QuickTodoRelay.kt` | Relay |
| `.../todo/QuickTodoTile.kt` | QS tile |
| `.../ui/AppLock.kt` | Biometric lock |
| `.../ui/ClearApp.kt` | Host |
| `.../ui/desk/` | Settings, files, glass motion |
| `.../ui/home/` | Desk pages, home, cards, dock, folders |
| `.../ui/viewer/` | Viewer, bars, overlays, edit, fill/sign, digital sign, read-aloud, pages, page canvas, quick tools, comments |
| `.../ui/sheets/` | Spreadsheet grid/viewer |
| `.../ui/notes/` | Mind map, Markdown, photo editor, note editor |
| `.../ui/glass/` | Glass surfaces, morph, overlays, adaptive glass, press |
| `.../ui/theme/` | Theme |
| `.../widget/` | Widgets, compose snapshot, pick activity |

## 10. Artefact — Rust engine

| Path | Role |
|---|---|
| `engine/mobile/src/lib.rs` | UniFFI bridge, `MobileSession`, tools, rendering |
| `engine/mobile/src/word.rs` | Word adapter |
| `engine/mobile/src/slides.rs` | Slides adapter |
| `engine/mobile/src/ppt.rs` | Legacy PPT |
| `engine/mobile/src/sheets.rs` | Sheets adapter |
| `engine/mobile/src/photo.rs` | Photo pipeline |
| `engine/mobile/src/markdown.rs` | Markdown |
| `engine/mobile/src/office.rs` | Office dispatch |
| `engine/mobile/src/xls_art.rs` | XLS art |
| `engine/mobile/src/tests.rs` | Mobile tests |
| `engine/crates/cos` | PDF object layer |
| `engine/crates/render` | Page rendering |
| `engine/crates/engine` | Session/command catalogue |
| `engine/crates/annot` | Annotations |
| `engine/crates/forms` | AcroForm |
| `engine/crates/xfa` | XFA |
| `engine/crates/xfdf` | XFDF/FDF |
| `engine/crates/sign` | Signatures |
| `engine/crates/redact` | Redaction |
| `engine/crates/a11y` | Accessibility |
| `engine/crates/ocr` | OCR |
| `engine/crates/optimize` | Optimizer |
| `engine/crates/preflight` | PDF/A |
| `engine/crates/organize` | Page organize |
| `engine/crates/edit` | Headers/watermarks/Bates |
| `engine/crates/create` | Create PDF |
| `engine/crates/export` | Export |
| `engine/crates/compare` | Compare |
| `engine/crates/print` | Print |
| `engine/crates/js` | Sandboxed JS |
| `engine/crates/automation` | Tool table + MCP |
| `engine/crates/testkit` | Test fixtures |

## 11. Artefact — tests

| Path | Covers |
|---|---|
| `android/app/src/test/java/com/chethan616/clearpdf/ui/*.kt` | Comment list, edit lists, free text, page order, PDF date, photo frame, quick toolbar, read-aloud words, reveal, scan session, shape snap, signature box, two pages/outline, UI text, viewer geometry |
| `android/app/src/test/java/.../ui/glass/BackdropStatsTest.kt` | Glass stats |
| `android/app/src/test/java/.../ui/home/ScannedWebLinkTest.kt` | Links |
| `android/app/src/test/java/.../ui/notes/MarkdownSaveTest.kt` | Markdown save |
| `engine/crates/*/src` and `tests/` | ~3,309 Rust tests across PDF/Office/OCR/etc. |

## 12. Key documentation in each repo

**HMXPDF:** `README.md`, `DESIGN.md`, `PLAN.md`, `PRIVACY.md`, `SECURITY.md`, `THIRD_PARTY_NOTICES.md`,
`docs/BRANCHING.md`, `docs/HMXPDF_MULTIPAGE_QUICK_PREVIEW_FIX.md`, `docs/ARTEFACT_LIQUID_GLASS_IMPLEMENTATION_ANALYSIS.md`.

**Artefact:** `README.md`, `DESIGN.md`, `HANDOFF.md`, `PLAN.md`, `PRIVACY.md`, `SECURITY.md`,
`ATTRIBUTION.md`, `ATTRIBUTION.toml`, `docs/quick-preview.md`, `docs/save-confirm-and-page-move.md`,
`docs/licensing-policy.md`.

## 13. Notes

- File paths reflect the inspected commits. They may drift on later branches.
- Artefact is a read-only reference; do not import these files into HMXPDF.
- For HMXPDF, the authoritative source of truth remains its own repository and default branch.
