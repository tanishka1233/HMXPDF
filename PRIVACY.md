# Privacy notes

HMXPDF is an offline-capable Android document app. It has no account system,
in-app advertising, analytics SDK, or crash-reporting service. Document
operations run on the device, and there is no HMXPDF server for uploading user
files or extracted text.

## Network use

Network access is limited to features that need it:

- **Optional Office engine.** In the FOSS build, you can choose to download the
  LibreOffice-based engine from a pinned GitHub release in Settings. HMXPDF checks
  the expected archive size and SHA-256 before installing it. The engine converts
  documents locally in an isolated app process.
- **Web address to PDF.** The FOSS build can load a web address you enter and
  render the page as a PDF. This sends normal requests to that website and any
  page resources it loads. The request goes to the address you chose, not to an
  HMXPDF document-processing server.
- **Google Play services components.** The document scanner is provided by Google
  Play services. Background removal uses ML Kit subject segmentation, whose model
  may be delivered by Google Play services. Google manages those service and model
  downloads; document processing remains on-device.
- **Application manifests.** The main manifest does not declare the `INTERNET`
  permission; the FOSS flavor adds it for the two user-initiated features above,
  and bundled libraries may contribute permissions during manifest merging. The
  optional Office engine is downloaded by the app in the `play` and `foss` builds;
  the `fdroid` build does not offer it. See [NOTICE](NOTICE) and the dependency
  manifests for details.

Converting local HTML, rendering DOCX content, OCR, spreadsheet editing, image
tools, and PDF operations use local content. The WebViews used for local HTML and
DOCX rendering block external network loads; URL-to-PDF intentionally loads the
address you enter. Safe Browsing stays enabled for that user-entered URL flow so
the platform can warn about known malicious pages; WebView metrics remain opted
out.

## Files and permissions

Files are opened and saved through Android's document picker or HMXPDF's export
flow. Recent-file entries are stored locally and can be removed from the home
screen. HMXPDF does not intentionally send selected documents or their extracted
contents to a server controlled by the project.

When another app is given temporary access to a file, HMXPDF uses a FileProvider
that exposes only purpose-specific directories: scan captures, share/preview and
image-editor exports, and the app-specific external `Documents/` and `Downloads/`
subtrees used by durable document copies and legacy exports. The provider is not
exported and grants access per intent.

Android permissions are requested for features that need them:

- **Camera** for scanning and document capture.
- **Storage read access** (Android 12 and below) for opening files you select.
- **Storage write access** (Android 9 and below) for saving exports.
- **Notifications** and a **data-sync foreground service** for long operations such
  as engine installation.

Device and Android-version availability can affect individual features.

## Local crash diagnostics

HMXPDF can keep a small diagnostic report when the app closes unexpectedly or
hits an internal problem it cannot recover from. Reports are written to private
app storage under `files/crash-reports/`, limited to 20 reports and 30 days, and
de-duplicated by a fingerprint of the failure. Before writing, HMXPDF removes
document URIs, absolute file paths, bare or quoted document names, e-mail
addresses, token-like values and long identifiers.

The next launch may ask whether to keep a fatal report. Both **Cancel** and
**Send Now** close the prompt and keep the report in private storage; **Send
Now** is the explicit confirmation that the local copy is saved. Only the
Settings delete action (or the 20-report / 30-day limit) removes reports.
Nothing is uploaded, mailed or sent to an HMXPDF server. Settings shows how
many reports are stored and can delete all of them.

## Optional app lock

App lock is off by default. When you enable it, HMXPDF asks Android for the
device's biometric or screen-lock credential before showing the main app, a
document window or Quick Preview. The app locks as soon as its last window
stops, so reopening it from Recents or through another app's document intent
asks again; rotating the device does not. HMXPDF never receives, stores or transmits a
fingerprint, face template or device credential; Android owns the prompt and only
returns whether authentication succeeded. If the device no longer has any usable
authentication method, the app skips the lock for that session instead of locking
you out.

## Backups

HMXPDF keeps Android Auto Backup enabled so ordinary preferences (theme, language,
Quick Preview, save location) can be restored. It explicitly excludes data that is
user content or document metadata:

- full document copies and exports under the app-specific external `Documents/` and
  `Downloads/` directories;
- saved signature images (`files/signatures/`);
- the Office engine's private home directory (`files/office-home/`);
- local crash reports (`files/crash-reports/`);
- Recent Files metadata (`clearpdf_recents.xml`), the durable-copy path map
  (`clearpdf_doc_mirror.xml`), and per-document page bookmarks
  (`clearpdf_page_bookmarks.xml`).

Decrypted PDFs, converted Office PDFs, share/preview copies, editor checkpoints and
save-recovery journals live in Android's cache or no-backup directories, which the
platform never backs up. The same exclusions apply to legacy backups (Android 11
and below) and to API 31+ cloud and device-to-device transfers.

## Scanning and OCR

Paper scanning uses Google ML Kit Document Scanner through Google Play services.
Background removal uses ML Kit subject segmentation; Google Play services may
provide its model. OCR for scanned or image-only PDF pages uses bundled on-device
ML Kit text recognition with a Tesseract fallback. These components process
content on-device and do not send document contents to an HMXPDF server.

## Children and accounts

HMXPDF has no accounts, profiles, or social features, and collects no personal
information itself.

## Project infrastructure

This section describes repository and website tooling, not the Android app.

- **Release metrics.** A scheduled GitHub Actions workflow reads the public
  GitHub Releases API and commits aggregate asset download counters (release tag,
  asset name, size, digest, count, and one cumulative snapshot per day). These are
  request counts, not users or installs. No per-download event, cookie, device
  identifier, or app-side beacon is used.
- **Website dashboard.** The static site reads that committed JSON from its own
  origin. Website analytics are not enabled.
- **Optional cloud tests.** An opt-in workflow can run debug APKs and generated
  test fixtures on Google Cloud device tests. It never uploads user documents or
  signing secrets.

The app’s own network use, permissions, and on-device processing described above
are unchanged. Full detail:
[docs/release-intelligence/PRIVACY_AND_DATA_FLOW.md](docs/release-intelligence/PRIVACY_AND_DATA_FLOW.md).

## Reporting a concern

Do not attach private documents, personal information, access tokens, or signing
keys to public issues. For a suspected vulnerability, use the private reporting
process in [SECURITY.md](SECURITY.md). For other privacy questions, open an issue
that describes the concern without including sensitive content.
