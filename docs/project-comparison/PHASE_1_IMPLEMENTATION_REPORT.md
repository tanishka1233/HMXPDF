# Phase 1 implementation report — security and release hardening

Status: implemented, validated by cloud CI, and merged into the default branch at
`ee48f84`. Not released.
Date: 2026-12-06

## Scope

Phase 1 covers exactly the three approved items:

| Item | Requirement | Result |
|---|---|---|
| R2 | Narrow FileProvider exposure and harden backup rules | Implemented |
| R3 | Pin the Gradle wrapper checksum and verify the release certificate | Implemented |
| R4 | Scope WebView Safe Browsing instead of disabling it globally | Implemented |

No Phase 2 work was included in this phase. The release tag was not modified.

## Baseline

- Repository: `https://github.com/tanishka1233/HMXPDF.git`
- Default branch: `release/hmxpdf-2.1.1-build`
- Starting commit: `2125c6d1564d503ede16987bcbba46571556c9a4`
- Topic branch: `feature/hmxpdf-phase1-security-hardening`
- App version unchanged: 2.1.1 (6); package name, minSdk, PDF engine, UI and
  Liquid Glass styling unchanged.

While Phase 1 was being implemented, the remote default branch advanced to
`423f9253` through an automated "Update release intelligence data" commit that
only changes `hmxwebsite/data/`. The Phase 1 branch is based on `2125c6d`, which
is an ancestor of `423f9253`, and none of the Phase 1 files overlap that update.
The default branch was not modified by this work.

## R2 — FileProvider and backups

### FileProvider

`app/src/main/res/xml/file_paths.xml` previously exposed
`<external-files-path path="."/>`, which made the entire app-specific external
files tree shareable. It now declares only the directories the code actually
uses:

| Declared path | Used by |
|---|---|
| `cache-path scan_images/` | document scanner captures |
| `cache-path shared/` | share, Open with, Quick Preview temporary exports |
| `cache-path edited_images/` | image editor export sheet shares |
| `external-files-path Documents/` | durable document mirror and imported PDFs |
| `external-files-path Downloads/` | legacy exports on API 28 and below |

The provider authority (`${applicationId}.provider`), `exported=false` and
`grantUriPermissions=true` are unchanged. No `files-path` or external-root path
was in use, so none was retained.

### Backup rules

Auto Backup stays enabled so ordinary preferences can be restored, but content
and metadata that should not leave the device are excluded in both rule sets:

- `external/Documents/` and `external/Downloads/` — full document copies and
  exports;
- `file/signatures/` — saved signature images;
- `file/office-home/` — the Office engine's private working directory;
- `sharedpref/clearpdf_recents.xml`, `sharedpref/clearpdf_doc_mirror.xml`,
  `sharedpref/clearpdf_page_bookmarks.xml` — recent files, durable-copy path
  map and per-document bookmarks.

`backup_rules.xml` was also corrected: the previous rules used cache paths under
`domain="file"`, which do not address the real locations. Cache and
`noBackupFilesDir` are always excluded by the platform, which already covers
decrypted PDFs, converted Office PDFs, editor checkpoints and save-recovery
journals.

`data_extraction_rules.xml` applies the same exclusions to both `<cloud-backup>`
and `<device-transfer>` for Android 12 / API 31+.

## R3 — Build and signing integrity

### R3A — release certificate fingerprint

Trust anchor: the official `HMXPDF-v2.1.1-universal.apk` release asset, which was
built from the starting commit.

- Published APK SHA-256 was verified:
  `1e72ea20c17444f95cb4ac8222078cb4191e810d337e342106f3719c85187ada`
- Certificate extracted from `META-INF/CERT.RSA` and hashed:
  `e30ab37d83b52a0fd8a15da51a0d323107043daa9ac773fa44f17968348614d3`
- Subject: `CN=Harsh maurya, OU=HMXPANEL, O=HMXPANEL, L=Mumbai,
  ST=Maharashtra, C=IN`

The public fingerprint is pinned as `hmxpdf.releaseCertSha256` in
`gradle.properties`. It is not a secret; no keystore, password or private key
material was read, printed, stored or committed.

`app/build.gradle.kts` adds the `verifyReleaseKey` task. It loads the configured
keystore, hashes the certificate for the configured alias, clears the password
buffer, and fails on a mismatch. Passwords are read from the environment or
`key.properties` only when the task runs, so the configuration cache never
serializes them. The task is attached to release `assemble`/`bundle`/`package`
tasks when release signing is configured. It does not run for debug, test or lint
tasks, and it never logs passwords or key material. The existing signing guard is
unchanged and still rejects release artifact tasks when no key is configured.

CI (`.github/workflows/android.yml`) now:

1. checks that `distributionSha256Sum` is a 64-character value;
2. compares the materialized keystore fingerprint with the pinned value before
   building;
3. runs `:app:verifyReleaseKey` with the signing secrets only in that step's
   environment.

The existing `apksigner --print-certs` APK check and the AAB debug-signature
check are retained.

### R3B — Gradle wrapper

Gradle stays at 9.3.0. `gradle/wrapper/gradle-wrapper.properties` now pins the
official checksum:

```
distributionSha256Sum=0d585f69da091fc5b2beced877feab55a3064d43b8a1d46aeb07996b0915e0e0
```

No Gradle or AGP upgrade was performed.

## R4 — WebView Safe Browsing

The global `android.webkit.WebView.EnableSafeBrowsing=false` entry was removed,
so the platform default (enabled) applies. `HtmlToPdfConverter.convertUrl`
explicitly enables `safeBrowsingEnabled` on API 26+ for user-entered URLs, the
only flow that loads remote content.

`android.webkit.WebView.MetricsOptOut=true` is retained. Offline DOCX and HTML
rendering still block network loads through `OfflineWebContent`; their behavior
is unchanged. No JavaScript, file-access or mixed-content setting was relaxed.

## Tests and validation

Added `app/src/test/java/com/hmx/pdf/security/SecurityConfigTest.kt`. It is a
plain JVM test that reads the checked-in configuration and fails if:

- FileProvider exposes `path="."` or changes its purpose-specific path set;
- the provider authority, export flag or URI-grant flag changes;
- legacy backup rules lose a sensitive exclusion;
- API 31+ cloud and device-transfer rules diverge or lose a sensitive exclusion;
- Safe Browsing is globally disabled, the URL-to-PDF WebView stops enabling it, or
  the WebView metrics opt-out is removed;
- the release certificate pin or Gradle wrapper checksum is missing or
  malformed.

It runs as part of the existing `testPlayDebugUnitTest` task, so no new test
dependency or CI job was added.

Validation performed on this device (no APK build):

- XML parse and structural checks for all three resource files and the manifest.
- YAML parse of `.github/workflows/android.yml`.
- Regex validation of both 64-hex pins.
- Re-derivation of the certificate fingerprint from the official APK.
- `sha256sum` of the official APK matched the published digest.
- Secret scan of the diff: only the local variable name `password` matched; no
  password value, key material or keystore file is present.
- `git status` reviewed before committing; the only pre-existing untracked path
  was the comparison documentation created earlier.

## Cloud CI results

The branch was pushed and the Android workflow was dispatched with
`build_signed_release=true`.

- Successful run: https://github.com/tanishka1233/HMXPDF/actions/runs/47590186402
  (commit `dcd6a4a`)
  - `build` (6m46s): wrapper checksum check, `testPlayDebugUnitTest`, `lintPlayDebug`,
    debug APK build and upload — passed.
  - `release` (9m24s): signing-secret validation, keystore fingerprint comparison,
    `:app:verifyReleaseKey`, signed release APK, signed release bundle,
    `apksigner` certificate verification, bundle not-debug check and artifact
    uploads — passed.
  - `release-guard` (36s): release and aggregate tasks reject missing signing —
    passed.
- Earlier run on `a10b7de`:
  https://github.com/tanishka1233/HMXPDF/actions/runs/47589308644
  - `build` passed, but the release job failed after the certificate match because
    Gradle's configuration cache rejected script-object references in the task
    action. Commit `dcd6a4a` passes the values as task inputs, and the rerun above
    passed every job.

The only annotations are pre-existing GitHub deprecation warnings for
`actions/checkout@v4`, `actions/setup-java@v4`, `gradle/actions/setup-gradle@v4`
and `actions/upload-artifact@v4` running on Node.js 24. They do not fail the
build and were not changed in this phase.

## Files changed

Security configuration:

- `app/src/main/res/xml/file_paths.xml`
- `app/src/main/res/xml/backup_rules.xml`
- `app/src/main/res/xml/data_extraction_rules.xml`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/hmx/pdf/util/HtmlToPdfConverter.kt`

Build and CI:

- `app/build.gradle.kts`
- `gradle.properties`
- `gradle/wrapper/gradle-wrapper.properties`
- `.github/workflows/android.yml`

Tests and documentation:

- `app/src/test/java/com/hmx/pdf/security/SecurityConfigTest.kt`
- `PRIVACY.md`
- `SECURITY.md`
- `CONTRIBUTING.md`
- `docs/BRANCHING.md`
- `docs/project-comparison/PHASE_0_APPROVAL.md`
- `docs/project-comparison/PHASE_1_IMPLEMENTATION_REPORT.md`

## Commits on the topic branch

| Commit | Message |
|---|---|
| `6b737ac` | docs: record project comparison and Phase 0 approval |
| `0709a14` | security: narrow FileProvider paths and harden backup rules |
| `02402f2` | security: verify release certificate and pin Gradle wrapper checksum |
| `0965c4c` | security: keep WebView Safe Browsing enabled for URL-to-PDF |
| `3363a6b` | test: add security configuration regression tests |
| `324c7b2` | build: resolve release keystore path at configuration time |
| `3f6d7c2` | security: expose image editor exports through FileProvider |
| `c2e2a3d` | build: read release key credentials at task execution time |
| `c55d833` | test: assert URL-to-PDF enables Safe Browsing |
| `dcd6a4a` | build: make release key verification configuration-cache compatible |
| this report | docs: record Phase 1 CI results |

## Known limitations and confirmation needed

1. The pinned certificate fingerprint was derived from the official v2.1.1
   release asset, not confirmed interactively by the owner. This is the strongest
   available trust anchor because the asset was built from the starting commit,
   but the owner should confirm it once before the next production tag. If the
   owner confirms a different key, update only `hmxpdf.releaseCertSha256` and the
   report, and re-run CI.
2. Safe Browsing is enabled through the platform default and the explicit
   per-WebView flag on API 26+. On API 23–25 there is no `safeBrowsingEnabled`
   setting; those versions use the platform default without the per-WebView
   override. This is the most granular behavior the platform supports.
3. No local APK build was run, per the device constraint. Cloud CI confirmed
   compilation, lint, JVM tests and both debug and signed-release signing checks
   in run 47590186402.

## Rollback

Revert the Phase 1 commits as a group. No data migration, schema change or
stored-format change was made, so rollback has no user-data impact. Restoring the
old `file_paths.xml` or backup rules is not recommended, because it re-opens the
exposure or backup gaps this phase closed.

## Merge

The topic branch was merged with the latest default branch at `ee48f84` with no
conflicts; the `hmxwebsite/data/` update from the default branch was preserved.
The default branch `release/hmxpdf-2.1.1-build` was fast-forwarded from
`423f9253` to `ee48f84`. Phase 2 was branched from `ee48f84`, not from the Phase 1
topic branch.

## Stop point

Phase 1 is complete, merged and CI is green. The release tag was not modified and
no release was published. Phase 2 is a separate branch and report.
