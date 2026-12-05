# 03 — Feature Comparison

Legend: **✅ Native** = implemented in app source; **🟡 Partial** = implemented with documented
limits or a narrower path; **🔌 Optional** = available only after a user download/extra component;
**➖ Not found** = no implementation found in source.

This matrix is based on source inspection, not marketing copy. "Not found" means the capability
was not located in the inspected code; it is not a claim that it is impossible.

---

## 1. Document formats

| Capability | HMXPDF | Artefact | Notes |
|---|---|---|---|
| PDF read | ✅ `PdfRenderer` + `pdf-core` | ✅ Rust `render`/`engine` | Both support scrolling, zoom, search |
| PDF annotate (highlight/underline/strike/ink/shapes/notes) | ✅ | ✅ | |
| PDF text selection/copy | ✅ | ✅ | Artefact adds a glass magnifier |
| PDF in-document search | ✅ | ✅ | |
| PDF bookmarks | ✅ page bookmarks | ✅ bookmarks + outline | |
| PDF text editing | 🟡 `PdfTextEditor`/preview in `pdf-core`; app documents "does not reflow printed text" | ✅ glyph/word hit-testing, text-layer repair | Artefact is deeper |
| PDF forms (AcroForm fill) | ✅ | ✅ | |
| PDF form flatten | ✅ | ✅ | |
| PDF XFA forms | ➖ | ✅ `xfa` crate | |
| PDF signature stamp / reusable signature | ✅ | ✅ | |
| Certificate/digital-ID signing | ➖ | ✅ `sign` crate, PAdES | |
| Signature verification | ➖ | ✅ | |
| PDF redaction | ➖ | ✅ `redact` + `audit` (faux redaction) | |
| PDF accessibility checker/auto-tag | ➖ (TalkBack semantics only) | ✅ `a11y` 32 rules | |
| PDF compare/diff | ➖ | ✅ `compare` | |
| PDF/A preflight | ➖ | ✅ `preflight` | |
| PDF optimize/compress | ✅ | ✅ | |
| PDF encrypt/decrypt | ✅ | ✅ (`crypt`) | |
| PDF merge/split | ✅ | ✅ | |
| PDF page rotate/delete/move/extract | ✅ | ✅ | |
| PDF page numbers/watermark | ✅ | ✅ | |
| PDF → images | ✅ | ✅ | |
| Images → PDF | ✅ | ✅ | |
| Text/HTML → PDF | ✅ | ✅ | |
| PDF print | 🟡 internal WebView→PDF print adapter; no general print UI found | ✅ system print + print-ready PDF | |
| PDF attachments/sounds | ➖ | ✅ | |
| PDF JavaScript | ➖ | ✅ sandboxed `js` | |
| XFDF/FDF import/export | ➖ | ✅ `xfdf` | |

## 2. Word processing

| Capability | HMXPDF | Artefact |
|---|---|---|
| Read DOCX | ✅ | ✅ |
| Read DOC/DOT | ✅ via POI/optional engine | ✅ |
| Read ODT/RTF/TXT/Markdown | ✅ (RTF/TXT/ODT view) | ✅ |
| Edit DOCX rich text | ✅ | ✅ |
| Tables | ✅ | ✅ |
| Headers/footers | ✅ | ✅ |
| Comments | ✅ | ✅ |
| Track changes review | ✅ | ✅ |
| Find/replace | ✅ | ✅ |
| Spell check | ✅ offline | ✅ (via engine tools) |
| Read aloud | ✅ Android TTS | ✅ `ReadAloudService` |
| Save DOCX | ✅ | ✅ |
| Export DOCX→PDF | ✅ | ✅ |
| Export to ODT/RTF/HTML/MD/TXT | 🟡 (view/convert paths; broad export not confirmed) | ✅ |
| DOCX→HTML/Word/RTF export from PDF | ➖ | ✅ `export` crate |

## 3. Spreadsheets

| Capability | HMXPDF | Artefact |
|---|---|---|
| Read XLSX | ✅ | ✅ |
| Read XLS/XLSB/ODS/CSV/TSV | 🟡 view only (XLS view; CSV/TXT) | ✅ |
| Edit cells | ✅ XLSX only | ✅ |
| Formulas recalculate | ➖ (documented) | ✅ GridCraft engine |
| Styling/borders/rows/columns | ✅ | ✅ |
| Frozen panes/sheet tabs | 🟡 (grid) | ✅ |
| Find/undo | ✅ (find in editor) | ✅ |
| Save XLSX/CSV | ✅ XLSX | ✅ |
| Export to PDF | 🟡 | ✅ |

## 4. Presentations

| Capability | HMXPDF | Artefact |
|---|---|---|
| Read PPTX | ✅ | ✅ |
| Read PPT | ✅ (text) | ✅ (text) |
| Render slides | ✅ in-house `PptxRenderer` | ✅ DeckCraft |
| Present mode | ➖ | ✅ |
| Edit slides | ➖ (documented view/export) | ➖ (view/export) |
| Export to PDF | ✅ | ✅ |

## 5. Images

| Capability | HMXPDF | Artefact |
|---|---|---|
| Crop/rotate/straighten/perspective | ✅ | ✅ crop/rotate |
| Colour/tone/filters | ✅ GPUImage | ✅ LightCraft develop |
| Draw/text/watermark | ✅ | ✅ |
| Background removal | ✅ ML Kit (Play services) | ➖ |
| Image → PDF | ✅ | ✅ |
| Photo notes | ➖ | ✅ |

## 6. Capture / OCR

| Capability | HMXPDF | Artefact |
|---|---|---|
| Document scan (multi-page) | ✅ ML Kit Document Scanner | ✅ camera scan |
| On-device OCR | ✅ ML Kit + Tesseract fallback | ✅ bundled `ocrs` models |
| Searchable PDF text layer | ✅ `ocr-core` stamper | ✅ `ocr` crate |
| Image-only PDF OCR | ✅ | ✅ |

## 7. Knowledge / personal features

| Capability | HMXPDF | Artefact |
|---|---|---|
| Notes | ➖ | ✅ text/list/voice/photo notes |
| To-do / shopping lists | ➖ | ✅ + Quick Todo tile/relay |
| Voice memos + waveform | ➖ | ✅ |
| Mind maps (OPML/Excalidraw) | ➖ | ✅ |
| Folders / desk pages | ➖ | ✅ |
| "Thought of the day" | ➖ | ✅ |
| Home-screen widgets | ➖ | ✅ recent/starred/note/todo |
| App lock (biometric) | ➖ | ✅ |
| On-device crash report file | ➖ | ✅ |

## 8. Quick Preview

| Capability | HMXPDF | Artefact |
|---|---|---|
| Translucent card over caller | ✅ | ✅ |
| Drag to close / open | ✅ | ✅ |
| Multi-page lazy rendering | ✅ explicit viewport + eviction | ✅ shared viewer canvas |
| Office preview | ✅ via converter / optional engine | ✅ via Rust engine |
| Image / text / Markdown / mind-map preview | 🟡 image/text; Markdown as text; no mind map | ✅ image/Markdown/OPML |
| Password prompt in card | ✅ | ✅ |
| Share / Save / Open with | ✅ | ✅ |
| Records to Recent Files | ✅ durable URI + mirror fallback | ✅ working-copy folder |
| Preview toggle in settings | ✅ | ✅ |
| Cross-window blur | ✅ API 31+ best effort | ✅ API 31+ best effort |

## 9. Platform / distribution

| Capability | HMXPDF | Artefact |
|---|---|---|
| Min Android | 23 (6.0) | 29 (10) |
| Google Play flavor | ✅ | ➖ (sideload/F-Droid) |
| FOSS/F-Droid flavor | ✅ | ✅ (F-Droid-style) |
| Optional downloaded engine | ✅ LibreOffice | ➖ (engine bundled) |
| No INTERNET permission | 🟡 Play main manifest comments it out; FOSS/F-Droid declare it | ✅ no INTERNET anywhere |
| ABI-split APKs | ✅ | ✅ |
| Universal APK | ✅ | ✅ |
| Store metadata (fastlane) | ✅ | ✅ |
| Localization | ✅ `locales_config`; multiple `values-*` | ✅ 9+ languages incl. RTL |

## 10. Summary

- **HMXPDF leads** in breadth of one-tap PDF utilities, image editing/background removal, scan
  workflow, optional-engine packaging, and lower Android support.
- **Artefact leads** in PDF depth (text editing, signatures, redaction, accessibility, preflight,
  compare, forms/XFA), Office fidelity and round-trip editing, and personal/knowledge features.
- **Both** implement Quick Preview well; HMXPDF's is more defensive about provider/file-size edge
  cases, Artefact's is more integrated with its engine and supports more preview formats.

## 11. Limitations of this comparison

- No device execution: UI behaviour and real-world rendering fidelity are **Unverified**.
- Some HMXPDF export paths (e.g., DOCX→ODT/HTML) are implemented for import/view or via conversion
  but were not exhaustively traced; entries marked 🟡 should be confirmed before being promised.
- Artefact engine capabilities are inferred from crate sources, tool registration and tests; not
  every tool was executed.
