# Phase 3 implementation report — unified document-open contract

Status: implemented on `feature/hmxpdf-phase3-document-open-contract`; cloud CI passed. Not
merged into the default branch. Phase 4 was not started.
Date: 2026-12-06

## Scope

Phase 3 covers exactly R6 from the roadmap: unify the document-open contract across Quick
Preview, viewer routing and the Office/converter path.

Phase 2 (memory handling and Quick Preview instrumentation) was merged into the default branch
before this branch was created. Phase 3 does not change the app version, package name,
`DocumentActivity` window model, PDF/Office engines, Quick Preview layout or Liquid Glass styling.

## Baseline

- Repository: `https://github.com/tanishka1233/HMXPDF.git`
- Default branch: `release/hmxpdf-2.1.1-build`
- Default-branch tip used as the Phase 3 base: `b3e38a54e14de33b86ce236a6e79069f7bd334ce`
  (Phase 2 merge `2411583` plus the Phase 2 status note)
- Topic branch: `feature/hmxpdf-phase3-document-open-contract`
- Implementation head before this report: `c51a06f`
- App version unchanged: 2.1.1 (6)
The branch was created from the updated default branch, not from the Phase 2 topic branch.
The default branch was not force-pushed, reset or otherwise rewritten by Phase 3.

## R6 — one resolver

### New contract

`app/src/main/java/com/hmx/pdf/utils/DocumentOpenRequest.kt` adds:

- `DocumentOpenRequest` — URI, sender MIME, best-effort display name, source action and item
  count. It is the preview's `PreviewRequest` (a compatibility typealias), so the wire-level
  request type did not fork.
- `DocumentResolver.resolve(...)` — pure JVM classification returning a `ResolvedDocument` with
  one `DocumentFormat`, `DocumentStatus`, `DocumentBasis` and optional `DocumentConflict`.
- `DocumentRoute` — the existing destinations: PDF viewer, DOCX editor, spreadsheet viewer,
  image editor.
- `ResolvedDocument.mimeType` — the MIME consistent with the chosen format, so Recents, sharing
  and conversion do not carry a contradictory sender type forward.

### Precedence policy

The policy is documented in [`../DOCUMENT_OPENING.md`](../DOCUMENT_OPENING.md):

1. A concrete extension wins.
2. A known archive/binary extension (`.zip`, `.epub`, `.apk`, …) wins even when a sender
   supplies a document MIME; it is rejected rather than guessed.
3. MIME fills only an opaque or unrecognised name.
4. Generic metadata (`*/*`, `application/octet-stream`, blank, parameters) is ignored.
5. A contradiction is exposed as `DocumentConflict`; it is never silently swallowed.

`DocumentStatus` separates a recognised format (`SUPPORTED`), a known unsupported binary
(`UNSUPPORTED`) and an honest lack of signal (`UNKNOWN`). A typeless hand-off is still forwarded
to the full viewer, preserving the old external-open behaviour and its error path.

### Migration

| Caller | Change |
|---|---|
| `PreviewKindResolver` | Maps `ResolvedDocument` to `PDF/IMAGE/TEXT/OFFICE/UNSUPPORTED`; its previous extension/MIME tables were removed. |
| `PreviewIntentParser` | Uses the resolver's MIME normalisation and extension parsing; still rejects non-`content`/`file` schemes. |
| `QuickPreviewViewModel` | Resolves once with the provider's real display name and carries the effective MIME into Recents, sharing and the Open hand-off. |
| `DocsNavGraph.navigateToDocument` | Routes picker/Recents opens by `ResolvedDocument.route`; fresh URIs may take their MIME from the provider. |
| `MainActivity` | Computes the document-window start route with the same resolver. A document window accepts the hand-off even when the preview could not draw it, so "Open" still reaches the viewer's honest error. |
| `UniversalDocumentConverter` | `isPdf` and `classifySource` narrow the resolver's format to the existing converter paths. RTF keeps its text-render path; optional-engine Office packages are not sent to editors that cannot read them. |
| `DocKind` helpers | `docKindOf` and `isDocxDocument` delegate to the resolver. |
| `PreviewFileNames` | The duplicate extension→MIME table was removed; the resolver owns it. |

Compatibility helpers remain where existing UI callers use them, so this is not a flag-day
rename.

### Deliberate behaviour corrections

These follow directly from one deterministic policy and are recorded in the changelog:

- a `.jpg` sent as `application/pdf` now opens in the image editor everywhere (previously the
  preview chose PDF while the converter chose image);
- a `.docx` sent as `application/pdf` now opens in the DOCX editor everywhere;
- a `.zip` sent as `text/plain` is rejected instead of becoming a garbage text PDF;
- `.gif` routes to the image editor, matching the image preview that already existed;
- `.ods`/`.odp` no longer enter the XLSX grid, which cannot read ODF; they use the PDF
  conversion path and the optional Office engine, failing honestly when it is absent.

No new document format was claimed as supported. Password PDFs, non-seekable providers,
Recents, `ACTION_SEND`/`ACTION_SEND_MULTIPLE`, DOCX/XLSX editing, Quick Preview and Phase 2
memory handling are unchanged.

## Tests

- New `DocumentResolverTest` (15 JVM tests): agreeing metadata, extension/MIME conflicts,
  opaque URIs, missing/generic MIME, unknown extensions, known unsupported binaries, Office
  variants, viewer routes, case-insensitive names, effective MIME and compatibility helpers.
- `PreviewContractTest` adds the same conflict policy at the preview layer.
- `UniversalDocumentConverterClassifyTest` keeps its supported/rejected matrix; the old
  `.zip`-plus-`text/plain` expectation is updated because the resolver now rejects archives
  deterministically.
- Existing Quick Preview, memory-policy, DOCX, XLSX and PDF JVM tests run unchanged in CI.

The pure resolver files were also compiled and their 15 tests run locally with the Kotlin
compiler already in the Gradle cache. No APK was built on this device.

## Validation

Android build workflow runs (both `workflow_dispatch`):

| Run | Commit | Result |
|---|---|---|
| `47631793744` | `c51a06f` (implementation tip) | passed — `build` 8m, `release-guard` 1m; `release` skipped by design |
| `47632697979` | `3062702` (report commit) | passed — `build` 10m7s, `release-guard` 43s; `release` skipped by design |

The `build` job runs the JVM unit tests, Android lint, the debug APK and the instrumentation
test APK. Subsequent documentation-only commits do not change code or tests.

Device instrumentation execution was not part of this run. It remains unavailable without
optional GCP credentials, so this report does not claim any on-device result. If a cloud-device
job is skipped in a future run, it must be reported as skipped, never as passed.

## Not in Phase 3

- No merge into `release/hmxpdf-2.1.1-build`; this waits for review.
- No Phase 4 crash-report or app-lock work.
- No release tag or version bump.
