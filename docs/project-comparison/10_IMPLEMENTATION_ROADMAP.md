# 10 — Implementation Roadmap

This roadmap sequences the recommendations in `09_RECOMMENDED_IMPROVEMENTS.md`. Phases are started
only after the user reviews the comparison and explicitly approves them. Phase 1 and Phase 2 are
implemented and merged. Phase 3 is implemented on
`feature/hmxpdf-phase3-document-open-contract` and awaits review; it is not merged. Phase 4 and
later are not started.

**Principles**
- Preserve HMXPDF's architecture, branding, package name, UI/UX and remotes.
- Implement independently; do not copy or merge Artefact code.
- Keep the app offline-first and privacy-preserving.
- Each phase ends with CI green, tests added, and a short report under `docs/project-comparison/`.
- No phase includes a local APK build on this device; use GitHub Actions when a build is needed.

---

## Phase 0 — Review and approval (gate)

**Goal:** User reviews all 12 documents and approves scope.

Deliverables:
- Review notes / decisions recorded.
- Confirmed priority order and any items removed.

Exit criteria:
- Explicit approval to start Phase 1.
- No source changes before this gate.

---

## Phase 1 — Security and release hardening (P0)

**Status:** Implemented and merged into the default branch `release/hmxpdf-2.1.1-build` at
`ee48f84`; validation is recorded in `PHASE_1_IMPLEMENTATION_REPORT.md`.

**Items:** R2 (FileProvider/backup), R3 (certificate fingerprint + Gradle checksum), R4 (Safe
Browsing scope).

**Why first:** Low risk, high trust impact, and independent of UI work.

Work:
1. Narrow `file_paths.xml`; verify camera/share/save flows.
2. Audit `backup_rules.xml` and `data_extraction_rules.xml`; exclude recents, signatures, decrypted
   sessions, and sensitive settings. Update `PRIVACY.md`/`SECURITY.md`.
3. Add a Gradle `verifyReleaseKey` task comparing the certificate SHA-256 to a pinned value; fail
   tag/release builds on mismatch, warn locally.
4. Add a CI step that downloads the pinned Gradle distribution and verifies its SHA-256.
5. Scope Safe Browsing: enable it for the URL→PDF flow or isolate that flow; keep metrics off.

Tests:
- JVM/unit test for the fingerprint comparison helper.
- Manual (or cloud-device) verification of share/camera/save and URL→PDF.

Exit criteria:
- CI green; release-guard still passes.
- Documentation updated; no UI change.

**Estimate:** 1–2 weeks. **Risk:** low.

---

## Phase 2 — Preview stability and tests (P0/P1)

**Status:** Implemented on `feature/hmxpdf-phase2-preview-stability`, branched from the Phase 1
merge `ee48f84`; validation is recorded in `PHASE_2_IMPLEMENTATION_REPORT.md`.

**Items:** R1 (memory/trim), R5 (instrumentation tests).

Work:
1. Add `onTrimMemory` handling to `QuickPreviewViewModel` (drop non-visible pages, cancel jobs).
2. Add an explicit max cached page count independent of the viewer.
3. Add instrumentation tests for `content://`/`file://`, non-seekable provider, password PDF,
   rotation, Open hand-off, close-to-caller.
4. Wire tests into the existing cloud-device workflow with clean skip when unconfigured.

Exit criteria:
- Preview behaves under memory pressure on a large PDF.
- New tests pass in CI when cloud config exists; skip cleanly otherwise.
- No UI/UX change.

**Estimate:** 1–2 weeks. **Risk:** low–medium.

---

## Phase 3 — Open-contract unification (P1)

**Item:** R6 (unified document-open contract).

Work:
1. Define one `DocumentOpenRequest` + resolver used by preview, viewer and converter.
2. Migrate `PreviewKindResolver`, `PreviewIntentParser`, `UniversalDocumentConverter.classifySource`
   and viewer routing to it.
3. Add tests for extension/MIME conflicts and unsupported types.

Exit criteria:
- One source of truth; existing tests pass.
- No user-visible regression.

**Estimate:** 2–3 weeks. **Risk:** medium.

---

## Phase 4 — Trust and support features (P1)

**Items:** R7 (crash report), R8 (app lock).

Work:
1. Add local crash-report capture and a next-launch share prompt; document privacy.
2. Add optional app lock using platform biometrics/device credential; gate launch and background
   return; ensure Quick Preview/document windows respect it.
3. Add settings entries with clear descriptions.

Exit criteria:
- Nothing leaves the device automatically.
- Lock is optional and accessible; tests for state transitions.
- Documentation updated.

**Estimate:** 2–3 weeks. **Risk:** medium (lifecycle).

---

## Phase 5 — Code health (P1)

**Item:** R9 (split large UI files).

Work:
1. Extract cohesive composables/state holders from `PdfViewerScreen.kt`, `DocxEditorScreen.kt`,
   `DocxEditorViewModel.kt` without changing UI/UX.
2. Keep public APIs and navigation stable.
3. Verify tests and build time.

Exit criteria:
- No visual/behaviour change; tests pass; files are reviewable.

**Estimate:** 3–4 weeks. **Risk:** medium (refactor only).

---

## Phase 6 — Capability depth (P2, choose)

**Items:** R10 (text editing), R11 (signature verification), R12 (redaction), R13 (accessibility).

These are independent projects; pick based on product goals. Each needs:
- A scoped design note.
- Representative fixtures.
- Round-trip/correctness tests.
- Documented limits.

Recommended order if pursued:
1. Accessibility checker (lower risk, clear value).
2. Signature verification (crypto correctness, testable).
3. Redaction (safety-critical, must remove content).
4. Text editing (highest fidelity risk).

**Estimate:** 4–8 weeks each. **Risk:** medium–high.

---

## Phase 7 — Strategic evaluation (P3, optional)

**Item:** R14 (pluggable engine interface).

Only if Office/PDF fidelity becomes a product goal. Design a narrow interface, keep the current
implementation as default, benchmark, and explicitly avoid merging Artefact.

**Estimate:** 6+ weeks. **Risk:** high.

---

## Cross-phase quality gates

Every phase must:
- Keep the default branch untouched; work on a feature branch and merge only after review.
- Pass `./gradlew testPlayDebugUnitTest :pdf-core:test :ocr-core:test`, `lintPlayDebug`,
  `assemblePlayDebug`, and `release-guard`.
- Add or update tests for the changed behaviour.
- Update `CHANGELOG.md` and relevant docs.
- Avoid changes to package name, branding, UI/UX, remotes.
- Record CI run URLs in a short report.

## Dependency graph

```
Phase 0 (approval)
   ├─ Phase 1 (security)
   ├─ Phase 2 (preview)
   │     └─ Phase 3 (open contract)
   ├─ Phase 4 (trust)
   └─ Phase 5 (code health)
          └─ Phase 6 (capabilities, optional)
                 └─ Phase 7 (strategic, optional)
```

Phases 1, 2, 4 and 5 can run in parallel after approval if capacity allows; Phase 3 benefits from
Phase 2's tests.

## Rollback

- Each phase is a separate branch/PR.
- Security changes are reversible config changes.
- Preview changes are isolated to `preview/`.
- Contract unification keeps the old resolver until tests pass.
- No phase rewrites the app or changes the engine strategy.

## What this roadmap deliberately excludes

- Merging or vendoring Artefact code.
- Changing HMXPDF's branding, package name, UI/UX or remotes.
- Replacing the PDF engine with Rust.
- Local APK builds on this device.
- Any push before the user approves and reviews.
