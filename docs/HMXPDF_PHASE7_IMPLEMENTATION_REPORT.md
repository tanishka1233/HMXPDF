# HMXPDF Phase 7 — Pluggable document conversion engines

**Date:** 2026-12-08  
**Branch:** `feature/hmxpdf-phase7-pluggable-document-engines`  
**Base:** Phase 6 tip `8d9e0a11724f1d77810ba64c2f13826563557484`  
**Implementation commits:** `d1581f4`, `2302ccd`  
**Application ID / namespace:** `com.hmx.pdf` (unchanged)

Phase 7 adds an explicit adapter contract and static registry for source-document-to-PDF conversion.
It preserves the existing built-in renderers and optional LibreOfficeKit implementation. This work
is on a feature branch only; it is not merged, tagged, released, or published.

## Contract and routing

- `DocumentEngineDescriptor` declares stable ID, display name, priority, formats, capabilities and
  optionality.
- `DocumentEngineRequest` carries the source `Uri`, display name, and the unchanged
  `DocumentResolver` result. Format classification remains separate from backend selection.
- `DocumentEngineAdapter` reports runtime availability and returns explicit `Success`, `Unsupported`
  or `Failure` results.
- `DocumentEnginePolicy` is pure Kotlin: it filters by format/capability/availability and orders by
  descending priority, then stable engine ID. Declines and failures allow fallback; if all attempts
  fail, the original final exception is retained.
- `DocumentEngineRegistry` statically registers the current adapters. It does not use reflection,
  downloaded code, or a dynamic plugin ABI.

`UniversalDocumentConverter.convertToPdf` now enters through the registry. The DOCX editor also
uses the registered LibreOffice adapter while keeping its specialized fallback order:
LibreOffice → live in-memory DOCX page writer → generic converter.

## Existing adapters preserved

| ID | Adapter | Behavior retained |
|---|---|---|
| `libreoffice` | `LibreOfficeDocumentEngine` | Delegates to `OfficeEngine`; preserves user preference, installer, ABI checks, feature packaging, isolated `:office` process, timeout, cache and existing format fixes |
| `hmxpdf-builtin` | `BuiltInDocumentEngine` | Delegates to the existing `UniversalDocumentConverter` renderer dispatch for image, text, DOCX/XLSX/PPTX, ODT and legacy DOC/XLS/PPT inputs |

No PDFBox, Android `PdfRenderer`, OCR, TTS or spell-check implementation was replaced or forced
through this conversion-only contract. No new runtime dependency was added.

## Compatibility correction

The previous Office extension gate recognized `.odg`, but `DocumentResolver` did not, so an
authoritative resolver-based registry would have hidden an existing LibreOffice route. Phase 7
resolves `.odg` and its OpenDocument graphics MIME to the existing presentation/Office conversion
route. The Office extension gate is aligned with Office variants already recognized by the
resolver. This does not add a built-in ODG renderer; if LibreOffice is unavailable or declines it,
the existing unsupported-format failure is retained.

## Tests and CI

JVM tests cover deterministic priority and tie ordering, format/availability/exclusion filtering,
no-candidate cases, Office/resolver extension alignment, engine decline/failure fallback, preserved
failure details, and ODG resolution.

GitHub Actions Android workflow run **`48051050362`** validates implementation commit
`2302ccd`: **passed**. The release-signing guard, JVM unit tests, Android lint, debug APK build,
and instrumentation APK compilation all passed. Release publication was not requested and no
release artifact was published. An earlier workflow run, **`48049332658`**, also passed for the
initial registry commit `d1581f4`.

The project has no Android SDK or attached device in this environment; no APK was built locally.
CI compilation and JVM policy tests are not claimed as device execution. Native LibreOffice runtime,
external document intents, and visual/device behavior remain untested here.

## Guardrails

- Phase 7 is based on the verified Phase 6 feature tip, not the default branch.
- No changes were made to `release/hmxpdf-2.1.1-build`.
- No merge, force-push, reset, rebase, branch deletion, tag, signed release, APK publication or
  Phase 8 work was performed.
