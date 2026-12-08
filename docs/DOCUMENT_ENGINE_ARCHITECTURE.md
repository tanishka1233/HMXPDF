# Document conversion engine architecture

HMXPDF separates **which document this is** from **which implementation converts it**:

1. `DocumentResolver` resolves extension/MIME metadata into one `DocumentFormat`.
2. `DocumentEngineRequest` carries that decision, source `Uri`, and display name unchanged.
3. `DocumentEngineRegistry` filters adapters by declared format, capability and current availability.
4. `DocumentEnginePolicy` sorts by descending priority and then stable engine ID.
5. An adapter may succeed, decline, or fail. Declines/failures fall through to the next selected
   adapter; after exhaustion, the last underlying exception is rethrown. With no applicable engine,
   the established `UnsupportedDocumentException` path is kept.

The current scope is the single capability `CONVERT_TO_PDF`. Do not treat OCR, PDF page rasterizing,
PDF structure editing, TTS, or spell checking as source-to-PDF engines. Their inputs, outputs and
lifecycle contracts differ.

## Registered adapters

| Stable ID | Adapter | Priority | Availability | Formats / fallback |
|---|---|---:|---|---|
| `libreoffice` | `LibreOfficeDocumentEngine` | 100 | Existing `OfficeEngine.isActive` (user setting + installed engine) | Office formats accepted by the existing Office extension gate; declines/failures fall back |
| `hmxpdf-builtin` | `BuiltInDocumentEngine` | 0 | Always available | Existing image, text, DOCX/XLSX/PPTX, ODT, and legacy DOC/XLS/PPT conversion dispatch |

The LibreOffice adapter delegates to `OfficeEngine.tryConvert`; it does not change the engine's
dynamic-feature packaging, downloader, ABI selection, cache, conversion service, isolated `:office`
process, timeout, or native runtime. The built-in adapter calls the pre-existing renderer dispatch.
No renderer implementation was moved or replaced.

`DocxEditorViewModel.exportToPdf` has an editor-specific order: try the registered LibreOffice
adapter on its edited DOCX file, then use the editor's in-memory page writer, then use the generic
converter. The targeted `tryConvertWith` registry entry lets it preserve this order without running
the generic fallback too early.

## Extension rule

Add an adapter by implementing `DocumentEngineAdapter`, declaring a stable ID, formats,
capabilities, priority and optionality, then explicitly registering it. Test selection and fallback
with `DocumentEnginePolicyTest`. Do not add reflection or dynamically execute downloaded plugin
code. The resolver remains authoritative; an adapter must not invent a format from a filename or
MIME value.

`DocumentResolver` recognizes `.odg` as an OpenDocument graphics package, including its MIME type.
This keeps the existing LibreOffice conversion path reachable through the common resolver. The
Office extension gate also includes the other Office variants already represented in the resolver;
if LibreOffice declines one, the configured fallback remains authoritative.

## Failure and safety behavior

- Optional availability is checked before execution; disabled/uninstalled engines are skipped.
- The first successful output URI wins.
- An explicit `Unsupported` result and a conversion exception both permit the next adapter.
- If all attempts fail, the last original exception type is preserved for existing preview/error
  mapping. No fake or empty output is returned.
- Unsupported/unknown formats still fail honestly.
- The registry is static, app-owned code; it is not a network plugin mechanism.

Selection and fallback policy are pure Kotlin and JVM-tested. Runtime adapter execution depends on
Android `Context`, storage providers and, for LibreOffice, its installed native bundle; those
platform flows require device testing and are not claimed as device-verified by Phase 7 CI.
