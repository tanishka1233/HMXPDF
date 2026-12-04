# HMXPDF Quick Preview Fix Report

## Changes

- Rebuilt the Quick Preview UI with the existing translucent Activity and HMXPDF renderers intact.
- Replaced the opaque card composition with a fixed-layer card: clipped document viewport, glass header, and glass footer. The page cannot render above either fixed control band.
- Removed the footer's duplicate three-dot menu implementation. One top-right menu, one close control, and one centered bottom Open button remain.
- Added app-native liquid glass to the chrome: the existing HMXPDF vibrancy/blur/lens/highlight stack and glass settings, with a translucent, page-adaptive wash and a contrasting ink choice from a downsampled preview bitmap.
- Added reusable focal-point zoom/pan math with fitted aspect ratio, strict pan bounds, reset-on-zoom-out, double-tap zoom, and viewport-change rebounding.
- Kept the original PDF, Office converter, image decoder, text peek, URI grant forwarding, FileProvider, settings toggle, and unsupported/size-limit behavior.
- Preserved the target repository's existing app ID, min/target/compile SDK, version, release signing guard, and permission set.

## Android behavior caveat

The system blur behind a translucent Activity is best-effort on Android 12+ and may be disabled by the OS/OEM. Compose cannot sample pixels in a different app's window. Glass response therefore reflects the preview document itself, not the caller's wallpaper/content. Loading and error states use the configured theme fallback. No overlay permission, service, or new dependency was added.

## Validation state

No local Gradle task or APK build was run, per the request to keep builds on GitHub Actions. CI results will be recorded in `HMXPDF_QUICK_PREVIEW_TEST_REPORT.md`. No physical-device/emulator verification is available. No release has been published.
