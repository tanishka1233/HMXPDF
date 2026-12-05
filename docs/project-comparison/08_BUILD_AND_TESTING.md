# 08 — Build and Testing

This document compares build systems, toolchains, CI, test suites and reproducibility. No build was
executed locally.

---

## 1. Build system overview

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Build tool | Gradle (Kotlin DSL), wrapper | Gradle (Kotlin DSL), wrapper + custom Rust tasks |
| JDK | 17 | 21 (CI), 17 source/target |
| Android Gradle Plugin | 9.x (per README/version catalog) | current (per version catalog) |
| Kotlin | 2.3 | current (Compose plugin) |
| Compose | 1.10 | Compose BOM + Material 3 Expressive |
| Native build | none (optional prebuilt LibreOffice) | Rust via `cargo ndk`, UniFFI bindgen |
| NDK | not required | `29.0.14206865` |
| Rust | none | 1.95, edition 2024, `unsafe_code = "forbid"` |
| Min SDK | 23 | 29 |
| Compile/target SDK | 36 | 37 |
| Modules | `:app`, `:pdf-core`, `:ocr-core`, `:backdrop`, `:office_engine` | `:app`, `:backdrop` (+ Rust workspace) |
| Flavors | `play`, `foss`, `fdroid` | debug/release/fast; ABI via `-Partefact.abis` |
| ABI splits | yes (not bundles/F-Droid) | yes (one APK per ABI + universal) |

## 2. HMXPDF build details

- `gradle.properties`: `-Xmx2048m`, configuration cache, build cache, non-transitive R.
- `app/build.gradle.kts`:
  - Reads `key.properties` / `CLEARPDF_UPLOAD_*`.
  - Fails release artifact tasks when signing is missing.
  - `debug` uses R8 with `proguard-debug.pro` (POI/D8 workaround).
  - `release` minifies/shrinks; `vcsInfo.include=false`.
  - `fdroid` derives `versionCode = 10 * base + abiIndex + 1`.
  - ABI splits enabled except bundles/F-Droid.
  - Lint baseline checked in.
- `office_engine`:
  - `PrepareOfficeEngineBinaries` downloads pinned LibreOffice-Lite archives, verifies size and
    SHA-256, unpacks into generated jniLibs/assets.
  - Only runs for Play bundle builds or `-PofficeEngine.fetch=true`.
- Tests:
  - `./gradlew testPlayDebugUnitTest :pdf-core:test :ocr-core:test`
  - `./gradlew lintPlayDebug`
  - `./gradlew assemblePlayDebug`

### Test inventory

| Suite | Count |
|---|---:|
| `app/src/test` `@Test` | 457 |
| `pdf-core/src/test` `@Test` | 23 |
| `app/src/androidTest` `@Test` | 3 |
| Test LOC (`app/src/test`) | ~7,834 |

Coverage focus: DOCX model/writer/layout/tables/comments/revisions, XLSX writer/refs/colors/
Devanagari, preview contract/paging/recents, save recovery, autosave, editor checkpoints, security
session startup, PDF export overlays, share formats, viewport transforms, spell check.

## 3. Artefact build details

- `android/gradle.properties`: `-Xmx3072m`, parallel, caching; `artefact.abis`,
  `artefact.version`, `artefact.versionCode`, `artefact.releaseCertSha256`.
- `app/build.gradle.kts`:
  - Custom `CargoNdkBuild`, `UniffiBindgen`, `EngineAssets`, `LucideIconsTask`, `OcrModels`.
  - Deterministic versionCode from version + ABI.
  - `checkReleaseKey` verifies the certificate SHA-256; tag builds fail on mismatch.
  - `debug` has `.debug` suffix and pseudo-locales; `fast` is a non-debuggable release-like build.
  - Reproducibility: no VCS info, no dependency metadata, no baseline profiles in release, Rust
    path remapping.
- `engine/`:
  - Cargo workspace, 32 crates + mobile + bindgen.
  - `cargo test -p artefact-mobile` runs engine tests.
  - CI runs `cargo fmt --check`, `cargo clippy -D warnings`, `cargo test`.

### Test inventory

| Suite | Count |
|---|---:|
| Kotlin `android/app/src/test` `@Test` | 87 |
| Rust `#[test]`/`#[tokio::test]` | ~3,309 |
| Rust source LOC (first-party) | ~226,247 (crates + mobile; ~445,249 incl. vendor) |
| Android Kotlin LOC | ~49,617 |

Coverage focus: PDF parsing/rendering/editing, forms, XFA, signatures, redaction, accessibility,
OCR, optimize, preflight, organize, print, JavaScript, Office engines, image pipeline, plus Kotlin
UI logic tests (comment list, edit lists, geometry, page order, scan session, shapes, signatures,
two-page/outline, markdown save, etc.).

## 4. CI comparison

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Workflows | `android.yml`, `cloud-device-tests.yml`, `release-intelligence.yml` | `ci.yml`, `release.yml` |
| PR checks | JVM tests, lint, debug build | Rust fmt/clippy/test, Android build + unit tests |
| Release | signed APKs on tag/dispatch/trusted branch; `release-guard` | signed per-ABI APKs on tag; certificate check |
| Gradle pinning | uses `gradle/actions/setup-gradle`; wrapper present | downloads pinned Gradle and verifies SHA-256 |
| Device tests | optional cloud Device Run; skipped with notice when unconfigured | none in CI |
| Reproducibility checks | not explicit | Rust remap, no VCS metadata, no baseline profiles |
| Secrets | `release` environment with required reviewers | repo/environment secrets; tag version must match |

HMXPDF's CI is broader in device-test intent and has an explicit signing-guard job. Artefact's CI
is stronger on toolchain pinning and release-key verification.

## 5. How to build (reference only — not executed)

### HMXPDF

```bash
./gradlew assemblePlayDebug
./gradlew testPlayDebugUnitTest :pdf-core:test :ocr-core:test
./gradlew lintPlayDebug
# signed release needs key.properties or CLEARPDF_UPLOAD_* env vars
./gradlew assemblePlayRelease
```

### Artefact

```bash
cd android
./gradlew installDebug -Partefact.abis=arm64-v8a
./gradlew assembleRelease
cd ../engine
cargo test -p artefact-mobile
```

Artefact requires Rust, cargo-ndk, the pinned NDK and Android SDK 37. HMXPDF requires only the
Android SDK/JDK.

## 6. Reproducibility

| Mechanism | HMXPDF | Artefact |
|---|---|---|
| Wrapper checksum | wrapper present; CI does not verify a checksum explicitly | CI downloads and SHA-256-verifies the pinned Gradle |
| VCS metadata in APK | disabled in release | disabled |
| Dependency metadata | disabled | disabled |
| Baseline profiles | not addressed | removed from release for reproducibility |
| Native path remapping | n/a | Rust `--remap-path-prefix` |
| Release key verification | signing guard only | certificate SHA-256 check |

## 7. Build risks

**HMXPDF**
- Large single-module app and very large UI files slow incremental builds and review.
- POI/D8 workaround couples debug dexing to R8.
- Optional engine download is a build/runtime network dependency for Play bundles.
- No wrapper checksum verification in CI.

**Artefact**
- Rust release builds are expensive; a full multi-ABI build is slow and memory-hungry.
- Pinned git dependencies mean network access and revision availability are required.
- NDK/Rust toolchain drift can break builds.
- Generated bindings must match the UniFFI version exactly.

## 8. Testing gaps

- Neither app has comprehensive instrumentation coverage in the inspected tree; HMXPDF has one
  smoke test, Artefact none found.
- HMXPDF's preview has JVM tests; Artefact's preview does not.
- HMXPDF's Office engine download/install has JVM tests for state mapping and error handling but
  not an end-to-end download test.
- Artefact's Rust suite is extensive but the Android UI layer is lightly tested.
- No performance or memory regression tests in either app.

## 9. Recommendations (detail in 09)

1. HMXPDF: verify the Gradle wrapper checksum in CI.
2. HMXPDF: add release-certificate fingerprint verification.
3. HMXPDF: add preview/viewer instrumentation tests for provider URIs and rotation.
4. HMXPDF: add a bounded end-to-end Office engine install test (mock server).
5. Artefact (reference only): its Rust test discipline is a model, not code to copy.
6. Both: add a small performance smoke test for large PDFs and images.

## 10. Limitations

- No local build or test run was performed (prohibited on this device).
- Test counts are source-level `@Test`/`#[test]` occurrences, not executed results.
- CI status is taken from workflow definitions and previously recorded runs, not re-run here.
