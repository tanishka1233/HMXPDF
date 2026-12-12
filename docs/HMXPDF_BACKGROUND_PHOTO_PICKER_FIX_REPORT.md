# HMXPDF — Background Gallery native Photo Picker fix

**Date:** 2026-12-12
**Branch:** `bugfix/background-native-photo-picker`
**Scope:** Settings → Personalization → Background → Gallery (single-issue hotfix)

## Root cause

The Gallery button launched `ActivityResultContracts.OpenDocument()` — the system Files/document
picker — with the MIME filter `arrayOf("image/*")`:

```kotlin
val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { … }
…
onClick = { wallpaperPicker.launch(arrayOf("image/*")) }
```

`OpenDocument` always shows the Files interface, even when restricted to images. That is why tapping
Gallery opened the file manager instead of the native Android Photo Picker (Photos / Collections).

## Fix

Only the picker-launch mechanism changed in
`app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt`:

- Contract: `ActivityResultContracts.OpenDocument()` →
  `ActivityResultContracts.PickVisualMedia()` (AndroidX, already a dependency:
  `androidx.activity:activity-compose` 1.12.2).
- Launch input: `arrayOf("image/*")` →
  `PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)`.
- Added the `PickVisualMediaRequest` import.

The callback is byte-for-byte unchanged: on a non-null URI it takes the persisted read grant
(`takePersistableUriPermission`), stores the URI string via
`AppSettingsManager.setCustomWallpaper`, and notifies the app state. `null` (cancel) is ignored, so
the current background is preserved. Reset (`clearCustomWallpaper` + state notification) is
unchanged.

AndroidX `PickVisualMedia` prefers the system Photo Picker (`ACTION_PICK_IMAGES`) when available,
supports OEM/system fallback pickers, and uses `ACTION_OPEN_DOCUMENT` only as the final fallback for
devices without the picker — so `minSdk 23` behaviour is preserved with no new dependency, package,
version or permission change. Android documentation confirms photo-picker grants also support
`takePersistableUriPermission(...)` to persist access across restarts:
<https://developer.android.com/training/data-storage/shared/photo-picker>.

The existing implementation was single-image (`OpenDocument` returns one URI), so the single-select
`PickVisualMedia` contract preserves behaviour exactly; no multiple-selection contract was needed.

## Files changed

| File | Change |
|---|---|
| `app/src/main/java/com/hmx/pdf/ui/screen/SettingsScreen.kt` | Import + picker contract + launch input (3 insertions, 2 deletions) |
| `app/src/test/java/com/hmx/pdf/ui/screen/BackgroundPhotoPickerSourceTest.kt` | New JVM regression test guarding the photo-picker contract and the persistence/reset wiring |

No other files were modified. UI, rendering, scaling/cropping, persistence, navigation, permissions,
PDF/Office code, App Lock and diagnostics are untouched.

Out-of-scope note: `OnboardingScreen.kt` contains a second background-image picker with the same
Files-UI behaviour. It is **not** part of the Settings flow named in this hotfix and was deliberately
not changed; fixing it would expand the strict scope.

## Testing

- New JVM test `BackgroundPhotoPickerSourceTest` asserts the Gallery launcher uses
  `PickVisualMedia` + `ImageOnly`, no longer launches the document picker, and that the
  persisted-grant / preference-write / state-notification / reset wiring remains present.
- Cloud validation: GitHub Actions Android build (JVM tests, lint, debug APK, instrumentation APK
  compilation, release guard) on this branch — see CI link below. No local APK build was run.
- Not device-verified: opening the system picker (Photos/Collections tabs), selecting an image,
  cancelling, restart persistence, and Reset were not exercised on a physical device or emulator.
  GCP cloud-device credentials are not configured in this repository, so instrumentation execution
  is skipped by CI; this is not claimed as a device pass.

## CI

- Android build workflow (this branch): <https://github.com/tanishka1233/HMXPDF/actions/runs/48982550099>
  — passed (JVM unit tests incl. `BackgroundPhotoPickerSourceTest`, lint, debug APK,
  instrumentation APK compilation, release guard).
- Cloud device tests workflow: <https://github.com/tanishka1233/HMXPDF/actions/runs/48982550037>
  — APK build/configuration passed; device execution and aggregate report skipped (no GCP
  credentials configured).
