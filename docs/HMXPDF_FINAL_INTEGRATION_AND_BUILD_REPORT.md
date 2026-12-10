# HMXPDF Final Integration and Build Report

**Date:** 2026-12-10  
**Repository:** `tanishka1233/HMXPDF`  
**Verified default branch:** `release/hmxpdf-2.1.1-build`  
**Application ID / namespace:** `com.hmx.pdf` (unchanged)

## Executive summary

Phase 5, Phase 6, Phase 7, and the Office Engine installer fix were integrated into GitHub's actual
remote default branch in dependency order using normal merge commits. Feature branch history was
preserved. Phase 4 had already been integrated before this sequence. The remote default tip after
the installer-fix merge is `01b81dbe4fdb120fee438cd6943ac80c42833919` (PR #5 merge commit).

No force-push, reset, rebase, branch deletion, release tag, public release, or APK publication was
performed. APKs referenced below are GitHub Actions artifacts; they are not distributed releases.
No local APK build, Android Studio, emulator, or physical-device run was performed.

## Integration record

| Order | Change | Pull request | Feature head | Default merge commit | Post-merge verification |
|---|---|---:|---|---|---|
| 1 | Phase 5 UI code modularization | #2 | `a6de3ee` | `d3d0d4e43ad9374f0aa90cd5df8cad1e5915c611` | Remote default contained the PR head |
| 2 | Phase 6 advanced PDF tools and fail-closed redaction fixes | #3 | `e1ac6d36afdbe7f84dca8ceed12d1ea3cee5e9e1` | `05c06fb77c7ba38d67cb9ebfb239ae5f8e3f6603` | Remote default contained the PR head |
| 3 | Phase 7 pluggable document-conversion engines | [#4](https://github.com/tanishka1233/HMXPDF/pull/4) | `e4e8540dff39983a76e1bc75e7f4235357f8a33a` | `507ea55bf87bb83c1c1b570ff5898c3de449f6d7` | Remote default contained the PR head |
| 4 | Office Engine installer resource/extraction fix | [#5](https://github.com/tanishka1233/HMXPDF/pull/5) | `0a77a4a84e40fb4d6cc964b8e010e3a86df20e51` | `01b81dbe4fdb120fee438cd6943ac80c42833919` | Remote default contained the PR head |

All four pull requests used normal merge commits and retained their source branches. Phase 6 review
added fail-closed scan handling and malformed-stream regression tests before integration. Phase 7
and installer-fix changes were reviewed for routing/fallback preservation, archive verification,
path containment, decoder/resource budgeting, cancellation, and transactional installation.

## Cloud CI and artifact validation

PR checks on the updated Phase 7 tip passed JVM tests, Android lint, debug and instrumentation APK
compilation, and the release guard. PR #5 checks on the installer-fix tip likewise passed JVM tests,
lint, debug/instrumentation APK compilation, and the release guard. The PR cloud-device jobs were
skipped because required Google Cloud credentials were not configured; skipped is not a device-test
pass. For the final default-tip cloud-device run, debug/instrumentation APK construction and configuration
resolution passed, but actual device execution and the aggregate report were skipped for the same missing
GCP configuration.

The first post-merge Android workflow on default tip `507ea55bf87bb83c1c1b570ff5898c3de449f6d7`
(run `48587237084`) had its ordinary `build` and release-guard jobs pass, but its signed-candidate
release job failed during Gradle dependency resolution with Maven Central HTTP 429 responses. This
was an external rate-limit failure in `:app:verifyReleaseKey` configuration, not a reported source
or signing-certificate error. The final-tip rerun on
`01b81dbe4fdb120fee438cd6943ac80c42833919` passed all Android build, release-guard, and signed
release-artifact jobs.

### Final default-tip workflow results

| Workflow | Run | Result | Notes |
|---|---:|---|---|
| Android build | [`48589581439`](https://github.com/tanishka1233/HMXPDF/actions/runs/48589581439) | Passed | JVM tests, lint, debug/instrumentation APK builds, release guard, signed APK/AAB build, and signing checks |
| Cloud device tests | [`48589581343`](https://github.com/tanishka1233/HMXPDF/actions/runs/48589581343) | APK/config pass; device jobs skipped | GCP credentials are not configured; not a device-test pass |

### Uploaded artifact inspection

Artifacts were downloaded from the successful final-tip CI run and inspected locally (this was artifact
inspection, not a local build). Both GitHub artifact uploads were private CI artifacts; no GitHub
release or public APK publication occurred.

- `hmx-pdf-release-apk`: five Play release APK variants (arm64-v8a, armeabi-v7a, universal, x86,
  x86_64). Each reports package `com.hmx.pdf`, version name `2.1.1`, version code `6`, and passed
  `apksigner verify`. Each signer SHA-256 is
  `e30ab37d83b52a0fd8a15da51a0d323107043daa9ac773fa44f17968348614d3`, matching the repository's
  pinned certificate. The universal APK is 87,050,181 bytes; SHA-256
  `5ff7ed758b64aebfa23fefedccf44920ede10247910d7822e64c3f709924ecd8`.
- `hmx-pdf-release-bundle`: `app-play-release.aab`, 53,243,652 bytes. `jarsigner -verify` reported
  `jar verified`; `keytool -printcert -jarfile` reported the same SHA-256 certificate fingerprint.
  SHA-256: `d01ef3b49d7b44e438b8a0935851bce2077647362f5bf81382d07dc6369abcfb`.
- `hmx-pdf-debug-apk`: five debug APK variants; all report `com.hmx.pdf`, version `2.1.1` / code
  `6`, and the standard Android Debug signer.
- `cloud-test-apks` from run `48589581343`: `app-universal-debug.apk` has package/version
  `com.hmx.pdf` / `2.1.1` / `6` and the Android Debug signer; `app-debug-androidTest.apk` has test
  package `com.hmx.pdf.test` and the Android Debug signer. These artifacts compiled and were
  uploaded, but the instrumentation APK was not executed on a device.

## Scope summary

- **Phase 5:** modularized existing Home, Quick Preview, and Settings UI source without intending a
  visual redesign.
- **Phase 6:** signature integrity/trust reporting, static accessibility findings and safe metadata
  repair, fail-closed true PDF redaction, and text insertion/editing. Redaction scan failures now fail
  closed rather than being represented as empty scan results.
- **Phase 7:** static deterministic conversion-engine registry and adapter contract, preserving the
  built-in renderer, optional LibreOffice route, and DOCX editor fallback ordering.
- **Office Engine installer fix:** archive-derived per-ABI decoder budgets, independent heap/RAM/
  storage checks, pinned archive verification, bounded/cancellable streaming extraction, and
  transactional install/pointer switching that preserves the active engine on failure.

## Limitations

No physical device or emulator was available. The cloud-device workflow skipped instrumentation
execution without GCP credentials. Consequently, UI rendering and interaction, native LibreOffice
conversion/installation on affected devices, OEM/ABI-specific memory behavior, and end-to-end
PDF/Office operations on actual Android devices remain unverified. JVM tests, static analysis, APK
compilation, CI signing checks, and artifact metadata do not substitute for device testing.

## Supporting reports

- `docs/HMXPDF_PHASE5_IMPLEMENTATION_REPORT.md`
- `docs/HMXPDF_PHASE6_IMPLEMENTATION_REPORT.md`
- `docs/HMXPDF_PHASE7_IMPLEMENTATION_REPORT.md`
- `docs/HMXPDF_PHASE7_ENGINE_ARCHITECTURE_AUDIT.md`
- `docs/HMXPDF_OFFICE_ENGINE_INSTALL_FAILURE_REPORT.md`
- `docs/HMXPDF_PHASE6_7_FINAL_AUDIT.md`
