# HMXPDF Phase 4 — local crash diagnostics and optional app lock

## Verdict

**Implemented and CI-verified on a feature branch; not merged.** The branch is intentionally
**not** merged into the default branch and no release artifact, tag or issue was produced.

- Branch: `feature/hmxpdf-phase4-crash-diagnostics-app-lock`
- Verified code commit: `ba36eae` (adds the missing translations on top of `0c98e63`)
- Base: `b27adb0f757d1f5cb2c5dcebd6b219a8d9108c8b` (verified Phase 3 merge on
  `release/hmxpdf-2.1.1-build`)
- CI run: <https://github.com/tanishka1233/HMXPDF/actions/runs/47762796951>
  (`workflow_dispatch`, `build_signed_release=false`) — `build` and `release-guard` both passed.
- Scope: R7 local crash diagnostics, R8 optional app lock, tests and documentation.

## R7 — local crash diagnostics

### Behaviour

- `HmxApplication` installs `CrashDiagnostics` as the process uncaught-exception handler before any
  Activity starts. A fatal crash is written to private storage, then the previously installed
  platform handler runs so the normal system crash flow is unchanged.
- Reports live under `files/crash-reports/` as one JSON file per failure fingerprint.
- A report is sanitized before it reaches disk: document URIs, absolute paths, e-mail addresses,
  token-like `key=value` values, UUIDs, long hex identifiers and quoted document names are
  redacted. Exception types, class names and line numbers are kept.
- The store is bounded to **20 reports / 30 days**, de-duplicates by a SHA-256 fingerprint with an
  occurrence count, writes through a temporary file + rename, and deletes unreadable or corrupt
  files instead of failing a launch.
- A fatal report is offered on the **next launch**, never from the process that died. The prompt has
  exactly two actions: `Cancel` (dismiss, keep the saved report) and `Send Now` (confirm the local
  save). Both are local-only; nothing is uploaded, mailed or sent to a server. Only Settings (or
  retention) removes reports.
- Recoverable internal failures use the same store: an unexpected Quick Preview error
  (`PreviewFailureKind.OTHER`) and an unexpected PDF-open error that is not `IOException`,
  `SecurityException`, `OutOfMemoryError` or cancellation.
- Settings shows the saved report count and can delete every report.
- `files/crash-reports/` is excluded from legacy and API 31+ backups.

### Key files

- `app/src/main/java/com/hmx/pdf/HmxApplication.kt`
- `app/src/main/java/com/hmx/pdf/diagnostics/CrashReport.kt`
- `app/src/main/java/com/hmx/pdf/diagnostics/CrashSanitizer.kt`
- `app/src/main/java/com/hmx/pdf/diagnostics/CrashReportStore.kt`
- `app/src/main/java/com/hmx/pdf/diagnostics/CrashDiagnostics.kt`
- `app/src/main/java/com/hmx/pdf/diagnostics/CrashReportPrompt.kt`
- `app/src/main/java/com/hmx/pdf/preview/QuickPreviewViewModel.kt`
- `app/src/main/java/com/hmx/pdf/ui/viewmodel/PdfViewerViewModel.kt`
- `app/src/main/java/com/hmx/pdf/ui/DocsApp.kt`
- `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt`
- `app/src/main/res/xml/backup_rules.xml`
- `app/src/main/res/xml/data_extraction_rules.xml`

## R8 — optional app lock

### Behaviour

- Off by default. `AppSettingsManager` stores only the on/off flag; HMXPDF never stores a
  biometric, face template or device credential.
- Authentication is delegated to AndroidX `BiometricPrompt`. Device-credential fallback is offered
  where the platform supports it (API 30+ allows weak biometrics + device credential together;
  API 23–29 uses `setDeviceCredentialAllowed`).
- `AppLockGate` wraps the real content of MainActivity (and therefore DocumentActivity) and
  QuickPreviewActivity. While locked, an opaque lock screen replaces the content, so an external
  document intent cannot draw a document behind a translucent prompt.
- `AppLockSession` keeps the process unlocked across the app's own Activities and locks as soon as
  the last one stops. A configuration change is excluded so rotation does not demand a second
  authentication. The setting is watched live, so enabling it locks the current screen immediately.
- If no usable authenticator exists, the session is unlocked for that run instead of trapping the
  user; the user is told why.

### Key files

- `app/src/main/java/com/hmx/pdf/security/AppLockSession.kt`
- `app/src/main/java/com/hmx/pdf/security/AppLockAuthenticator.kt`
- `app/src/main/java/com/hmx/pdf/security/AppLockGate.kt`
- `app/src/main/java/com/hmx/pdf/MainActivity.kt`
- `app/src/main/java/com/hmx/pdf/preview/QuickPreviewActivity.kt`
- `app/src/main/java/com/hmx/pdf/data/repository/Preferences.kt`
- `app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt`
- `gradle/libs.versions.toml`, `app/build.gradle.kts` (`androidx.biometric:biometric:1.2.0-alpha05`)

## Tests

JVM tests added:

- `app/src/test/java/com/hmx/pdf/diagnostics/CrashReportStoreTest.kt` — sanitizer redaction,
  fingerprint stability, de-duplication, acknowledgement vs deletion, corrupt-file handling,
  capacity bound, age retention, atomic writes and on-disk sanitization.
- `app/src/test/java/com/hmx/pdf/security/AppLockSessionTest.kt` — starts locked, moving between the
  app's own Activities, immediate lock when the last Activity stops, warm-process reopen,
  configuration-change preservation and explicit lock.

## Verification

| Check | Status |
| --- | --- |
| JVM unit tests (`testPlayDebugUnitTest`, `:pdf-core:test`, `:ocr-core:test`) | **Passed** in CI run 47762796951 |
| Android lint (`lintPlayDebug`) | **Passed** in CI run 47762796951 |
| Debug compilation (`assemblePlayDebug`) | **Passed** in CI run 47762796951 |
| Instrumentation APK compilation (`assemblePlayDebugAndroidTest`) | **Passed** in CI run 47762796951 |
| Release guard | **Passed** in CI run 47762796951 |
| On-device / cloud device execution | **Skipped** — no cloud credentials configured; not a pass |

An earlier run of the same workflow (`47759108416`) failed only on lint `MissingTranslation` for the
19 new user-facing strings; `ba36eae` adds the `ar/es/it/pt/ru` translations (and the `pt-BR`
overlay) and the re-run passed. The local JVM pre-check also compiled the pure-JVM diagnostics and
app-lock sources plus their tests with the Kotlin compiler and ran them through JUnit 4.13.2
(`OK (16 tests)`).

This report-only commit follows the verified code commit; the feature branch is not merged, and no
device/cloud execution was performed.

An independent verification pass later found and fixed two behavioural defects (`Cancel` deleting
the only saved crash report, and a 30-second app-lock grace period that allowed a warm process to
reopen content without authenticating), added a DEBUG-only controlled crash trigger, and re-ran CI
successfully. See `docs/HMXPDF_PHASE4_VERIFICATION_REPORT.md` for the current evidence and the
device-testing limitation.


## Explicit non-goals

- No merge into the default branch.
- No release tag, APK publication or Phase 5 work.
- No GitHub Issue, remote crash reporting, Supabase, e-mail, analytics or report uploads.
- No Artefact source copied or imported.
