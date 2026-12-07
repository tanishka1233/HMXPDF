# HMXPDF Phase 4 — Independent Verification Report

**Scope:** local crash diagnostics and the optional app lock added in Phase 4.
**Mode:** independent verification of the existing feature branch, followed by narrowly scoped
fixes for defects found during the audit. Phase 4 was **not** merged, tagged or released.

**Date:** 2026-12-07

| Item | Value |
| --- | --- |
| Repository | `https://github.com/tanishka1233/HMXPDF.git` |
| Branch | `feature/hmxpdf-phase4-crash-diagnostics-app-lock` |
| Baseline commit at audit start | `96037dc` (matched `origin` and a clean working tree) |
| Verified commit (CI) | `dd4892e26adf6813f38e3095a5a17987fd694feb` |
| Application ID / namespace | `com.hmx.pdf` (unchanged) |
| `minSdk` / `compileSdk` / `targetSdk` | 23 / 36 / 36 |
| Remote default branch | `release/hmxpdf-2.1.1-build` at `b27adb0f757d1f5cb2c5dcebd6b219a8d9108c8b` (untouched) |
| Safety checkpoint | `checkpoint/phase4-before-verification-96037dc` at `96037dc` (local only) |

> **Honesty statement.** No Android device or emulator was attached (`adb devices` was empty) and no
> Android SDK is installed in this environment. Every "code-review" result below comes from reading
> the real source, the existing tests and the AndroidX bytecode; every "CI" result comes from the
> GitHub Actions run linked below. Biometric prompts, the crash dialog and app-lock lifecycle
> transitions were **not executed on a device** and are explicitly marked as such.

---

## 1. Repository and branch integrity

- Remote and branch were confirmed with `git remote -v`, `git fetch`, `git status -sb` and
  `git rev-parse` before any edit.
- The baseline `96037dc` was clean and identical to `origin/feature/...`.
- Nothing was force-pushed, reset or rebased. No commit was made on the default branch.
- A local safety checkpoint branch was created before changes:
  `checkpoint/phase4-before-verification-96037dc`.
- The package (`com.hmx.pdf`), architecture (Compose UI, `DocsApp`, `AppLockGate`, diagnostics
  package), branding and existing features were preserved. No screen was redesigned.

### Commits produced by this verification

| SHA | Message |
| --- | --- |
| `39efedb` | `fix(diagnostics): keep crash reports on Cancel and acknowledge off the UI thread` |
| `9598308` | `fix(security): lock as soon as the last HMXPDF window stops` |
| `c0b0793` | `test(debug): add a debug-only controlled crash trigger` |
| `dd4892e` | `docs: align Phase 4 privacy and app-lock text with verification fixes` |

All four commits are pushed to the feature branch only.

---

## 2. Crash diagnostics — behavioural audit

### 2.1 Capture and storage

| Requirement | Source evidence | Result |
| --- | --- | --- |
| Capture fatal exceptions before any Activity starts | `HmxApplication.onCreate()` → `CrashDiagnostics.install()`; the handler wraps the previously installed handler | Confirmed by review |
| Write a sanitized report to private storage | `CrashDiagnostics.build()` → `CrashSanitizer` → `CrashReportStore.save()` | Confirmed by review + JVM tests |
| Storage location | `File(context.applicationContext.filesDir, "crash-reports")`, i.e. `/data/user/0/com.hmx.pdf/files/crash-reports/crash-<sha256>.json` | Confirmed |
| Atomic write | temporary `.tmp` file + rename, with copy fallback (`CrashReportStore.writeAtomically`) | JVM test `writesAreAtomicAndLeaveNoTemporaryFile` |
| Survive process death | report is a file written synchronously from the crashing process | Code review; **not executed on a device** |
| Detect on the next launch | `CrashReportPromptHost` loads `CrashDiagnostics.pending()` on first composition | Code review |
| Visible prompt | hosted by `DocsApp` (liquid-glass host) and `QuickPreviewActivity` (platform dialog) | Code review; **UI not executed** |
| De-duplication | SHA-256 fingerprint of kind + type + message + leading frames; one file per fingerprint, occurrence counter capped at 99 | JVM test `savingTheSameFailureUpdatesOneReport` |
| Recovery from corruption | unreadable/partial JSON is deleted and skipped during `all()` | JVM test `corruptFilesRemovedInsteadOfBreakingTheStore` |
| Retention | 20 reports / 30 days, pruned on every save and at startup | JVM tests `capacityIsBounded`, `retentionRemovesOldReports` |
| No network / upload | the `diagnostics` package imports no network API and has no upload path; `files/crash-reports/` is excluded from both backup rule files | Code review + backup XML review |

`CrashReportStore` sanitizes once more inside `save()` (`CrashSanitizer.sanitizeReport`), so a report
constructed by another caller cannot bypass redaction.

### 2.2 Defect found and fixed: `Cancel` destroyed the only local copy

The baseline prompt deleted the report on `Cancel` (`CrashDiagnostics.discard`). That contradicted
the required contract: the report is already saved locally and `Cancel` must keep it.

Fixed in `39efedb`:

- `Cancel` and `Send Now` both call `CrashDiagnostics.acknowledge(...)`; the report stays on disk
  and is marked `acknowledged = true`.
- `Send Now` is the explicit "local save confirmed" action; `Cancel` is a quiet dismissal. Neither
  uploads or deletes.
- The only removal paths are the Settings delete action and the 20-report / 30-day retention.
- The acknowledgement is file I/O, so it now runs on `Dispatchers.IO` inside a `NonCancellable`
  block instead of on the main thread; the dialog closes immediately while the write completes.
- `CrashDiagnostics.acknowledge/discard/clear` publish a revision bump, so a prompt that is already
  on screen reloads (for example after Settings clears the reports) instead of showing stale data.

Regression tests added in `CrashReportStoreTest`:
`cancellingThePromptKeepsTheReportAvailableLocally` and
`sanitizerRemovesBareDocumentNamesButKeepsClassNames`.

### 2.3 Defect found and fixed: unquoted document names survived sanitization

The baseline sanitizer redacted quoted document names, URIs and paths, but a message such as
`Could not open Secret Merged Report.pdf` kept the document name. A new `bareDocumentNamePattern`
redacts bare names while deliberately excluding `.` and `/` from the name body, so
`com.hmx.pdf.Foo.bar(Foo.kt:12)` and other package/class text in a stack trace are preserved. A
dedicated test asserts both halves of that rule.

### 2.4 DEBUG-only controlled crash trigger

`c0b0793` adds `app/src/debug/java/com/hmx/pdf/debug/CrashTestActivity.kt` and a debug-only manifest
entry:

```
adb shell am start -n com.hmx.pdf/.debug.CrashTestActivity --es mode fatal
adb shell am start -n com.hmx.pdf/.debug.CrashTestActivity --es mode recoverable
```

- `fatal` throws on the main thread so the real uncaught-exception path writes the report and the
  process dies; the prompt appears on the next launch.
- `recoverable` records a report without killing the app.
- It never opens, reads or modifies a user document.
- It lives in `src/debug` and is declared only in `src/debug/AndroidManifest.xml`, so neither the
  class nor the manifest entry can appear in a release APK.
- It cannot loop: the fatal path dies once, and repeated invocations de-duplicate by fingerprint.

### 2.5 Dialog behaviour

| Action | Result (code + JVM tests) | Device execution |
| --- | --- | --- |
| `Cancel` | Prompt closes, report stays in `files/crash-reports/`, marked acknowledged, not shown again | Not executed |
| `Send Now` | Prompt closes, same local save confirmed, marked acknowledged | Not executed |
| Scrim tap / back | Dismisses the same way as `Cancel`, report kept | Not executed |

The dialog exposes exactly the two strings `Cancel` and `Send Now` (`crash_report_cancel`,
`crash_report_send_now`); no third action exists.

Known interaction, unchanged: while the Phase 4 onboarding tour or "What's New" screen is showing,
the prompt is suppressed (`enabled = false`) so it never stacks on those flows. It appears as soon
as the app reaches a normal route.

---

## 3. App lock — root cause and fixes

### 3.1 Root cause

The baseline `AppLockSession` remembered an unlock for the life of the process and only re-locked
after a **30-second grace period** (`DEFAULT_GRACE_MS`). A warm process could therefore be reopened
from Recents, or receive an external document intent, within 30 seconds and show content without
authentication. That is a real bypass of the lock, not a cosmetic timing choice.

Two secondary defects compounded it in `AppLockGate`:

1. The started-Activity counter was incremented only while the setting was **enabled**. If the user
   enabled the lock during a session that started with it off, the later `ON_STOP` was not paired,
   the session stayed `unlocked`, and the next foreground return bypassed the prompt.
2. The setting was re-read only on `ON_START`, with a comment that it would take effect "the next
   time the app comes back". Enabling it in Settings did not lock the current screen, so the switch
   appeared to do nothing until a restart.

A third, lower-risk issue was in `AppLockAuthenticator.canAuthenticate`: on API 30+ it queried only
the combined `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` authenticator set, while on older releases it
accepted a secure keyguard. Some OEM builds report the combined query as unavailable on PIN-only
devices, which could disable the Settings switch or make the gate fall open even though the device
credential prompt would have worked.

### 3.2 Fixes (`9598308`)

- Removed the grace grant. The session is unlocked only while at least one HMXPDF Activity is
  started. The **last** `onStop` clears the unlock immediately.
- A configuration change is passed as `lockWhenLast = false`, so rotating the device (or a theme
  recreation) does not demand a second authentication. The Activity is recreated, not backgrounded.
- Every gated Activity is tracked even when the lock is disabled, so enabling it mid-session is
  paired with a later stop and cannot leave a stale unlock behind.
- `AppLockGate` now registers a `SharedPreferences` listener for `app_lock`. Enabling the switch
  locks the current screen immediately and starts the prompt; disabling it releases the lock without
  waiting for a restart.
- `canAuthenticate` now accepts a secure keyguard on every API level, and only uses the
  `BIOMETRIC_WEAK` query for biometrics. `KEY_APP_LOCK` was made `internal` so the gate and the
  repository share one key.
- The state machine is still pure JVM and covered by `AppLockSessionTest`.

### 3.3 Biometric implementation audit

| Requirement | Evidence | Result |
| --- | --- | --- |
| AndroidX `BiometricPrompt` (no custom biometric UI) | `AppLockAuthenticator` constructs `androidx.biometric.BiometricPrompt` with the host `FragmentActivity` | Confirmed by review |
| Device-credential fallback where supported | API 30+: `setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)`; API 23–29: `setDeviceCredentialAllowed(true)` (support-library Keyguard fallback) | Confirmed by review + bytecode inspection |
| No stored biometrics or credentials | only the boolean `app_lock` preference exists; the app receives only success/cancel/error | Confirmed |
| Failed / cancelled authentication denies access | `Cancelled` leaves `unlocked = false` and the opaque lock screen visible; `Error` keeps the lock screen and shows a message | Confirmed by review |
| No authentication loop | the prompt runs once per `enabled/unlocked/attempt` change; retry is user-initiated; an unavailable device unlocks once with a toast instead of re-prompting | Confirmed by review |
| Graceful unsupported device | Settings disables enabling the lock when `canAuthenticate` is false; an already-enabled lock fails open for that session with a toast rather than trapping the user | Confirmed by review |
| Off by default | `getAppLockEnabled` defaults to `false`; the manual setting stores only a boolean | Confirmed |
| Authenticate on launch and after backgrounding | gate composes an opaque lock screen before `content()` and prompts in a `LaunchedEffect` | Confirmed by review; **not executed on a device** |

Because no device was available, the actual prompt appearance, fingerprint success/failure, PIN
fallback, cancel behaviour and OEM differences were **not** executed. They are code and library
findings only.

---

## 4. Quick Preview, external intents, navigation and recreation

| Path | Behaviour | Result |
| --- | --- | --- |
| `QuickPreviewActivity` (exported) | its entire `setContent` tree, including the crash prompt, is wrapped in `AppLockGate`; content is not composed while locked | No bypass found |
| Quick Preview disabled | forwards to `DocumentActivity` before `setContent`; `DocumentActivity` is itself gated, so the document still cannot appear unlocked | No bypass found |
| `DocumentActivity` (non-exported) | subclass of `MainActivity`; same gate | No bypass found |
| External document intent | `MainActivity` forwards to `DocumentActivity`, which is gated; the exported `QuickPreviewActivity` is gated | No bypass found |
| Quick Preview → full document | the started-Activity counter stays above zero, so an already-unlocked move does not re-prompt | Intended |
| Rotation / theme recreation | explicitly excluded from locking; the session unlock survives | Intended |
| Process recreation after death | a new process starts locked (`unlocked = false`) | Intended |
| Back from the lock screen | closes the window instead of revealing content | Code review |

The preview still loads page data in the background while locked (the ViewModel is created before
the gate). Nothing is drawn, but this is noted in "remaining risks" for completeness.

---

## 5. Tests added / changed

| File | Change |
| --- | --- |
| `app/src/test/java/com/hmx/pdf/diagnostics/CrashReportStoreTest.kt` | new `sanitizerRemovesBareDocumentNamesButKeepsClassNames`; new `cancellingThePromptKeepsTheReportAvailableLocally` (acknowledged report remains on disk and is deleted only explicitly) |
| `app/src/test/java/com/hmx/pdf/security/AppLockSessionTest.kt` | rewritten for the no-grace model: starts locked, unlock survives moving between the app's own Activities, immediate lock when the last Activity stops, warm-process reopen is locked, last-of-two lock, configuration-change preservation, explicit lock |

A local pure-JVM pre-check compiled `CrashReport`, `CrashSanitizer`, `CrashReportStore`,
`AppLockSession` and both test classes with the Kotlin compiler and ran them with JUnit 4.13.2:
**`OK (20 tests)`**. The Android/Compose half (`CrashReportPrompt`, `AppLockGate`,
`AppLockAuthenticator`, `CrashDiagnostics`, the debug fixture) was compiled and linted by CI, not
locally, because no Android SDK is installed here.

---

## 6. Automated verification (GitHub Actions)

**Run:** [Android build #47779117322](https://github.com/tanishka1233/HMXPDF/actions/runs/47779117322)
on `feature/hmxpdf-phase4-crash-diagnostics-app-lock` at `dd4892e...`, dispatched with
`build_signed_release=false`. Overall conclusion: **success**.

| Job / step | Result |
| --- | --- |
| `build` → Verify Gradle wrapper checksum is pinned | Passed |
| `build` → Run JVM unit tests (`testPlayDebugUnitTest :pdf-core:test :ocr-core:test`) | Passed (`BUILD SUCCESSFUL in 3m 13s`) |
| `build` → Run Android lint (`lintPlayDebug`) | Passed (`BUILD SUCCESSFUL`; 0 new errors — pre-existing debt is filtered by `lint-baseline.xml`; 29 warnings / 4 hints do not fail the gate) |
| `build` → Build debug APK (`assemblePlayDebug`) | Passed |
| `build` → Build instrumentation test APK (`assemblePlayDebugAndroidTest`) | Passed |
| `build` → Upload debug APK | Passed |
| `release-guard` → "Release and aggregate tasks must reject missing signing" | Passed (four expected `BUILD FAILED` probes) |
| `release` job | Skipped by design (`build_signed_release=false`; no artifact publication) |

The debug build in CI includes the new `CrashTestActivity` and the debug manifest, so both compile
and merge correctly. Release absence is structural (`src/debug` is not part of a release variant)
and was not exercised because no release artifact was requested.

---

## 7. Limitations — device testing not performed

The following were **not** executed and are not claimed as passing:

- Fatal crash → process death → next-launch prompt on a real device.
- `Cancel` / `Send Now` tap behaviour in the actual dialog.
- `BiometricPrompt` success, failure, lockout, cancellation and PIN/pattern/password fallback.
- Re-lock timing when pressing Home, Recents, opening another app, rotating, or receiving an
  external `VIEW`/`SEND` intent.
- Quick Preview over another app under the lock.
- OEM-specific behaviour of `canAuthenticate` and device-credential fallback.

No physical device or emulator was attached, and no local Android SDK is available. All device-only
items above are marked "code review" wherever they appear in this report.

---

## 8. Remaining bugs and residual risks

1. **Crash prompt is deferred during onboarding / What's New.** A pending report is not shown until
   the app reaches a normal route. This is intentional (the prompt must not stack on the tour), but
   it means the prompt is not literally the first frame of a fresh install.
2. **Cross-process store locking.** The `:office` process installs its own handler and writes to the
   same `files/crash-reports/` directory. Writes are atomic and de-duplicated by fingerprint, but
   the in-memory lock is per-process, so two simultaneous writes for the same fingerprint can lose
   an occurrence increment. A cross-process file lock was not added; the safety property (a valid
   report is never corrupted) is preserved by the atomic write.
3. **Fail-open on an unsupported device.** If a device loses its screen lock after the setting was
   enabled, the gate unlocks that session and shows a toast. This is deliberate graceful handling,
   but it means the lock is not enforceable on a device with no authenticator.
4. **Recents thumbnail.** The lock protects the app surfaces, but Android's task snapshot of the
   last unlocked frame can still be visible in Recents after backgrounding. `FLAG_SECURE` is not
   applied (it would also block user screenshots), so this was not changed.
5. **No instrumented app-lock/crash test.** The instrumentation APK compiles, but the only Android
   tests in the repo are the launch, PDF render and Quick Preview tests; adding an unexecutable
   device test was not considered useful in this environment.

---

## 9. Release and default-branch integrity

- `origin/release/hmxpdf-2.1.1-build` is still `b27adb0f757d1f5cb2c5dcebd6b219a8d9108c8b`.
- No merge, tag, release or APK publication was performed.
- The only tag remains `v2.1.1`.
- Phase 4 remains an unmerged feature branch; Phase 5 was not started.

---

## 10. Follow-up: app-lock unlock latency and Liquid Glass redesign

**Date:** 2026-12-07
**Commits:** `0d4e30248bad86b6acb5139975cb347766e75173` (redesign + first-frame fix),
`8f0f2da2e41a50d32015e4b80e8274caf007e14f` (Compose `remember` lint fix) and
`be9487f` (this documentation).
**CI runs:** [Android build #47793088658](https://github.com/tanishka1233/HMXPDF/actions/runs/47793088658)
at `8f0f2da` (the code state) and
[#47794667096](https://github.com/tanishka1233/HMXPDF/actions/runs/47794667096) at `be9487f`
(including the documentation below), both on
`feature/hmxpdf-phase4-crash-diagnostics-app-lock`, dispatched with
`build_signed_release=false`. **Result:** success — JVM unit tests, Android lint, debug APK,
instrumentation APK compilation and the release guard all passed in both runs. An earlier run
([#47791862183](https://github.com/tanishka1233/HMXPDF/actions/runs/47791862183)) failed only at
lint because `remember { GlassSettings.load(context) }` returns `Unit`; `8f0f2da` returns the
Boolean sentinel `DocsApp` already uses.

### 10.1 Root cause of the post-authentication pause

While the app is locked, `AppLockGate` returns the opaque lock screen instead of composing
`DocsApp`. On success it sets `unlocked = true`, so the protected content is composed for the
first time in that frame. `HomeScreen` treated that first composition as a first visit:
`TabEntranceState.homeShown` was still `false`, so `updateTransition(isVisible)` started every
section at alpha 0 and `glassFade(index)` faded it in with
`tween(480, delayMillis = 80 * index)`. The last section only began at 160 ms and reached full
opacity at 640 ms. The biometric prompt closes in the same window, so the user saw the prompt
dismiss and then a dark/blank screen for roughly half a second to a second before Home appeared.

The wait was therefore an **entrance animation**, not authentication, navigation, I/O or a
coroutine delay. No `delay()` exists on the success path.

### 10.2 Exact fix

- Before applying `unlocked = true`, the success path sets `TabEntranceState.homeShown = true`.
  `HomeScreen` now initializes `isVisible = true`, so the transition's initial value is full
  opacity and no fade runs. The protected content is drawn at full opacity on its first frame.
- The gate tracks `authenticating` and disables the Unlock action while the system prompt is up,
  so a second `LaunchedEffect` cannot cancel and relaunch the first prompt.
- The lock screen has no entrance animation of its own and is a single opaque surface, so there
  is no blank frame between the lock screen and the content.
- `UnlockTrace` (debug builds only) logs `prompt requested`, `authentication callback`,
  `unlocked state applied`, `protected content first frame` and
  `home first-visit entrance suppressed`, with millisecond deltas. It logs no credential, URI,
  document name or other user content, and is a no-op in a non-debuggable build.

### 10.3 Before / after timing

| Segment | Before | After |
| --- | --- | --- |
| Home entrance after unlock | 480 ms fade + 80 ms × index delay (0 / 80 / 160 ms); last section complete at 640 ms | 0 ms — content draws at full opacity on its first frame |
| Unlock while the prompt is open | Could restart the effect and cancel/relaunch the prompt | Unlock disabled while `authenticating` |
| Callback → content visible | Dominated by the 0.64 s entrance plus first composition; never instrumented | `UnlockTrace` reports callback → state → first frame in debug builds |

The 480 ms / 640 ms values are the actual animation constants in `HomeScreen.glassFade` and are
now absent from the unlock path. The remaining first-`DocsApp`-composition cost was **not measured
on a device** because no emulator/device or local Android SDK is available in this environment;
`UnlockTrace` is the measurement hook for a device run.

### 10.4 UI changes (lock screen only)

- Always-dark layered gradient (near-black base, indigo/blue radial illumination, top sheen), so
  the security surface reads as a deliberate boundary and keeps white text contrast independent of
  the app theme.
- Frosted glass card built from the existing `Modifier.liquidGlassPanel` over a local
  `rememberLayerBackdrop()`; the glass samples only the lock screen's own gradient, never
  `DocsApp` or a document.
- Illuminated lock mark: accent halo (reduced-motion aware), glass tile with a specular border.
- Brand wordmark, "HMXPDF is locked", "Unlock to view your documents." and an error pill with a
  live region for TalkBack.
- Translucent tinted Unlock pill from the existing `LiquidButton`, with a spinner/busy state.
- Scrollable, max-420 dp card; system-bar padding; light status/navigation icons over the dark
  surface, restored to the content theme on dismissal.

No other screen was redesigned.

### 10.5 Regression and verification

- The lock still composes no `DocsApp`/document content while locked. Success/failure/cancel
  semantics are unchanged: `Cancelled` stays locked, `Error` stays locked and shows the message,
  `Success` marks the process unlocked.
- `AppLockSession`/`AppLockGate` lifecycle rules are unchanged: last-Activity-stop locking,
  configuration-change exception, live setting listener, and fail-open when the device has no
  usable authenticator.
- CI (JVM tests, lint, debug APK, instrumentation APK compilation, release guard) is recorded in
  the run above. Device biometric/PIN, rotation, process death, Quick Preview entry and external
  intents were **not** executed here.

### 10.6 Limitations

- No device or emulator: visual appearance, real biometric/PIN unlock timing, system prompt
  dismissal, OEM status-bar contrast, and Quick Preview/external-intent entry were not executed.
  This section is not a device-verified result.
- The first `DocsApp` composition still happens after unlock because the gate intentionally does
  not compose protected content while locked. That composition is now the only remaining
  app-side wait; `UnlockTrace` exists to quantify it on a device.
