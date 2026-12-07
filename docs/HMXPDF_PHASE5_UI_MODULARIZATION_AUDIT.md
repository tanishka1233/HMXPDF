# HMXPDF Phase 5 — UI Code Modularization Audit

**Scope:** source-organization audit of the HMXPDF Android UI, performed on
`feature/hmxpdf-phase5-ui-modularization` based on the verified default branch
`release/hmxpdf-2.1.1-build` at `6b687e9` (the Phase 4 integration merge).
**Constraint:** the app must look, animate and behave exactly as before. This phase moves code; it
does not redesign screens, change design tokens, replace Liquid Glass components, alter navigation,
or add dependencies.

## 1. Method

1. Counted every Kotlin source file under `app/src/main/java/com/hmx/pdf`.
2. Read each file large enough to be a maintenance risk and mapped its top-level declarations to
   their responsibilities.
3. Checked which declarations are screen-private, which are shared, and which use project globals
   (`GlassSettings`, `LiquidGlassColors`, `rememberUISensor`, `TabEntranceState`, view models).
4. Ranked candidates by **maintenance cost ÷ regression risk**, not line count alone. A 3 000-line
   single Composable with gesture, bitmap and playback state is a bigger risk than a 1 100-line
   screen made of clearly separated leaf composables.
5. Selected only refactors whose pieces are already self-contained: they receive parameters, read
   no private screen state, and own no navigation.

## 2. Oversized UI files

| File | ~Lines | Main responsibilities | Risk to split | Decision |
| --- | ---: | --- | --- | --- |
| `ui/screen/PdfViewerScreen.kt` | 3 004 | One `PdfViewerScreen` function of ~2 500 lines: viewer state, page rendering, search, selection, markup, dialogs, scroll, intents | **High** — one giant function owns gesture, bitmap, playback and navigation state | **Deferred.** Documented as the next candidate; needs its own dedicated phase and device testing |
| `ui/screen/DocxEditorScreen.kt` | 2 865 | DOCX editor screen with 44 declarations: chrome, panels, formatting bars, preview | High — editor state and command dispatch are interleaved | Deferred |
| `ui/screen/HomeScreen.kt` | 1 388 | Home state + scaffold + recents list + long-press menu + filter overlay + hero/launchpad + row gestures + formatting | **Low/medium** — leaf composables are already parameterised | **Refactor now** |
| `ui/screen/SettingsScreen.kt` | 1 126 | Settings state + sections + toggles + glass tuning sub-page + licences + external links | **Low** — sections and primitives are already separate declarations | **Refactor now** |
| `preview/QuickPreviewScreen.kt` | 919 | Preview state, glass orchestration, gestures, header/menu, page list, body variants, glyph helpers | **Low** — leaves are pure functions of parameters | **Refactor now** |
| `ui/screen/PdfContinuousPage.kt` | 1 304 | Continuous page rendering + markup bar layer + markup actions | Medium/high — drawing and gesture hot path | Deferred |
| `ui/screen/SpreadsheetViewerScreen.kt` | 1 277 | Spreadsheet screen + grid + tools | Medium — sheet geometry and gestures | Deferred |
| `ui/screen/OnboardingScreen.kt` | 913 | Onboarding pager, page templates, choosers, editor showcase | Low, but low change frequency | Deferred (safe future candidate) |
| `ui/DocsApp.kt` | 751 | App shell, theme, settings hoisting, navigation host | Medium — touches every screen | Deferred |
| `ui/navigation/DocsNavGraph.kt` | 850 | Route table, intent parsing, transitions, nav host | Medium — navigation is cross-cutting | Deferred |
| `ui/screen/PdfViewerInternals.kt` | 959 | Viewer building blocks already extracted from the viewer | Already modular | No action |
| `ui/screen/PdfViewerBottomToolbar.kt` | 869 | Viewer toolbar | Already extracted | No action |
| `ui/screen/PdfViewerDialogs.kt` | 608 | Viewer dialogs | Already extracted | No action |
| `ui/screen/ScanDocumentScreen.kt` | 768 | Scanner camera + crop + export flow | Medium — camera lifecycle | Deferred |
| `ui/screen/SignaturePadDialog.kt` | 732 | Signature pad dialog | Low, but one dialogs file is coherent | Deferred |
| `ui/screen/ImagesToPdfScreen.kt` | 696 | Image picker + reorder + export | Low/medium | Deferred |
| `ui/selection/PdfSelectionToolbar.kt` | 629 | Text selection toolbar | Medium — gesture/selection hot path | Deferred |
| `ui/screen/SpreadsheetGrid.kt` | 617 | Spreadsheet grid drawing | Medium | Deferred |
| `ui/screen/PdfViewerDialogs.kt` | 608 | Dialogs | Already extracted | No action |
| `ui/screen/imageeditor/EditorPanels.kt` | 599 | Image editor panels | Low/medium | Deferred |
| `ui/screen/PdfFormFill.kt` | 595 | PDF form fields | Medium — PDF interaction | Deferred |

Files under `imageeditor/thirdparty/` (`FreeCornersCropper.kt`, `DynamicCropState.kt`,
`CropStateImpl.kt`, `Overlay.kt`, `ImageCropper.kt`) are vendored third-party cropper code. They are
excluded from this phase: moving them would make upstream updates harder and add no HMXPDF-specific
maintainability.

## 3. Cross-cutting findings

### 3.1 Duplicated brand font definition

`SourGummyFontFamily` is declared privately in `HomeScreen.kt` and `LockBrandFont` is declared
privately in `security/AppLockGate.kt`, both wrapping the same two `sour_gummy_*` resources with the
same weights. Any font or weight change must be made twice, and there is a risk the two drift.

**Action:** add one internal `BrandFontFamily` token in `ui/theme/HmxTypography.kt` and use it from
both places. This is a token deduplication, not a redesign: the family, weights and rendered output
are identical.

### 3.2 Repeated value-formatting helpers

`formatTimestamp`, `formatFileSize`, `kindVisual` and the private `InfoRow` live at the bottom of
`HomeScreen.kt`, although they describe recents data rather than the Home screen's layout. They are
used by both the list and the file-information dialog. Extracting them gives the Home screen one
place for formatting instead of a 1 388-line grab bag.

### 3.3 Self-contained leaves inside large screens

`HomeScreen.kt`, `SettingsScreen.kt` and `QuickPreviewScreen.kt` already communicate through
parameters and callbacks. Their leaf composables do not read screen-private `remember` state, so they
can move to sibling files in the **same package** with no new abstraction layer and no dependency
inversion. Keeping the package stable avoids a mass import rewrite and keeps the diff reviewable;
the gain is one responsibility per file, not a new architecture.

## 4. Selected refactors and target structure

All new files stay in the existing package (`com.hmx.pdf.ui.screen` or `com.hmx.pdf.preview`) and
follow the current naming style. No new module, framework, DI container or abstraction is added.

### 4.1 Home (`ui/screen`)

| Target file | Contents moved from `HomeScreen.kt` | Visibility change |
| --- | --- | --- |
| `HomeStyle.kt` | `TabBarClearance`, `Transition<Boolean>.glassFade` | `internal` |
| `HomeHero.kt` | `HomeHeroCard`, `OnDeviceBadge` | `internal` |
| `HomeLaunchpad.kt` | `HomeLaunchpad`, `FormatMark` | `internal` / private |
| `HomeRecentsMenu.kt` | `RecentsFilterMenu` | `internal` |
| `HomeRecentRow.kt` | `RecentRow`, swipe thresholds, `armProgress`, `swipeRed`, `RowMetrics` | `internal` / private |
| `HomeFormatters.kt` | `InfoRow`, `formatTimestamp`, `formatFileSize`, `kindVisual` | `internal` |

`HomeScreen.kt` keeps the screen entrance, scaffold, recents state, list composition, long-press
menu, tour callout, filter state and file-information dialog. Behaviour, layout, keys, animation
specs and content padding are unchanged.

### 4.2 Quick Preview (`preview`)

| Target file | Contents moved from `QuickPreviewScreen.kt` |
| --- | --- |
| `PreviewPageList.kt` | `PagedPreviewBody`, `PreviewPage` |
| `PreviewHeader.kt` | `Header`, `TypeGlyph` |
| `PreviewChrome.kt` | `PreviewMenu`, `MenuRow`, `FloatingOpenAction` |
| `PreviewBodies.kt` | `LoadingBody`, `TextBody`, `ProblemBody` |
| `PreviewVisuals.kt` | `Glyph`, `glyphFor`, `typeLabelFor`, `metaLine`, `BitmapLuminance` |

`QuickPreviewScreen.kt` keeps the enter/exit animation, glass state, drag-to-dismiss, zoom gesture
hand-off and the composition of header, body and floating action.

### 4.3 Settings (`ui/screen`)

| Target file | Contents moved from `SettingsScreen.kt` |
| --- | --- |
| `SettingsComponents.kt` | `SettingsNavRow`, `sectionFade`, `SettingsSection`, `SettingsSectionHeader`, `SettingsDivider`, `SettingsToggleRow` |
| `SettingsGlassTuning.kt` | `GlassTuningPage`, `MotionTuningSection` |
| `SettingsCredits.kt` | `openExternalLink`, `Credit`, `OpenSourceCredits`, `LicenseItem` |

`SettingsScreen.kt` keeps its state, the settings list, the app-lock and diagnostics sections, the
sub-page switch and all existing callbacks.

## 5. Explicitly out of scope

- No visual, spacing, colour, typography, icon, animation, blur, shadow or gradient change.
- No change to `AppLockGate` layout or behaviour; only its duplicated font constant is replaced by
  the shared token.
- No change to business logic, preferences, diagnostics, authenticator or navigation.
- No new dependency, module or build configuration.
- No extraction whose only justification is line count (for example, splitting `OnboardingScreen`
  into one file per 30-line leaf).

## 6. Verification strategy

Because no Android device, emulator or local Android SDK is available in this environment:

1. After each area, push and run the cloud Android workflow: JVM tests, Android lint, debug APK,
   instrumentation APK compilation and the release guard.
2. Compilation of the full debug APK is the primary proof that every moved symbol and import
   resolves.
3. Review the diff to confirm that only declarations moved and visibility changed, and that no
   expression, animation spec or layout modifier was edited.
4. Physical-device visual comparison, biometric/PIN unlock, rotation, process death and
   external-intent checks remain **not performed** unless a device becomes available; the Phase 5
   implementation report records that limitation rather than claiming a visual pass.
