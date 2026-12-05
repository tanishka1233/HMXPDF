# 07 — Security and File Handling

This document compares declared permissions, file/URI handling, backup posture, network exposure,
and defensive mechanisms found in source. It is a source review, not a penetration test.

---

## 1. Permission comparison

### HMXPDF (main manifest)

| Permission | Notes |
|---|---|
| `CAMERA` | Document scanning |
| `READ_EXTERNAL_STORAGE` | `maxSdkVersion=32` (legacy providers) |
| `WRITE_EXTERNAL_STORAGE` | `maxSdkVersion=28` (legacy Downloads) |
| `POST_NOTIFICATIONS` | Foreground worker notifications |
| `FOREGROUND_SERVICE` | WorkManager |
| `FOREGROUND_SERVICE_DATA_SYNC` | WorkManager foreground workers |
| `INTERNET` | **Commented out** in main manifest; libraries may merge it |
| `ACCESS_NETWORK_STATE` | Commented out in main manifest |

Flavor manifests:
- `foss`: declares `INTERNET` + `ACCESS_NETWORK_STATE` + foreground service + notifications;
  `largeHeap=true` for the xz-decoded engine archive.
- `fdroid`: declares `INTERNET` + `ACCESS_NETWORK_STATE` + foreground service + notifications.

### Artefact

| Permission | Notes |
|---|---|
| `USE_BIOMETRIC` | App lock / locked notes |
| `RECORD_AUDIO` | Voice memos |
| `VIBRATE` | Haptics |
| `CAMERA` | Scan |
| `FOREGROUND_SERVICE` | Read-aloud / playback |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Read-aloud |
| `READ_PHONE_STATE` | **Removed** (`tools:node="remove"`) |
| `WRITE_EXTERNAL_STORAGE` | **Removed** |
| `READ_EXTERNAL_STORAGE` | **Removed** |
| `INTERNET` | **Not declared anywhere** |

**Comparison:** Artefact has the stronger "no network" guarantee and explicitly removes legacy
storage/phone-state permissions. HMXPDF's Play build is close to offline but its FOSS/F-Droid
builds intentionally hold INTERNET for the optional engine download and URL→PDF.

---

## 2. Backup posture

| Aspect | HMXPDF | Artefact |
|---|---|---|
| `allowBackup` | `true` | `false` |
| Backup rules | `backup_rules.xml`, `data_extraction_rules.xml` | n/a |
| Implication | App data may be included in platform/cloud backup unless excluded by rules | No platform backup of app data |

`allowBackup=true` is not inherently unsafe, but HMXPDF should audit its backup rules to ensure
document URIs, recents, signatures and settings are excluded or acceptable. Artefact's
`allowBackup=false` is the more conservative choice.

---

## 3. FileProvider exposure

### HMXPDF

- Authority: `${applicationId}.provider`
- `exported=false`, `grantUriPermissions=true`
- Paths (`file_paths.xml`):
  - `cache/scan_images/`
  - `cache/shared/`
  - `external-files-path "."`
- Used for camera capture, share/open-with copies, and preview shares.

The `external-files-path "."` is broad: it exposes the entire app-specific external files
directory through the provider (only to apps granted a URI). It should be narrowed to the specific
subdirectories actually shared.

### Artefact

- Authority: `${applicationId}.files`
- Paths:
  - `cache/share/`
  - `cache/camera/`
  - `files/notes/media/`
- Used for sharing, printing, camera capture and note media.

Artefact's paths are narrower and purpose-specific.

---

## 4. URI grants and document access

### HMXPDF

- External entry point is `QuickPreviewActivity` (exported, `taskAffinity=""`, translucent).
- It reads through the caller's URI grant, claims a **persistable** read grant when possible, and
  falls back to `LocalDocumentMirror` (a durable private copy) when recording recents.
- `DocumentActivity` is **not exported**, so other apps cannot bypass the preview.
- Expand to the full viewer creates a new intent with `ClipData` and a read grant, preserving the
  original URI; the viewer can still save back when the caller granted write.
- Share/Open-with stream a temporary FileProvider copy so the grant is not lost across apps.
- Save to Downloads never touches the original.

### Artefact

- External entry point is `QuickPreviewActivity` (exported, translucent).
- It copies the file into its own working folder immediately, then opens the copy.
- Expand passes the original URI plus the local copy to `MainActivity`; the viewer uses the copy
  if the grant cannot be re-granted.
- `requestLegacyExternalStorage="true"` on Android 10 allows broader file access; this is a
  compatibility trade-off.

**HMXPDF is more careful about preserving the caller's grant and original URI; Artefact is more
conservative by always owning a copy but uses legacy external storage on API 29.**

---

## 5. Network exposure

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Main/Play build | No INTERNET in main manifest; optional engine via Play Feature Delivery | No INTERNET |
| FOSS build | INTERNET for engine download + user URL→PDF | n/a |
| F-Droid build | INTERNET for URL→PDF only | n/a |
| WebView | Safe Browsing disabled, metrics opt-out; local content blocks external loads; URL→PDF intentionally loads user address | not applicable (no WebView-based document rendering found) |
| Engine download | Pinned URL, size + SHA-256 verification, WorkManager | n/a |
| Analytics/ads/accounts | None in the inspected default branch | None |

**Note:** the prior non-git local snapshot (backed up) contained `analytics/` and `backend/`
packages that are **not** in the inspected default branch. They are out of scope and were not
carried into the fresh clone. If those packages are intended for a future branch, they must be
reviewed separately before release.

---

## 6. Native code and process isolation

- **HMXPDF:** optional LibreOffice engine runs in a separate `:office` process
  (`OfficeEngineService`), so a native crash cannot take down the main app. The engine archive is
  verified before unpacking. The app also uses PDFBox/POI (Java) and ML Kit (Play services).
- **Artefact:** a single Rust native library (`libartefact.so`) built with `unsafe_code = "forbid"`
  and pinned dependencies. A Rust panic must be caught at the UniFFI boundary; there is no separate
  process isolation.

**HMXPDF's separate-process isolation is a meaningful stability/security advantage for the
optional engine.** Artefact's memory-safe Rust and dependency pinning are a meaningful advantage
for the core engine.

---

## 7. Secrets and signing

- **HMXPDF:** release signing from `key.properties` or `CLEARPDF_UPLOAD_*`; CI validates all four
  secrets, materializes the keystore with `umask 077`, and deletes it after use. `release-guard`
  asserts unsigned artifact tasks fail. No certificate fingerprint check in the build.
- **Artefact:** same env/property pattern plus `-Partefact.unsigned`; `checkReleaseKey` compares
  the release certificate SHA-256 to a pinned value and fails tag builds on mismatch. CI verifies
  the APK signature.

**Artefact's release-key fingerprint verification is stronger.** HMXPDF should adopt an equivalent
check (without copying code).

---

## 8. Data at rest

| Data | HMXPDF | Artefact |
|---|---|---|
| Recents | SharedPreferences JSON (`clearpdf_recents`), cap 20 | JSON file in private files, cap 100 |
| Reading position | Recents entry | Recents entry (`lastPage`, x/y/zoom) |
| Signatures | `SignatureManager` (app storage) | Drawn/typed signatures in app storage |
| Decrypted PDFs | `PdfSecurityService` temp sessions with sidecar + age cleanup | Engine handles in memory / working copies |
| Notes/media | n/a | Private `notes/` folder |
| Crash data | none | `last_crash.txt` in private files, offered for sharing |

HMXPDF's decrypt-session sidecar/age cleanup is a thoughtful touch. Artefact's crash report is
local-only and user-initiated.

---

## 9. WebView and HTML handling

- **HMXPDF:** `HtmlToPdfConverter` and `DocxWebRenderer` use WebViews. Local document content is
  blocked from external loads; URL→PDF intentionally loads the user-entered address. Safe Browsing
  is disabled and metrics opted out (a deliberate privacy choice that also removes a safety net).
- **Artefact:** no comparable WebView-based document pipeline was found; documents render in the
  Rust engine.

**Risk note:** disabling Safe Browsing increases exposure for the URL→PDF flow. Consider enabling
it for user-entered URLs while keeping metrics off, or isolating that flow in a restricted WebView.

---

## 10. Security strengths and gaps

### HMXPDF strengths
- No analytics/ads/accounts on the default branch.
- `DocumentActivity` not exported; preview is the only external entry point.
- Persistable grant + mirror fallback; careful ClipData forwarding.
- Office engine verified and process-isolated.
- Release-signing guard.

### HMXPDF gaps / review items
- `allowBackup=true`; audit backup rules.
- `external-files-path "."` is broad; narrow it.
- No release-certificate fingerprint check.
- Safe Browsing disabled globally; scope it.
- FOSS/F-Droid builds hold INTERNET; ensure only the intended flows use it.
- No app lock for sensitive documents.

### Artefact strengths
- No INTERNET permission; `allowBackup=false`.
- Narrow FileProvider paths.
- App lock via platform biometrics.
- Release certificate fingerprint verification.
- Local-only crash report.

### Artefact gaps / review items
- `requestLegacyExternalStorage=true` on API 29.
- Single-process native engine; panic containment must be verified.
- No encrypted-at-rest storage for notes/media (private app storage only).

## 11. Recommendations (detail in 09)

1. Audit and tighten HMXPDF backup rules; consider `allowBackup=false` or explicit exclusions.
2. Narrow `file_paths.xml` to the directories actually shared.
3. Add release-certificate fingerprint verification to HMXPDF's release build.
4. Scope Safe Browsing disabling to local-content WebViews only.
5. Add an optional app lock for documents/recents.
6. Keep the Office engine in its own process and verify archives on every install.
7. Document exactly which flows can use INTERNET in each flavor.

## 12. Limitations

- No dynamic analysis, fuzzing, or device testing was performed.
- Manifest-merger effects (libraries adding INTERNET) were not computed; the Play build should be
  checked with `aapt dump permissions` on a built APK.
- No cryptographic review of PDF encryption/signature code was performed.
