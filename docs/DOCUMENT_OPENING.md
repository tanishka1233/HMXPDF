# Document-opening contract

HMXPDF accepts documents from other apps (`ACTION_VIEW`, `ACTION_SEND`,
`ACTION_SEND_MULTIPLE`) and opens them itself. Before Phase 3, preview, the full viewer, the
converter and Recents each classified the same file independently. They now all call
`com.hmx.pdf.utils.DocumentResolver` with a `DocumentOpenRequest`; that resolver is the only
place where an extension or MIME type turns into a format, a support state and a route.

## Input

`DocumentOpenRequest(uri, mimeType, nameHint, sourceAction, itemCount)` is plain data:

- `uri` is the original `content://` or `file://` address, kept verbatim.
- `mimeType` is the sender/provider type, if any.
- `nameHint` is the provider's resolved `DISPLAY_NAME` when known.
- `sourceAction` and `itemCount` record the hand-off shape (`VIEW`, `SEND`,
  `SEND_MULTIPLE`) without changing classification.

The resolver itself performs no Android, disk or `ContentResolver` work. It is therefore
covered by ordinary JVM tests.

## Precedence policy

The policy is deterministic and is applied in this order:

1. **A concrete extension wins.** `report.docx`, `budget.xlsx`, `scan.jpg` and `notes.txt`
   are identified by their suffix even when the sender reports a different MIME type.
   This matches how the converter has always chosen its renderer and keeps preview, the full
   viewer and Recents describing the same document.
2. **Known binary/archive extensions also win.** `.zip`, `.epub`, `.apk`, `.rar`, `.7z`,
   `.exe`, `.db` and similar names are rejected instead of being reinterpreted as a PDF or
   text file when a sender mislabels them.
3. **MIME fills a genuine gap.** An opaque provider id such as
   `content://.../document/1234`, or an unrecognised extension such as `.dat`, falls back to
   the sender's MIME type.
4. **Generic metadata is ignored.** `*/*`, `application/octet-stream`,
   `binary/octet-stream`, empty values and MIME parameters do not identify a document.
5. **Contradictions are recorded, never silently swallowed.** When both sides name a
   concrete format and disagree, `ResolvedDocument.conflict` contains both claims while the
   extension still wins. The effective MIME carried into Recents and share copies follows the
   chosen format.

`DocumentStatus` distinguishes:

- `SUPPORTED` — a recognised format with an existing route;
- `UNSUPPORTED` — a known binary/archive or an explicitly unsupported MIME;
- `UNKNOWN` — no reliable signal. Preview shows its honest "not available" card; the viewer
  still receives typeless hand-offs so the existing error path is unchanged.

## Formats and routes

| Format family | Extensions | Viewer route |
|---|---|---|
| PDF | `.pdf` | PDF viewer |
| Word editor | `.docx` | DOCX editor |
| Word conversion | `.doc`, `.odt`, `.rtf` | PDF viewer (converted) |
| Other Word packages | `.docm`, `.dotx`, `.dotm`, `.dot`, `.ott` | PDF viewer (optional Office engine) |
| Spreadsheet editor | `.xlsx`, `.xls` | Spreadsheet viewer |
| Other spreadsheet packages | `.xlsm`, `.xlsb`, `.xltx`, `.xltm`, `.xlt`, `.ods`, `.ots` | PDF viewer (optional Office engine) |
| Presentation conversion | `.pptx`, `.ppt` | PDF viewer (converted) |
| Other presentation packages | `.pptm`, `.ppsx`, `.ppsm`, `.potx`, `.potm`, `.pps`, `.pot`, `.odg`, `.odp`, `.otp` | PDF viewer (optional Office engine) |
| Image | `.png`, `.jpg`, `.jpeg`, `.webp`, `.bmp`, `.gif`, `.heic` | Image editor |
| Text | `.txt`, `.csv`, `.md`, `.log` | PDF viewer (text render) |

The `*_OTHER` families are recognised Office packages, not newly invented support. When the
optional Office engine is absent they fail honestly in the preview and viewer instead of being
advertised as text or sent to an editor that cannot read them. No new format was added to the
app's supported set by Phase 3.

## Callers

- `PreviewKindResolver` maps `ResolvedDocument` to the card's
  `PDF | IMAGE | TEXT | OFFICE | UNSUPPORTED`.
- `PreviewIntentParser` uses the resolver's MIME normalisation and extension parsing.
- `QuickPreviewViewModel` resolves once with the provider's real display name and carries the
  effective MIME into Recents and the Open hand-off.
- `DocsNavGraph` routes recents and picker opens by `ResolvedDocument.route`.
- `MainActivity` computes the document-window start route with the same resolver.
- `UniversalDocumentConverter.isPdf` and `classifySource` narrow the resolver's format to the
  existing converter paths.
- `UniversalDocumentConverter.convertToPdf` passes the resolver result to the
  `DocumentEngineRegistry`; that registry selects a conversion backend without changing the
  resolved format or viewer route. Its built-in and optional LibreOffice adapters preserve the
  existing renderers and fallback order. See `DOCUMENT_ENGINE_ARCHITECTURE.md` and
  `HMXPDF_PHASE7_ENGINE_ARCHITECTURE_AUDIT.md`.

Compatibility helpers (`docKindOf`, `isDocxDocument`, `PreviewUri.extensionOf`,
`PreviewFileNames.mimeForExtension`) remain for existing UI callers but delegate to the
resolver rather than maintaining their own tables.

## Behaviour changes

These are deliberate corrections from the old independent classifiers:

- A `.jpg` sent as `application/pdf` used to preview as PDF but convert as an image. It now
  opens in the image editor everywhere, with the conflict recorded.
- A `.docx` sent as `application/pdf` used to preview as Office but could choose the PDF
  editor route. It now opens in the DOCX editor everywhere.
- A `.zip` sent as `text/plain` used to become a garbage text PDF. It is now rejected as an
  archive.
- A `.gif` now routes to the image editor, matching the image preview that already existed.
- `.ods`/`.odp` no longer land in the XLSX grid (which cannot read ODF); they use the PDF
  conversion path and the optional Office engine, with an honest failure when it is absent.

Password-protected PDFs, non-seekable providers, Recents, `ACTION_SEND`/`SEND_MULTIPLE`
hand-offs, Quick Preview behaviour, the DOCX/XLSX workflows and Phase 2 memory handling are
unchanged.
