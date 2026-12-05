# 02 — Artefact Architecture

**Commit:** `40fd78eb6b2a0bd91a03ee84de464719568cf0cd` (`main`)
**Package:** `com.chethan616.clearpdf` · **Version:** 3.0.0-beta.12 (`versionCode` 3000012)
**Min/target/compile SDK:** 29 / 37 / 37 · **Engine:** Rust `0.14.0`, edition 2024, rust 1.95

Artefact is a reference only. This document describes its architecture from source; no code was
copied or merged.

---

## 1. Repository layout

```
Artefact/
├── android/                Kotlin + Jetpack Compose app
│   ├── app/                UI, view models, engine bridge, notes/todo/preview
│   └── backdrop/           liquid-glass primitives
├── engine/                 Rust workspace (the document engine)
│   ├── crates/             32 engine crates (PDF, Word, slides, sheets, images, etc.)
│   ├── mobile/             artefact-mobile: UniFFI bridge (libartefact.so)
│   ├── mobile/bindgen/     Kotlin binding generator
│   ├── assets/             fonts, icons, OCR models
│   └── vendor/             vendored wordcraft engine and patched crates
├── docs/                   design notes, media, licensing policy
├── fastlane/               store listings
├── tools/                  developer utilities
├── .github/workflows/      ci.yml, release.yml
├── ATTRIBUTION.md/.toml    per-file licensing
├── CODE.md, DESIGN.md, HANDOFF.md, PLAN.md
└── LICENSE-MIT, LICENSE-APACHE, NOTICE
```

## 2. Two-half build

Artefact is a **Kotlin app over a Rust native library**:

```
engine/ (cargo workspace)
   → cargo ndk build -p artefact-mobile --lib
   → libartefact.so per ABI
   → uniffi bindgen → generated Kotlin bindings
   → android/app (Kotlin/Compose) loads libartefact.so
```

`android/app/build.gradle.kts` defines custom Gradle tasks:

| Task | Purpose |
|---|---|
| `CargoNdkBuild` | Builds `libartefact.so` per ABI with `cargo ndk`, remaps paths for reproducibility |
| `UniffiBindgen` | Generates Kotlin bindings from the built library |
| `EngineAssets` | Copies bundled licences from `engine/assets` |
| `LucideIconsTask` | Generates Compose `ImageVector`s from Lucide SVGs at build time |
| `OcrModels` | Copies `.rten` OCR models into assets if present |

The app cannot be built without Rust, cargo-ndk, the pinned NDK and the Android SDK.

## 3. Versioning and signing

- Version and versionCode come from `android/gradle.properties`
  (`artefact.version=3.0.0-beta.12`, `artefact.versionCode=3000012`).
- The versionCode is derived deterministically: `((major*100+minor)*100+patch)*100 + pre` then
  `*10 + ABI digit`. A tag build refuses a tag that differs from `gradle.properties`.
- Release signing uses `CLEARPDF_UPLOAD_*` env vars or `key.properties`; `-Partefact.unsigned=true`
  produces an unsigned F-Droid build.
- `checkReleaseKey` verifies the release certificate's SHA-256 against
  `artefact.releaseCertSha256`; a tag build fails on mismatch.
- Reproducibility: `vcsInfo.include=false`, `dependenciesInfo` disabled, baseline profiles
  disabled for release, and Rust `--remap-path-prefix` so builds are path-independent.

## 4. Android module structure

`android/settings.gradle.kts`: `:app`, `:backdrop`.

Kotlin packages under `com.chethan616.clearpdf`:

| Package | Responsibility |
|---|---|
| `engine` | `Engine` wrapper, `DocumentTypes`, `DocumentFiles`, `LocalFiles`, `RecentFiles`, `UserBookmarks`, `DigitalIds` |
| `notes` | Notes model, folders, thoughts, audio export |
| `todo` | Quick Todo model, activity, relay, tile |
| `preview` | `QuickPreviewActivity`, `QuickPreviewScreen` (one file) |
| `ui` | `AppViewModel`, `ClearApp`, theme, components, home, desk, viewer, sheets, notes, glass, onboarding, widgets |
| `ui/glass` | Liquid-glass surfaces, morph, overlays, adaptive glass, haptics |
| `ui/viewer` | Viewer screen, bars, overlays, edit, fill/sign, digital sign, read-aloud, pages, page canvas |
| `ui/home` | Desk pages, home screen, cards, create dock, folders, file model |
| `ui/sheets` | Spreadsheet grid/viewer |
| `ui/notes` | Mind map, Markdown, photo editor, note editor |
| `widget` | App widgets, compose snapshot, pick activity |

~143 Kotlin files, ~49.6k LOC (main + tests).

## 5. Rust engine (workspace)

32 crates + `mobile`. LOC by crate (first-party source only):

| Crate | LOC | Role |
|---|---:|---|
| `cos` | 8,672 | PDF object layer, lazy parsing, copy-on-write, incremental/full save |
| `content` | 1,313 | Content-stream operators, inline images, serializer, matrices |
| `filters` | 1,819 | Flate/LZW/predictors/ASCII85/ASCIIHex/RunLength |
| `crypt` | 1,972 | Standard security handler, RC4/AES, revisions 2–6 |
| `model` | 406 | Typed page tree/inherited attributes |
| `geom` | 242 | Points/rects/page transforms |
| `fonts` | 5,840 | Font metrics, WinAnsi encoding |
| `render` | 21,102 | Page rendering (hayro), document inspection |
| `engine` | 25,814 | Session, documents, command/tool catalogue |
| `annot` | 6,875 | Annotation builders, appearance streams |
| `forms` | 13,857 | AcroForm model, filling, appearances, reset |
| `xfa` | 13,300 | XFA XDP packets, template layout |
| `xfdf` | 3,529 | XFDF/FDF/XML/CSV form data |
| `sign` | 12,138 | X.509, CMS, PKCS#12, PAdES |
| `redact` | 7,905 | Redaction marks/apply/verify |
| `audit` | 1,548 | Faux-redaction detection |
| `a11y` | 5,506 | 32-rule accessibility checker, auto-tagging |
| `ocr` | 426 | OCR (ocrs) + invisible text layer |
| `optimize` | 4,339 | Downsampling, recompression, object discard |
| `preflight` | 1,781 | PDF/A verification and conversion |
| `organize` | 9,490 | Rotate/delete/move/insert pages, info |
| `edit` | 20,147 | Headers/footers, watermarks, backgrounds, Bates numbers |
| `create` | 10,991 | Blank/image/text/Office → PDF |
| `export` | 3,045 | PDF → HTML/Word/RTF |
| `compare` | 488 | Word-level document diff |
| `measure` | 1,775 | Calibrated measurements |
| `print` | 2,876 | Page selection, sizing, N-up, booklets, posters |
| `js` | 8,102 | Sandboxed Acrobat JavaScript (boa) |
| `automation` | 22,026 | Headless tool table + MCP server |
| `oracle` | 690 | External oracle processes |
| `platform` | 1,221 | OS services |
| `testkit` | 255 | Synthetic PDF fixtures |
| `mobile` | — | UniFFI bridge, Word/slides/sheets/photo/markdown adapters |

Total first-party Rust ~226k LOC (`engine/crates` + `engine/mobile`); ~445k LOC including the
vendored `engine/vendor` tree. ~3,309 `#[test]`/`#[tokio::test]` tests.

### External engine dependencies (pinned)

- PDF: `hayro`, `hayro-syntax`, `lopdf`, `flate2`, `weezl`.
- Word: vendored `wordcraft-engine` + `wordcraft-fonts`.
- PowerPoint: `deckcraft-model`, `deckcraft-pptx`, `deckcraft-render`, `deckcraft-pdf`,
  `deckcraft-fonts`; legacy `.ppt` via `cfb`.
- Excel: `gridcraft-engine`, `gridcraft-xlsx`, `gridcraft-chart`.
- Images: `lightcraft-codecs`, `lightcraft-develop`, `lightcraft-pipeline`, `lightcraft-raster`.
- Markdown: `pulldown-cmark`.
- Bridge: `uniffi =0.32.2`.

All are pinned by revision. `unsafe_code = "forbid"` at workspace level.

## 6. Engine API shape

`engine/mobile/src/lib.rs` exposes a `MobileSession` with:

- Document lifecycle: `open`, `close`, `documents`, `document`.
- Rendering: `render_page(doc, page, scale, tile)`, `file_thumbnail`.
- Tools: `execute(name, args_json)` and `tools()` — the **same tool table** as the CLI and MCP
  (`pdfcraft_automation::tools()`).
- Structured accessors: `outline`, `links`, `comments`, `attachments`, `widgets`, `slide_notes`,
  `signer_certificate`, `export_office`, `save_office`.
- Office commands: `sheet_command`, `word_command`, `sheet_set_cell`, `sheet_input`, `sheets`,
  `sheet_axes`, `sheet_cells`, `sheet_pictures`, `sheet_stats`, `sheet_charts`, `sheet_merges`,
  `sheet_find`.
- Text hit-testing: `word_at`, `nearest_glyph`, `glyph_count`, `word_paragraph_at`, `word_caret`.
- Memory: `release_memory`.

The Kotlin `Engine` wrapper serializes commands on a single-thread dispatcher, runs renders on two
threads, and thumbnails on one. It converts premultiplied RGBA bytes directly into `ARGB_8888`
bitmaps.

## 7. App navigation and screens

`ClearApp.kt` is the single Compose host. `HomeTab { Home, Files, Tools }`; `DeskPage { Today,
Thoughts }`. Routes are string-based (`note:`, `folder:`, `page:Today`). The app shows:

- A "desk" home with note cards, to-do/shopping lists, photos, voice memos, folders, a "thought of
  the day", and a create dock.
- Files and Tools tabs.
- A document viewer (`ViewerScreen`, `ViewerSheets`) with reading, search, read-aloud, editing,
  annotate, fill/sign, digital sign, pages, comments, tools.
- Notes editors: Markdown, mind map, photo editor, audio.
- Quick Todo (activity, relay, QS tile, widget).
- Settings (desk, motion, glass, etc.), onboarding, What's New.
- App widgets: recent, starred, note, todo.

`AppViewModel.kt` is ~222 KB and centralizes document/session/UI state.

## 8. Quick Preview

Two files:

- `preview/QuickPreviewActivity.kt` (323 lines): translucent activity, intent handling, working
  copy, picture/markdown/OPML detection, engine open, expand/share/save/open-with, blur, lifecycle.
- `preview/QuickPreview.kt` (568 lines): the card, header, gestures, animations, pages, map,
  markdown, picture, password, failure states.

It reuses `PageCanvas`, `PageImages`, `ViewerState` and the same Rust engine as the full viewer.
The window is translucent and joins the caller's task; the card is 84% height with 10 dp insets and
34 dp corners; drag down closes, drag up opens. It copies the file into the viewer's working-copy
folder immediately and passes the original URI plus a local copy to the full viewer on expand.

## 9. Persistence

- **Recent files:** `engine/RecentFiles.kt` — JSON file in private files, capped at 100, with
  `starred`, `reading`, `lastPage`, `lastX/Y/Zoom`, `starOnly`. A process-wide lock serializes
  read-modify-write. Atomic-ish write via `.tmp` + rename.
- **Notes/folders:** JSON + files under the app's private `notes/` folder.
- **Settings:** SharedPreferences (`app`).
- **Crash report:** `CrashReport.kt` writes `last_crash.txt` in private files; the next launch may
  offer to share it. Nothing leaves the device automatically.
- **No Room database.**

## 10. Security-relevant manifest facts

- `USE_BIOMETRIC`; `READ_PHONE_STATE`, legacy external storage **removed** via `tools:node="remove"`.
- `RECORD_AUDIO`, `VIBRATE`, `CAMERA`, foreground media playback.
- **No `INTERNET` permission** anywhere in the manifest.
- `allowBackup="false"`.
- `requestLegacyExternalStorage="true"` (for Android 10 file access).
- `FileProvider` (`${applicationId}.files`) exposing `cache/share/`, `cache/camera/`,
  `files/notes/media/`.
- `AppLock` uses the platform `BiometricPrompt` (biometric or device credential); nothing is
  stored by the app.
- Widgets and a Quick Settings tile are exported where required.

## 11. CI/CD

| Workflow | Trigger | Jobs |
|---|---|---|
| `ci.yml` | PR, push to `main`, dispatch | `engine` (fmt, clippy `-D warnings`, `cargo test -p artefact-mobile`) and `app` (pinned Gradle checksum, build, unit tests) |
| `release.yml` | tag `v*`, dispatch | builds per-ABI APKs signed with the release key, verifies certificate, drafts a GitHub release |

The release workflow enforces that the tag equals `gradle.properties`' version and that the signing
certificate matches the published fingerprint.

## 12. Architectural strengths

- Single coherent engine with a uniform tool interface; app/CLI/MCP share behaviour.
- Very deep PDF feature set (text edit, forms, XFA, signatures, redaction, preflight, a11y).
- Office fidelity via dedicated engines with round-trip editing.
- Strong reproducibility and release-key verification.
- No INTERNET permission; `allowBackup=false`; app lock; on-device crash report.
- Extensive Rust test suite at crate level.

## 13. Architectural limitations and costs

- Large, complex build: Rust + cargo-ndk + NDK + UniFFI + generated bindings.
- High platform floor (API 29) and large native library.
- `AppViewModel.kt` and several UI files are very large, concentrating state and raising review
  cost.
- Engine capabilities are broad; correctness depends on pinned external engine revisions.
- Some features (e.g., Office editing) are deeper than a lightweight viewer but not full desktop
  parity.
- The app's architecture is not modular at the Gradle level (two modules only); most logic lives
  in `:app` and the Rust workspace.
