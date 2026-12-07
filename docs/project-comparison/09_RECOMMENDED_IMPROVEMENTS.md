# 09 — Recommended Improvements

These recommendations are for **HMXPDF**. They are derived from the comparison and must be
implemented independently; no Artefact code should be copied or merged. Each item lists evidence,
effort, risk and acceptance criteria.

**Status:** R1–R5 are implemented on topic branches and validated by cloud CI (Phase 1 for R2–R4,
Phase 2 for R1 and R5). R6–R15 remain recommendations and have not been started.

Priority key: **P0** = do first, high value/low risk; **P1** = next; **P2** = valuable, larger;
**P3** = strategic, only if product goals justify it.

---

## P0 — Immediate, low-risk hardening

### R1. Add memory-pressure handling and a page-cache cap to Quick Preview

**Status:** Implemented in Phase 2. `PreviewPaging` now exposes `MAX_CACHED_PAGES`/`MAX_CACHE_BYTES`
and `cacheEvictions`/`memoryPressureKeepPages`; `QuickPreviewViewModel.onTrimMemory` keeps the
visible window and drops the rest; `QuickPreviewActivity.onTrimMemory` forwards the signal. See
`PHASE_2_IMPLEMENTATION_REPORT.md`.

**Why:** HMXPDF's preview evicts pages by viewport but does not override `onTrimMemory`; the full
viewer handles memory pressure. A large preview left open during a memory spike can still hold
bitmaps.

**Evidence:** `QuickPreviewViewModel` implements page eviction and `onCleared` recycling, but no
`onTrimMemory`; Artefact's preview calls `PageImages.trim(emptySet())` on trim.

**Effort:** S (1–2 days). **Risk:** low.

**Acceptance criteria**
- Preview reacts to `onTrimMemory` by dropping non-visible page bitmaps and cancelling in-flight
  page jobs.
- An explicit maximum cached page count (parameterised in the policy) is enforced independently of
  the viewer, together with a byte ceiling.
- JVM tests for the page/byte eviction policy and a cloud-device test for trim behaviour.

### R2. Narrow the FileProvider paths and audit backup rules

**Status:** Implemented in Phase 1. See `PHASE_1_IMPLEMENTATION_REPORT.md`.

**Why:** `external-files-path "."` exposes the whole app-specific external files tree through the
provider. `allowBackup=true` may include document metadata/settings unless rules exclude them.

**Evidence:** `app/src/main/res/xml/file_paths.xml` declares `external-files-path path="."`;
manifest sets `allowBackup="true"` with backup/data-extraction rules.

**Effort:** S. **Risk:** low (verify share/camera flows still work).

**Acceptance criteria**
- `file_paths.xml` lists only the directories actually shared (scan images, shared exports,
  explicit external subdirectories).
- Backup rules explicitly exclude recents, signatures, decrypted temp files and any sensitive
  settings; documented in `PRIVACY.md`/`SECURITY.md`.
- Share/save/open-with and camera capture still work on API 23–36.

### R3. Verify the release certificate fingerprint and Gradle wrapper checksum

**Status:** Implemented in Phase 1. See `PHASE_1_IMPLEMENTATION_REPORT.md`.

**Why:** HMXPDF guards against *missing* signing but not against signing with the wrong key.
Artefact pins the release certificate SHA-256 and verifies the Gradle distribution checksum.

**Evidence:** `app/build.gradle.kts` checks presence of signing values; no fingerprint check.
`android.yml` uses `gradle/actions/setup-gradle` without an explicit wrapper checksum step.

**Effort:** S. **Risk:** low.

**Acceptance criteria**
- A Gradle task compares the release keystore certificate SHA-256 to a pinned value and fails
  release/tag builds on mismatch (warn on local release builds).
- CI downloads the pinned Gradle distribution and verifies its SHA-256 before building.
- Documented in `CONTRIBUTING.md` and `docs/BRANCHING.md`.

### R4. Scope WebView Safe Browsing disabling

**Status:** Implemented in Phase 1. See `PHASE_1_IMPLEMENTATION_REPORT.md`.

**Why:** Safe Browsing is disabled globally, but only the URL→PDF flow needs unrestricted network
loading. Local document WebViews already block external loads.

**Evidence:** `AndroidManifest.xml` sets `WebView.EnableSafeBrowsing=false`; `HtmlToPdfConverter`
and `DocxWebRenderer` document local-content blocking.

**Effort:** S. **Risk:** low–medium (test URL→PDF and DOCX rendering).

**Acceptance criteria**
- Safe Browsing remains enabled for the user-entered URL flow (or the flow is isolated in a
  restricted WebView), while local rendering keeps metrics off.
- Documented in `SECURITY.md`.

---

## P1 — Next, meaningful quality gains

### R5. Add instrumentation tests for preview/viewer file handling

**Status:** Implemented in Phase 2. `QuickPreviewInstrumentationTest` covers `file://`,
`content://`, a debug-only non-seekable provider, a password PDF, activity recreation,
memory-pressure eviction, Back and the Open hand-off. See `PHASE_2_IMPLEMENTATION_REPORT.md`.

**Why:** Provider quirks, rotation, process death and share/save paths are the highest-risk areas
and are currently covered only by JVM logic tests plus one smoke test.

**Evidence:** `app/src/androidTest` contains only `AppLaunchSmokeTest`; preview tests are JVM-only.

**Effort:** M. **Risk:** low.

**Acceptance criteria**
- Instrumentation tests launch `QuickPreviewActivity` with `content://` and `file://` URIs,
  including a non-seekable provider and a password-protected PDF.
- Rotation preserves state; closing returns to the caller; Open hands off to `DocumentActivity`.
- Tests run in the existing cloud-device workflow when configured, and are skipped cleanly when not.

### R6. Unify the document-open contract across preview, viewer and Office

**Why:** Preview, `DocumentActivity`, `UniversalDocumentConverter` and the viewer each branch on
kind/MIME/extension. A single `DocumentOpenRequest`/resolver would reduce divergence and bugs.

**Evidence:** `PreviewKindResolver`, `PreviewIntentParser`, `UniversalDocumentConverter.classifySource`,
`DocKind`, and viewer routing each implement overlapping classification.

**Effort:** M. **Risk:** medium (touches many call sites).

**Acceptance criteria**
- One classification function is the source of truth for preview, viewer and converter.
- Existing JVM tests pass; new tests cover extension/MIME conflicts.
- No user-visible behaviour change except more consistent handling.

**Status:** implemented in Phase 3 on `feature/hmxpdf-phase3-document-open-contract`; see
`PHASE_3_IMPLEMENTATION_REPORT.md` and `../DOCUMENT_OPENING.md`. Not merged yet.

### R7. Add an on-device crash report file

**Why:** Users cannot report a crash without a log; an on-device report improves support without
adding analytics or network access.

**Evidence:** HMXPDF has no crash-report file; Artefact writes `last_crash.txt` and offers it on
next launch.

**Effort:** S–M. **Risk:** low (privacy: local only, user-initiated share).

**Acceptance criteria**
- Uncaught exceptions write a bounded report (version, Android/device, memory, thread, stack) to
  private storage.
- Next launch offers to share it; nothing is uploaded automatically.
- Documented in `PRIVACY.md`.

### R8. Add an optional app lock for documents and recents

**Why:** Many users store sensitive documents; a biometric/device-credential lock is a
high-value, low-cost trust feature.

**Evidence:** HMXPDF has no app lock; Artefact uses `BiometricPrompt` with device credential.

**Effort:** M. **Risk:** medium (lifecycle, backgrounding, widget/preview interactions).

**Acceptance criteria**
- Optional lock gates app launch and returning from background.
- Uses platform `BiometricPrompt`; no secrets stored.
- Quick Preview and document windows respect the lock policy.
- Accessible and documented.

### R9. Split the largest UI files

**Why:** `PdfViewerScreen.kt` (~178 KB), `DocxEditorScreen.kt` (~157 KB) and
`DocxEditorViewModel.kt` (~80 KB) concentrate logic and slow review/builds.

**Evidence:** file sizes from source inventory.

**Effort:** M–L. **Risk:** medium (refactor only, no behaviour change).

**Acceptance criteria**
- Extract cohesive composables/state holders without changing UI/UX.
- Existing tests pass; no public API/branding change.
- Build time and review size improve measurably.

---

## P2 — Capability depth (choose by product goals)

### R10. Improve PDF text editing

**Why:** HMXPDF has `PdfTextEditor`/`PdfTextEditPreview` but documents that printed text is not
reflowed. Users expect limited in-place text edits.

**Evidence:** `pdf-core/.../text/`; README "Honest limits".

**Effort:** L. **Risk:** high (PDF fidelity).

**Acceptance criteria**
- Clear scope: edit existing text runs without reflow, with preview and undo.
- Documented limits; no silent corruption; round-trip tests on representative PDFs.

### R11. Add signature verification

**Why:** HMXPDF can stamp signatures but does not verify certificate signatures.

**Evidence:** no verification code found; Artefact has a `sign` crate and verification.

**Effort:** L. **Risk:** high (crypto correctness).

**Acceptance criteria**
- Verify embedded signatures and report signer/validity without network.
- Clear UI for unsigned/invalid/valid; tests with known fixtures.

### R12. Add PDF redaction

**Why:** Users redacting sensitive content need true removal, not black boxes.

**Evidence:** no redaction implementation found; Artefact has `redact` + faux-redaction audit.

**Effort:** L. **Risk:** high (must remove underlying text/images).

**Acceptance criteria**
- Redaction removes content from the content stream, not just draws a cover.
- Verification step checks extractable text is gone; tests with text/image/annotation cases.

### R13. Add a document accessibility checker

**Why:** Accessibility is a differentiator and a quality signal; HMXPDF only exposes TalkBack
semantics.

**Evidence:** no document a11y checker; Artefact has 32 rules.

**Effort:** L. **Risk:** medium.

**Acceptance criteria**
- Report missing alt text, tags, reading order, language, etc.
- Non-destructive suggestions; export a report.

---

## P3 — Strategic (only if justified)

### R14. Introduce a pluggable document-engine interface

**Why:** If Office/PDF fidelity becomes a product goal, a stable interface would let HMXPDF use
different backends (platform, PDFBox, optional LibreOffice, or a future native engine) without
rewriting UI.

**Evidence:** current classification/conversion is spread across preview/viewer/converter.

**Effort:** XL. **Risk:** high.

**Acceptance criteria**
- A narrow interface (`open`, `renderPage`, `pageCount`, `close`, optional `convert`) with the
  current implementation as the default.
- No behaviour change; benchmarks show no regression.
- Explicitly **not** a merge of Artefact; any engine remains an independent dependency.

### R15. Evaluate Artefact's engine only as an external reference

**Why:** The Rust engine offers depth HMXPDF lacks, but adopting it would change the app's build,
size, platform floor and identity.

**Decision:** Do **not** merge or vendor Artefact code. If ever evaluated, treat it as an external
library with its own license/attribution and a separate design review. This is out of scope for the
current phase.

---

## Ranked summary

| Rank | Item | Priority | Effort | Risk |
|---:|---|---|---|---|
| 1 | R1 Preview memory/trim | P0 | S | Low |
| 2 | R2 FileProvider + backup audit | P0 | S | Low |
| 3 | R3 Cert fingerprint + Gradle checksum | P0 | S | Low |
| 4 | R4 Scope Safe Browsing | P0 | S | Low–Med |
| 5 | R5 Preview/viewer instrumentation tests | P1 | M | Low |
| 6 | R6 Unified document-open contract | P1 | M | Med |
| 7 | R7 On-device crash report | P1 | S–M | Low |
| 8 | R8 Optional app lock | P1 | M | Med |
| 9 | R9 Split large UI files | P1 | M–L | Med |
| 10 | R10 PDF text editing | P2 | L | High |
| 11 | R11 Signature verification | P2 | L | High |
| 12 | R12 PDF redaction | P2 | L | High |
| 13 | R13 Accessibility checker | P2 | L | Med |
| 14 | R14 Pluggable engine interface | P3 | XL | High |
| 15 | R15 Artefact engine evaluation | P3 | — | — |

## Guardrails

- Preserve HMXPDF's package name, branding, UI/UX, architecture and remotes.
- Do not copy Artefact source; implement independently.
- Do not weaken HMXPDF's offline/privacy posture.
- Every change must keep the release-signing guard and CI green.
- No improvement should be started until the user reviews this comparison and approves a phase.
