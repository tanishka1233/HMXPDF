# PDF feature architecture

HMXPDF keeps PDF byte-level work in the `:pdf-core` Android library, separate from Compose UI and
viewer state. The app passes document bytes/paths and normalized page coordinates into focused
services; services return reports or verified output bytes. The inspector UI is an adapter over
those services, not the owner of PDF parsing or mutation.

## Phase 6 services

| Capability | Service | Contract |
|---|---|---|
| Signature verification | `PdfSignatureVerifier` | Read-only CMS/byte-range integrity, trust, certificate validity and embedded-CRL status |
| Accessibility | `PdfAccessibilityChecker` | Read-only static findings; separate metadata-only repair |
| Redaction | `PdfRedactor` | Surgical content removal, metadata scrubbing, reopen/rescan before output |
| Text edits | `PdfTextEditor` | Content-stream glyph removal and text insertion with explicit unsupported cases |

`DocumentInspectorSheet` in the app presents signature, accessibility and redaction workflows.
`PdfViewerViewModel` owns document loading and output-file handoff. The core services are kept
independent of UI state so their behavior can be tested against generated PDF bytes.

## Safety properties

- Inspection and signature verification do not write to the source.
- Signature integrity is distinct from certificate trust; inability to establish trust is never
  rendered as a trusted identity.
- Redaction never returns a partially successful output. An unsafe/unremovable selection yields an
  error and no output bytes.
- A black redaction mark is drawn only after underlying content removal succeeds.
- Accessibility repair changes only metadata that can be populated safely. It does not fabricate
  document structure or alternative text.
- File and byte entry points enforce a bounded input size before parsing.

## JVM resource setup

PDFBox-Android's font metrics and lookup tables are packaged as Android assets for application
runtime. JVM unit tests do not have an Android `AssetManager`, so the corresponding Apache-2.0
AFM, glyph-list and Liberation Sans resources are copied to `pdf-core/src/test/resources`. They
are test resources only and are not included in the application package.

See `HMXPDF_PHASE6_IMPLEMENTATION_REPORT.md` for coverage, validation evidence, and known
limitations.
