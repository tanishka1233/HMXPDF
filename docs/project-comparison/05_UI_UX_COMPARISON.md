# 05 — UI / UX Comparison

Both apps use Jetpack Compose with liquid-glass surfaces derived from the same visual language
(Kyant0's AndroidLiquidGlass / `:backdrop`). They differ in navigation model, information density
and personality. This document describes what is visible in source; it does not claim runtime
smoothness (unverified without a device).

---

## 1. Design foundation

| Aspect | HMXPDF | Artefact |
|---|---|---|
| UI toolkit | Compose + Material 3 | Compose + Material 3 Expressive |
| Glass module | `:backdrop` + `ui/components` | `:backdrop` + `ui/glass` |
| Theme | `Theme.HMXPDF`, light/dark, wallpaper, custom wallpaper, glass tuning | `ClearTheme` + `PdfcraftTheme`, `Candy` palette, adaptive glass |
| Motion | Glass motion settings, reduced-motion option | `MotionSettings`, `LiquidMorph`, `MorphButton`, `Press` |
| Icons | Material icons extended | Lucide icons generated at build time |
| Typography | Custom font assets (Carlito) + Material typography | `ClearType` scale |
| Localization | `locales_config`, multiple `values-*` | 9+ languages incl. RTL, locale config generated |
| Personality | Clean, tool-oriented | "Desk" metaphor, mascots, moods, thoughts |

## 2. Navigation model

### HMXPDF

- Bottom tabs: **Home**, **Tools**, **Settings** (`DocsBottomTabs`).
- Single `NavHost` with routes for each tool and viewer.
- Document windows (`DocumentActivity`) keep the tab bar but skip Home; Back closes the window.
- Onboarding and What's New are full routes.
- Settings has sub-pages (`SettingsSubPage.open`).
- Deep links via `hmxpdf://` and app shortcuts.

### Artefact

- Tabs: **Home**, **Files**, **Tools**.
- Home is a spatial **desk**: cards for notes, lists, photos, voice, folders; desk pages
  (`Today`, `Thoughts`); a create dock.
- Document, note, mind-map, photo editor and presentation are overlays/routes on the same glass
  stage (`ClearApp`).
- String routes (`note:`, `folder:`, `page:Today`) and a layered back stack.
- Widgets and a Quick Settings tile extend the app outside the main window.

**Difference:** HMXPDF is a conventional document-tool app; Artefact is a personal workspace with
documents as one part of it.

## 3. Home screen

| HMXPDF | Artefact |
|---|---|
| Recent files with pin, context menu, reading progress | Desk cards: notes, lists, photos, voice, folders |
| Create/scan entry points | Create dock (note, list, scan, photo, voice, folder) |
| Tool shortcuts | Today page (greeting, thought, agenda) and Thoughts page |
| Onboarding and What's New | Onboarding, What's New, mascots |

HMXPDF's Home is optimized for "get back to a document"; Artefact's is optimized for "start
something".

## 4. Document viewer

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Layout | Continuous/paged, page scrubber, bottom toolbar, search bar | Viewer screen, bars, overlays, pages screen |
| Zoom | Pinch, region rendering for sharpness | Pinch, double-tap, tile rendering |
| Reading aids | Night pages, margin crop, book mode, reading position | Reading mode, read aloud, magnifier |
| Annotations | Highlights, underline, strike, ink, shapes, notes | Highlights, underline, strike, ink, shapes, notes, pictures |
| Forms/signing | Fill, flatten, signature stamp/library | Fill, sign (drawn/typed/certificate), verify |
| Text editing | Text-edit preview/editor (limited) | In-place text editing with hit-testing |
| Toolbars | Dedicated bottom toolbar + dialogs | Viewer bars + quick tools + tool screens |
| Comments | Sticky notes | Comment list, replies, status, summarize |

## 5. Tool surfaces

### HMXPDF

One screen per tool, each with a view model:
Merge, Split, Compress, Create, Organize, Extract Text, Images→PDF, Decrypt, Encrypt, PDF→Images,
Watermark, Extract Pages, Page Numbers, Flatten, Image Tools, HTML→PDF, Fill Form. Plus Scan,
DOCX editor, Spreadsheet viewer, Image editor.

This is a **wide, explicit tool catalogue** — easy to discover, each flow purpose-built.

### Artefact

Tools are a mix of:
- A `ToolsScreen` and `ToolScreens.kt` host.
- Viewer tools (`ui/viewer/Tools.kt`, `QuickTools.kt`).
- Engine tool table exposed through UI for advanced operations.
- Notes/photo/mind-map editors.
- Digital ID creation and certificate signing screens.

Artefact's surface is **deeper per document** but less like a grid of one-tap utilities.

## 6. Quick Preview UX

- **HMXPDF:** card with header, multi-page scroll, Open pill; Share/Save/Open with; password and
  error cards; glass tuning inherited from the app.
- **Artefact:** 84% card with grabber, title/size, More/Close, pages or map/Markdown/picture,
  tinted Open pill; drag thresholds with haptic ticks; More menu composed inside the card's glass
  layer so it refracts the pages.

Both animate the card in/out and use cross-window blur where available.

## 7. Feedback and states

| Aspect | HMXPDF | Artefact |
|---|---|---|
| Loading | Loaders/skeletons | `GlassLoader` |
| Empty states | Home empty state | Desk/empty cards, mascots |
| Errors | Toasts + problem cards | Glass toasts + mascot cards |
| Haptics | Glass components | `ProvideGlassHaptics`, `Feel` |
| Undo/redo | Editor-specific | Editor-specific |
| Onboarding | Multi-page onboarding | Multi-page onboarding + What's New |

## 8. Accessibility

- **HMXPDF:** TalkBack semantics on PDF pages, custom "select page text" action, selection-size
  announcements, content descriptions on controls. No document accessibility checker.
- **Artefact:** The Rust engine has a 32-rule accessibility checker and auto-tagging; UI uses
  content descriptions and semantic labels. App lock and read-aloud add accessibility value.

**Difference:** Artefact treats document accessibility as a first-class feature; HMXPDF treats
app UI accessibility as first-class but not document tagging.

## 9. Visual identity

- HMXPDF: restrained, document-centric; brand assets in `brand/`, website in `hmxwebsite/`,
  screenshots and demo media.
- Artefact: expressive "liquid glass desk" with mascots, moods, candy palette, motion, and
  marketing media (trailer, GIFs) in `docs/media/`.

Neither should be changed as part of this comparison. The recommendation is to preserve HMXPDF's
identity and selectively borrow *interaction discipline*, not visuals.

## 10. UX strengths to preserve / borrow

**Preserve in HMXPDF**
- Clear three-tab structure and explicit tool catalogue.
- Quick Preview's honest states and safety.
- Consistent glass design and motion settings.

**Worth studying in Artefact (not copying)**
- Reusing one viewer canvas between preview and full view reduces divergence.
- A create dock lowers friction for starting new work.
- Document accessibility checker gives users a quality signal.
- App lock and on-device crash reporting improve trust without network access.

## 11. Limitations

- No runtime UI evaluation was performed; smoothness, animation quality and layout on tablets/
  foldables are **Unverified**.
- Claims about "feel" are inferred from source structure and animation code, not measured.
