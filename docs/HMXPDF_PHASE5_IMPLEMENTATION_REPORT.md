# HMXPDF Phase 5 — UI Code Modularization Report

**Scope:** integrate the verified Phase 4 branch into the real remote default branch, then split
three oversized UI screens into focused source files without changing how HMXPDF looks or behaves.
**Mode:** source organization only. No screen was redesigned, no design token was retuned, no
dependency or module was added, and Phase 5 was **not** merged, tagged or released.

**Date:** 2026-12-07

| Item | Value |
| --- | --- |
| Repository | `https://github.com/tanishka1233/HMXPDF.git` |
| Remote default branch | `release/hmxpdf-2.1.1-build` (discovered, not assumed) |
| Default-branch tip after Phase 4 integration | `6b687e9b4e7741a8aab5d5fc119a8ed96a8981f9` |
| Phase 5 branch | `feature/hmxpdf-phase5-ui-modularization` |
| Phase 5 base commit | `6b687e9b4e7741a8aab5d5fc119a8ed96a8981f9` |
| Application ID / namespace | `com.hmx.pdf` (unchanged) |
| `minSdk` / `compileSdk` / `targetSdk` | 23 / 36 / 36 (unchanged) |
| Merge / tag / release for Phase 5 | None |

> **Honesty statement.** No Android device or emulator was attached, and no Android SDK is installed
> in this environment. Everything described as verified below was verified by reading the real
> source, comparing moved declarations, and watching GitHub Actions compile the app. Visual
> comparison, biometric/PIN unlock, rotation, process-death recovery, Quick Preview and
> external-intent behaviour were **not executed on a device** and are not claimed as passing.

---

## 1. Phase 4 integration into the real default branch

### 1.1 Default branch discovery

The default branch was read from the remote rather than assumed:

- `git remote show origin` reported `HEAD branch: release/hmxpdf-2.1.1-build`.
- `origin/HEAD` pointed at the same branch.
- `main` was not treated as the integration target.

### 1.2 Integration method

Phase 4 was integrated with a normal merge commit, preserving all of its history:

| Item | Value |
| --- | --- |
| Pull request | `#1` — “Merge Phase 4 local crash diagnostics and app lock” |
| Merge commit | `6b687e9b4e7741a8aab5d5fc119a8ed96a8981f9` |
| First parent (default branch) | `b27adb0f757d1f5cb2c5dcebd6b219a8d9108c8b` |
| Second parent (Phase 4) | `a962e4e4f798ed5624f0038878d3dda6d2bd51fe` |
| Merge timestamp | 2026-12-07 10:15:09 UTC |
| Merge tree vs `a962e4e` | Identical (`git diff a962e4e 6b687e9` is empty) |

No force-push, reset, rebase or squash was used. The twelve Phase 4 commits remain reachable from
the default branch. Phase 4 CI was trusted at `8f0f2da` (run `47793088658`, green) and again at
`be9487f` (run `47794667096`, green); the commits after the green code commit touched only
`CHANGELOG.md` and `docs/HMXPDF_PHASE4_VERIFICATION_REPORT.md`.

### 1.3 Post-merge verification of the default branch

| Check | Result |
| --- | --- |
| Android build workflow, run `47798254903` | Success (JVM tests, lint, debug APK, instrumentation APK compilation, release guard) |
| Cloud device tests workflow, run `47798254905` | APK build/config success; cloud instrumentation job **skipped** because GCP/DDP secrets are absent |
| Phase 3 symbols present on default branch | `DocumentOpenRequest`, `DocumentResolverTest` |
| Phase 4 symbols present on default branch | `CrashDiagnostics`, `AppLockGate`, `UnlockTrace` |

The skipped cloud job is **not** a device pass; it is recorded as not run.

---

## 2. Phase 5 branch

`feature/hmxpdf-phase5-ui-modularization` was created from the verified default-branch merge commit
`6b687e9`, not from the Phase 4 feature branch. Phase 4 and Phase 5 commits are separate.

| SHA | Commit |
| --- | --- |
| `15560c9` | `docs: add the Phase 5 UI modularization audit` |
| `3d1a67c` | `refactor(ui): split the Home screen into focused source files` |
| `cb07966` | `refactor(preview): split Quick Preview into focused source files` |
| `a3541d2` | `refactor(settings): split Settings into components, glass tuning and credits` |

Each refactor is its own commit. Diffs were reviewed before pushing, and no commit was made on the
default branch during Phase 5.

---

## 3. What moved

All new files stay in the existing package (`com.hmx.pdf.ui.screen` or `com.hmx.pdf.preview`).
Keeping the package stable avoided a mass import rewrite. Declarations became `internal` where the
screen consumes them; helpers used only inside a new file stayed `private`.

### 3.1 Home — `HomeScreen.kt` 1 388 → 629 lines

| File | Lines | Contents |
| --- | ---: | --- |
| `HomeScreen.kt` | 629 | Screen entrance, scaffold, recents state, list composition, long-press menu, tour callout, filter state, file-information dialog |
| `HomeHero.kt` | 118 | `HomeHeroCard`, `OnDeviceBadge` |
| `HomeLaunchpad.kt` | 178 | `HomeLaunchpad`, private `FormatMark` |
| `HomeRecentsMenu.kt` | 110 | `RecentsFilterMenu` |
| `HomeRecentRow.kt` | 407 | `RecentRow`, swipe thresholds, `armProgress`, `swipeRed`, `RowMetrics` |
| `HomeStyle.kt` | 37 | `TabBarClearance`, `Transition<Boolean>.glassFade` |
| `HomeFormatters.kt` | 75 | `InfoRow`, `formatTimestamp`, `formatFileSize`, `kindVisual` |

### 3.2 Quick Preview — `QuickPreviewScreen.kt` 919 → 470 lines

| File | Lines | Contents |
| --- | ---: | --- |
| `QuickPreviewScreen.kt` | 470 | Enter/exit animation, glass state, drag-to-dismiss, zoom gesture hand-off, composition |
| `PreviewPageList.kt` | 156 | `PagedPreviewBody`, private `PreviewPage` |
| `PreviewHeader.kt` | 85 | `Header` |
| `PreviewChrome.kt` | 100 | `PreviewMenu`, `FloatingOpenAction`, private `MenuRow` |
| `PreviewBodies.kt` | 98 | `LoadingBody`, `TextBody`, `ProblemBody` |
| `PreviewVisuals.kt` | 142 | `TypeGlyph`, `Glyph`, `glyphFor`, `typeLabelFor`, `metaLine`, `BitmapLuminance` |

### 3.3 Settings — `SettingsScreen.kt` 1 126 → 724 lines

| File | Lines | Contents |
| --- | ---: | --- |
| `SettingsScreen.kt` | 724 | Screen state, settings list, app-lock and diagnostics sections, sub-page switch, callbacks |
| `SettingsComponents.kt` | 175 | `SettingsNavRow`, `sectionFade`, `SettingsSection`, `SettingsSectionHeader`, `SettingsDivider`, `SettingsToggleRow` |
| `SettingsGlassTuning.kt` | 235 | `GlassTuningPage`, private `MotionTuningSection` |
| `SettingsCredits.kt` | 79 | `openExternalLink`, `Credit`, `OpenSourceCredits`, `LicenseItem` |

`SettingsStaggerStepMs` became `internal` so the extracted `sectionFade` keeps the exact same 20 ms
cascade delay.

### 3.4 Shared brand font token

`SourGummyFontFamily` (Home) and `LockBrandFont` (app lock) wrapped the same two font resources with
the same weights. They were replaced by one `internal val BrandFontFamily` in
`ui/theme/HmxTypography.kt`. The family, weights and rendered output are identical; `AppLockGate`
changed only that import/reference, with no layout change.

---

## 4. Verification

### 4.1 Per-area CI

Each area was pushed and compiled in the cloud before the next area was committed.

| Area | Code commit | Android build run | Result |
| --- | --- | --- | --- |
| Home | `3d1a67c` | `47832746873` | Success |
| Quick Preview | `cb07966` | `47840423533` | Success |
| Settings | `a3541d2` | `47842873236` | Success |

The Android build workflow runs JVM unit tests, Android lint, the debug APK build, instrumentation
APK compilation and the release guard. A successful debug APK build is the primary proof that every
moved symbol, import and visibility change resolves.

### 4.2 Diff discipline

- **Settings:** the normalized multiset of non-blank, non-import lines across the four files is
  exactly the original 962 lines; nothing was dropped or duplicated.
- **Home:** extracted with a deterministic byte-slice move; composables keep their parameters,
  callbacks, modifiers, animation specs, keys and layout.
- **Quick Preview:** extracted with the same move discipline; the enter/exit animation, glass state,
  zoom gesture hand-off, page keys and callbacks stay in `QuickPreviewScreen.kt`.
- No expression, animation spec, spacing value, colour, typography, icon, navigation route or
  behaviour was edited during the moves.

### 4.3 Not performed

- Physical-device visual comparison of the three refactored screens.
- Biometric and device-credential unlock.
- Rotation and process-death checks.
- Quick Preview and external-document-intent checks on a device.
- Cloud device tests (the job is skipped without GCP/DDP configuration).

These remain open device-verification items; this report does not claim them as passing.

---

## 5. Guardrails observed

- Default branch discovered and preserved; no force-push, reset, rebase or squash.
- Phase 4 integrated first and verified before Phase 5 started.
- Phase 5 branch based on the latest verified default branch, not the Phase 4 branch.
- Package `com.hmx.pdf`, HMXPDF branding, Liquid Glass design, tokens, blur/transparency,
  animations, dark mode, accessibility and reduced-motion behaviour preserved.
- No new framework, dependency, module or build configuration.
- No APK built locally, no release tag, no APK publication, no automatic merge of Phase 5.
- Phase 5 stops here; Phase 6 was not started.

## 6. Final branch verification

The complete Phase 5 branch was compiled once more after the documentation commit. The result is
recorded below with the exact commit and run so it can be checked independently.

| Item | Value |
| --- | --- |
| Final branch commit | `51ad59a` (documentation on top of code commit `a3541d2`) |
| Final branch run | `47845606543` |
| Result | Success (JVM tests, lint, debug APK, instrumentation APK compilation, release guard) |

The run above compiled the same application sources as `a3541d2`; the final commit only adds this
report, the audit alignment, the changelog entry and the architecture note. No source file changed
after the Settings run `47842873236`.
