# HMXPDF Phase 7 — Document-engine architecture audit

**Date:** 2026-12-08  
**Feature branch:** `feature/hmxpdf-phase7-pluggable-document-engines`  
**Verified base:** Phase 6 tip `8d9e0a11724f1d77810ba64c2f13826563557484`  
**Scope:** inventory of current document backends and the conversion-engine seam

## Executive summary

HMXPDF already has several real document backends, but they are specialized and selected in
different layers. Format identification is centralized in the pure Kotlin `DocumentResolver`;
conversion to a PDF is not. `UniversalDocumentConverter` directly tries the optional
LibreOfficeKit engine, then dispatches to built-in parsers/renderers. The DOCX editor has another
direct LibreOffice call because its fallback is a live in-memory page writer.

Phase 7 introduces a common contract and deterministic registry specifically for the
**convert-to-PDF operation**. It adapts these existing paths without moving their internals or
pretending that OCR, Android PDF rasterization, text-to-speech, and PDF byte editing are the same
kind of engine. The registry is static and explicit; there is no reflection or remote plugin code.

## Existing engine inventory

| Area | Current implementation | Selection / lifecycle | Audit |
|---|---|---|---|
| File identification and viewer route | `DocumentResolver`, `DocumentOpenRequest`, `DocumentFormat` | Extension first, MIME fallback; separate from backend choice | Existing single source of truth; retain it |
| Built-in source conversion | `UniversalDocumentConverter`; POI readers, custom OOXML/XML parsers, `DocxWebRenderer`, `XlsxPdfRenderer`, Android image/text render paths | Direct format `when` dispatch | Real fallback path; convert it to an adapter without changing renderer bodies |
| Optional Office conversion | `OfficeEngine`, `OfficeEngineClient`, `OfficeEngineService`, `OfficeEngineRuntime` | Enabled/installed check; Play feature, native LibreOfficeKit in isolated `:office` process, timeout/cache, then built-in fallback | Preserve independent install/process/cache lifecycle; adapt only the conversion call |
| PDF parsing and mutation | `:pdf-core` services using PDFBox-Android | Direct focused service calls for edit, redact, sign inspection, merge/split/etc. | Do not route low-level PDF operations through the source-to-PDF registry |
| PDF page rasterization | Android `PdfRenderer` in viewer/preview and image export paths | Android platform API | A page rasterizer, not a general document converter; retain |
| OCR | ML Kit primary with Tesseract4Android fallback in `:ocr-core` | OCR-specific initialization and failure fallback | Different input/output and lifecycle; retain its own contract |
| Spell check / read aloud | Android spell checker and Android TTS adapters | Feature-specific interfaces (`SpellEngine`, `TtsEngine`) | Not document conversion engines |

Existing behavior is distributed across:

- `app/src/main/java/com/hmx/pdf/utils/DocumentOpenRequest.kt`
- `app/src/main/java/com/hmx/pdf/utils/UniversalDocumentConverter.kt`
- `app/src/main/java/com/hmx/pdf/office/OfficeEngine.kt`
- `app/src/main/java/com/hmx/pdf/office/OfficeEngineClient.kt`
- `app/src/main/java/com/hmx/pdf/office/OfficeEngineService.kt`
- `pdf-core/src/main/java/com/kyant/pdfcore/`
- `ocr-core/src/main/java/com/kyant/ocrcore/`

## Findings and design constraints

1. **Classification and engine choice are different decisions.** The resolver's selected format
   must remain authoritative. Engine selection may choose among implementations for that format,
   but must not reinterpret a conflicting extension/MIME or change the viewer/editor route.
2. **The optional engine must remain optional.** If it is disabled, absent, incompatible, declines
   a format, times out, or fails, the built-in conversion fallback must still run.
3. **Failure mapping is observable behavior.** Unsupported formats continue to produce
   `UnsupportedDocumentException`; renderer exceptions must not be silently converted into a
   successful or empty PDF.
4. **DOCX editor export has a specialized fallback.** It tries LibreOffice on the edited DOCX and,
   if that does not produce a PDF, uses the editor's live in-memory page writer before the generic
   converter. The adapter must support trying the registered Office engine without prematurely
   invoking the generic fallback.
5. **Native Office is a process boundary.** The service isolation, engine installer, cache,
   interruption/timeout handling, ABI checks, and format-specific fixes stay in the Office
   subsystem; a conversion registry must not load LibreOffice libraries into the main process.
6. **No general runtime plugin loading is warranted.** HMXPDF has two known converter choices and
   an explicit application flavor model. Static registration provides a testable extension seam
   without giving arbitrary downloaded classes code execution or introducing an unstable ABI.
7. **Office format gates had drifted.** LibreOffice's extension gate included `.odg`, but the shared
   resolver did not recognize it; several other variants already classified by the resolver were
   also missing from the Office gate. The registry makes the resolver authoritative, so Phase 7
   aligns these existing Office variants and resolves `.odg` as an OpenDocument graphics package.
   Unsupported or failed native conversions still fall back/fail through the established paths.

## Candidate evaluation

| Candidate / current backend | Fit | Decision |
|---|---|---|
| Existing HMXPDF built-in converter (POI + custom format renderers) | Offline, already shipped, preserves current low-cost fallback; format coverage is intentionally explicit | Keep as required, lowest-priority adapter |
| Existing LibreOfficeKit bundle | Higher layout fidelity across Office formats; already isolated, optional, and user-controlled, but large native footprint and lifecycle complexity | Keep as optional high-priority adapter |
| Android `PdfRenderer` | Efficient platform PDF rasterization; cannot convert Office files or perform PDF structure-preserving edits | Keep for page rendering only |
| PDFBox-Android | Already used for PDF parsing, modification, and true text operations; not a general Office layout engine or the viewer's raster backend | Keep behind current `:pdf-core` services |
| PDFium / MuPDF | Would add another native PDF rendering/parser stack, ABI and memory costs, and still would not replace the Office conversion paths | No dependency added; no identified gap in this phase justifies it |
| Commercial PDF SDKs (for example Apryse-class SDKs) | Could add licensed PDF features, but does not improve the existing Office fallback contract and would add a commercial distribution dependency | Not selected |

This was an architecture/fit evaluation, not a controlled fidelity or performance benchmark. No new
engine dependency is introduced in Phase 7.

## Phase 7 target boundary

The shared contract covers one concrete operation: **source document → PDF URI**. Descriptors
declare stable ID, display name, priority, supported formats, optionality, and capability.
Selection filters by the resolver's format and current availability, then orders by descending
priority and stable engine ID. A decline or failure proceeds to the next adapter; exhausted failures
retain the final underlying exception.

The built-in and LibreOffice adapters preserve their existing conversion code. The registry is not a
replacement for `DocumentResolver`, `:pdf-core`, `PdfRenderer`, OCR, spell checking, or TTS. New
operation types would require an explicit contract extension and their own tests rather than
overloading `convertToPdf`.
