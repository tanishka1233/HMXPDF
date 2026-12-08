# HMXPDF Phase 6 — Advanced PDF capabilities

**Date:** 2026-12-08  
**Branch:** `feature/hmxpdf-phase6-advanced-pdf`  
**Base:** Phase 5 commit `a6de3ee`  
**Implementation tip validated by CI:** `9c270d1`  
**Application ID / namespace:** `com.hmx.pdf` (unchanged)

Phase 6 adds digital-signature verification, static PDF accessibility inspection, content-removing
redaction, and PDF text insertion/editing. The feature branch is not merged, tagged, or released.
The default branch remains `release/hmxpdf-2.1.1-build`; no local APK build or release publication
was performed.

## Implemented

### Digital signatures

`pdf-core/.../signature/PdfSignatureVerifier.kt` reads PDF signature dictionaries and validates
detached CMS signatures over their declared byte ranges. It reports cryptographic integrity
separately from certificate trust, certificate validity, and embedded-CRL revocation. Trust anchors
default to the platform trust store; callers/tests may supply anchors explicitly. It performs no
network fetch and does not modify the PDF. A self-signed certificate explicitly supplied as an
anchor is trusted; an untrusted but intact signature is not described as a verified identity.

### Accessibility inspection

`pdf-core/.../accessibility/PdfAccessibilityChecker.kt` checks title/language metadata, tagged
structure, figures and alternate text, tables, form descriptions, scanned-image pages, and related
structure findings. Findings include severity, category, page and applicable WCAG references. Only
safe metadata changes are automatic; structure, reading order, and missing alternate text are
reported for human remediation. The document inspector exposes the report and metadata fixes.

### True redaction

`pdf-core/.../redact/PdfRedactor.kt` removes matching text glyphs from content streams and touching
annotations, placed images, and thumbnails; it scrubs document metadata and other configured
document-level stores. A black rectangle is only the final visual mark, not the removal mechanism.
The output is reopened and checked before being returned. If selected text or an overlapping image
inside a reusable Form XObject cannot be surgically removed, the operation fails closed and returns
no output bytes. Inline images are handled as the single `BI` operator emitted by PDFBox's parser.

The Liquid Glass document-inspector sheet provides redaction search, match selection, output
creation and opening the verified copy.

### PDF text editing

The existing `PdfTextEditor`'s content-stream editing is retained and audited, rather than replaced
with a raster-only substitute. Phase 6 exposes insertion of actual text using reusable fonts and
the existing safe image fallback. Glyph removal is shared with true redaction. Unsupported glyph
forms and rotated-page insertion limitations are reported rather than silently claiming a full
edit.

## Tests and validation

Focused JVM tests generate and inspect PDF bytes:

- Signature tests create and cryptographically sign a PDF, check trusted/untrusted separation, and
  tamper with bytes in the signed document body.
- Accessibility tests exercise missing metadata/structure, metadata repair, invalid language tags,
  figure alternate text, and XMP titles.
- Redaction tests verify secret text and metadata are absent after saving, unrelated text remains,
  inline-image operators are removed, and invalid areas produce no bytes.
- Text insertion and Bidi tests exercise generated output and text behavior.

PDFBox-Android ordinarily loads its AFM, glyph-list, and fallback-font resources through Android's
`AssetManager`. The same Apache-2.0 resources are included only under
`pdf-core/src/test/resources/` so ordinary JVM tests can execute without changing app packaging.
Their origin and test-only use are recorded in `THIRD_PARTY_NOTICES.md`.

GitHub Actions Android workflow **run `48044420118`** completed successfully at commit
`9c270d15bf4ec44ae84d2da408e800696d73a733`:

| CI check | Result |
|---|---|
| Release guard | Passed |
| JVM unit tests (`testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test`) | Passed |
| Android lint (`lintPlayDebug`) | Passed |
| Debug APK build | Passed |
| Instrumentation-test APK compilation | Passed |
| Release publication | Skipped; not requested |

The debug artifact was produced by cloud CI only. It was not installed or published.

## Limitations and unperformed checks

- No Android device or emulator was available. The inspector UI, visual behavior, rotation, large
  documents, Android certificate-store behavior, and interaction with external PDF readers were
  not device-tested.
- The cloud device-instrumentation job was not run; its required GCP/DDP credentials are absent.
- Certificate revocation is only determined from CRLs embedded in the signed PDF. No OCSP/CRL
  network lookup is performed; absence of evidence remains `UNKNOWN`.
- Static accessibility checks do not certify WCAG/PDF/UA conformance and cannot infer reading order
  or author meaningful alternate text.
- Redaction intentionally fails closed for content it cannot surgically remove; it does not
  guarantee removal of every visual coincidence or external copy/version of the source.
- PDF text insertion on rotated pages is not supported by the current insertion path.

## Branch and release guardrails

All Phase 6 changes are on `feature/hmxpdf-phase6-advanced-pdf`, based on the verified Phase 5 tip.
No Phase 6 commit was made to the default branch. There was no merge, force-push, reset, branch
deletion, tag, signed release build, or APK publication.
