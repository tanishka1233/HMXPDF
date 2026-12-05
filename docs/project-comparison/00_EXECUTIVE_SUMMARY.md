# 00 — Executive Summary

**Task:** Clean fresh-clone setup of HMXPDF, an independent read-only clone of Artefact, a full
source comparison, and an improvement roadmap. No application source was changed, no APK was
built, and nothing was pushed.

**Date:** 2026-12-05
**Comparison basis:** source code only. No claim in these documents is taken from a README unless
the same behaviour was confirmed in source. Where behaviour could not be exercised on a device,
it is marked **Unverified**.

---

## 1. Repositories

| | HMXPDF (target) | Artefact (reference) |
|---|---|---|
| URL | `https://github.com/tanishka1233/HMXPDF.git` | `https://github.com/Chethan616/Artefact.git` |
| Default branch | `release/hmxpdf-2.1.1-build` | `main` |
| Commit at inspection | `2125c6d1564d503ede16987bcbba46571556c9a4` | `40fd78eb6b2a0bd91a03ee84de464719568cf0cd` |
| Working tree | clean | clean |
| Local path | `/mnt/sdcard/AIProjects/Hmxpdf` | `/mnt/sdcard/AIProjects/Hmxpdf/reference/Artefact` |
| Package | `com.hmx.pdf` | `com.chethan616.clearpdf` |
| Version | 2.1.1 (`versionCode` 6) | 3.0.0-beta.12 (`versionCode` 3000012) |
| Min / target SDK | 23 / 36 | 29 / 37 |
| Language mix | Kotlin (app), Kotlin (pdf-core, ocr-core, backdrop) | Kotlin (app) + Rust (engine, ~226k first-party LOC) |
| License | MIT | MIT OR Apache-2.0 |

Artefact remains its own Git repository with its own history. It is nested under
`reference/Artefact/`, which HMXPDF's `.gitignore` already excludes (`/reference/`). It is **not**
a submodule and is not staged or committed into HMXPDF.

## 2. Backup

Before the local HMXPDF snapshot was replaced, it was copied to:

```
/tmp/opencode/hmxpdf-audit-backup-20261205-141048/
├── Hmxpdf-local-snapshot/        # full copy of the previous working directory
├── hmxbase-local-only/           # local.properties, remotes, git state, full git bundle
│   ├── local.properties
│   ├── git-remotes.txt
│   ├── git-state.txt
│   └── hmxbase-all-refs.bundle   # all refs of the prior clone (45 MB)
└── SHA256SUMS                    # 730 hashes over the backup contents
```

The copy was verified with `diff -qr` against the original (no differences). The backup was
created once; no existing backup was overwritten. It contains 729 files, ~90 MB. It is outside the
repository and was not committed.

The previous working directory was a **non-git snapshot** that contained files absent from the
current default branch (`analytics/`, `backend/`, `PrivacyConsentManager.kt`, and a different
`Preferences.kt`). Those files exist only in the backup. The fresh clone intentionally reflects
the actual latest default branch, not that snapshot.

## 3. What each app is

**HMXPDF** is a multi-module Kotlin/Compose Android document app built on Android `PdfRenderer`
plus Apache PDFBox-Android, with in-house Kotlin OOXML readers/writers for DOCX and XLSX, an OCR
module, an image editor, a PDF page-tool suite, and an *optional downloaded* LibreOffice-based
Office engine. It targets Android 6.0+ and deliberately keeps the app small by not bundling
LibreOffice.

**Artefact** is a Kotlin/Compose Android app backed by a large in-repo Rust engine
(`libartefact.so`, built with cargo-ndk and UniFFI). The Rust workspace implements PDF parsing,
rendering, editing, forms, signing, redaction, OCR, accessibility checks, and document conversion,
and also embeds WordCraft/DeckCraft/GridCraft/LightCraft for Word, PowerPoint, Excel and image
handling. It targets Android 10+ and requires the Rust toolchain to build.

## 4. Headline findings

1. **Fundamentally different engine strategies.** HMXPDF composes platform and Java libraries
   (`PdfRenderer`, PDFBox-Android, Apache POI, ML Kit, optional LibreOffice). Artefact owns the
   full stack in Rust. This is the single biggest architectural difference and drives almost every
   other trade-off (fidelity, app size, build cost, memory, platform floor).
2. **Artefact has broader document fidelity and edit depth**, especially for PDF text editing,
   digital signatures/certificates, redaction, accessibility tagging, forms/XFA, and Office
   round-tripping. These are backed by dedicated Rust crates and thousands of tests.
3. **HMXPDF has the broader "PDF utility suite" surface**: merge, split, compress, encrypt/decrypt,
   watermark, page numbers, extract pages, flatten, PDF→images, images→PDF, HTML→PDF, scan-to-PDF,
   and a dedicated image editor, each with its own screen and view model.
4. **Quick Preview is implemented well in both, with different designs.** Artefact renders from
   its own engine and reuses the full viewer's page canvas; HMXPDF uses `PdfRenderer` plus its
   `pdf-core` viewer, adds a multi-page lazy renderer, durable-URI/`LocalDocumentMirror` recents
   integration, and Office conversion for preview. HMXPDF's preview code is larger and more
   defensive about provider quirks; Artefact's is tighter and shares more with its main viewer.
5. **Security posture differs.** Artefact declares **no INTERNET permission**, `allowBackup=false`,
   and no analytics. HMXPDF's Play build declares no INTERNET in the main manifest (libraries may
   merge it); its FOSS and F-Droid flavors declare INTERNET for the optional engine download and
   URL-to-PDF. HMXPDF uses `allowBackup=true` with backup rules, has no analytics SDK, and isolates
   the Office engine in a separate process.
6. **Testing depth is not comparable in raw numbers.** Artefact has ~3,309 Rust tests and 87
   Kotlin unit tests. HMXPDF has ~480 JVM tests across `app` and `pdf-core`, plus one instrumentation
   smoke test. HMXPDF's tests are concentrated on DOCX/XLSX logic and preview contracts; Artefact's
   cover the engine at crate level.
7. **Build reproducibility is stronger in Artefact.** Artefact pins Gradle with a checksum,
   verifies the release certificate fingerprint, remaps Rust paths for reproducible `.so` builds,
   and strips VCS metadata and baseline profiles. HMXPDF has a strong release-signing guard and
   `release-guard` CI job but does not pin the wrapper checksum or verify the certificate
   fingerprint in the build.
8. **HMXPDF's Quick Preview is a genuine strength** and is more advanced than a naive preview:
   multi-page lazy rendering with eviction, bounded Office/image/text handling, password and error
   states, share/save/open-with, and Recent Files persistence. It is the area where HMXPDF most
   clearly leads Artefact in implementation detail.

## 5. Useful Artefact features worth studying (not copying)

- Rust engine tool table (~364 named tools) exposed uniformly to the app, CLI and MCP.
- PDF text editing with glyph/word hit-testing and text-layer repair.
- Digital-ID signing, signature verification, and PAdES support.
- Redaction that removes underlying content, plus a faux-redaction audit.
- Accessibility checker (32 rules) and auto-tagging.
- XFA form layout and XFDF/FDF data exchange.
- Preflight/PDF-A verification and conversion.
- Word/Excel/PowerPoint round-trip editing and multi-format export.
- Desktop-style "desk" with notes, lists, voice memos, photos, folders and widgets.
- Quick Todo tile/relay, app lock via device biometrics, on-device crash report file.
- Deterministic version/versionCode scheme tied to the release tag.

## 6. HMXPDF advantages to preserve

- Much smaller app and build footprint; no Rust/NDK toolchain required to build.
- Lower Android floor (API 23 vs API 29).
- Broad one-screen-per-tool PDF utility suite with a consistent Compose design.
- Optional Office engine keeps the base APK small and works on Play/FOSS/F-Droid variants.
- Multi-page Quick Preview with strict memory bounds and Recent Files integration.
- Existing Liquid Glass design system and a clear, documented architecture.
- Strong release-signing guard and a separate `release-guard` CI job.

## 7. Ranked recommendations (detail in 09)

1. Harden Quick Preview sharing/saving and add preview-specific tests around provider edge cases.
2. Introduce a small, explicit document-abstraction layer so preview/viewer/Office paths share
   one contract instead of parallel branches.
3. Add bounded, cancellable rendering and memory-pressure policy shared by viewer and preview.
4. Improve PDF text/annotation depth incrementally (text edit preview, signature verification)
   without adopting the Rust engine.
5. Strengthen build reproducibility: pin the Gradle wrapper checksum and verify the release
   certificate fingerprint.
6. Expand JVM tests around file/URI handling, Office conversion limits, and save recovery.
7. Add an optional on-device crash-report file and an app-lock option, both privacy-preserving.
8. Evaluate a plugin-style document-engine interface only if Office/PDF fidelity becomes a
   product goal; do not merge Artefact code.

## 8. Documents produced

`00_EXECUTIVE_SUMMARY.md`, `01_HMXPDF_ARCHITECTURE.md`, `02_ARTEFACT_ARCHITECTURE.md`,
`03_FEATURE_COMPARISON.md`, `04_QUICK_PREVIEW_COMPARISON.md`, `05_UI_UX_COMPARISON.md`,
`06_PERFORMANCE_AND_STABILITY.md`, `07_SECURITY_AND_FILE_HANDLING.md`,
`08_BUILD_AND_TESTING.md`, `09_RECOMMENDED_IMPROVEMENTS.md`,
`10_IMPLEMENTATION_ROADMAP.md`, `11_SOURCE_FILE_REFERENCE.md`.

## 9. Blockers and limitations

- No physical Android device or provider-backed sample documents were available. Provider/URI
  behaviour and real rendering fidelity are **Unverified**; conclusions rely on source.
- Local APK/Gradle builds are prohibited on this constrained device. Build and test claims are
  based on workflow files, test sources, and the previously recorded CI runs.
- Artefact's Rust engine was not compiled or executed here; its capabilities are inferred from
  crate sources, tool registration and tests.
- The previous local snapshot differed from the default branch; the comparison uses the fresh
  default-branch clone only.

## 10. Confirmation

- HMXPDF working tree is a clean fresh clone at the default branch `2125c6d`.
- Artefact is a clean independent clone at `main` `40fd78e`, ignored by HMXPDF.
- No application source, remotes, package name, branding, or UI/UX was modified.
- No APK was built locally and nothing was pushed.
- The only new files are these 12 Markdown documents under `docs/project-comparison/`.
