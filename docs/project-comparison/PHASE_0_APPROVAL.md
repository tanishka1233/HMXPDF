# Phase 0 — Approval Record

**Status:** APPROVED
**Approval date:** 2026-12-05
**Repository:** `https://github.com/tanishka1233/HMXPDF.git`
**Default branch at approval:** `release/hmxpdf-2.1.1-build`
**Starting commit SHA:** `2125c6d1564d503ede16987bcbba46571556c9a4`
**Working branch for Phase 1:** `feature/hmxpdf-phase1-security-hardening`

---

## Decisions recorded

1. Phase 0 is approved.
2. Phase 1 is authorized to begin.
3. Phase 1 scope consists of **R2, R3 and R4** from
   `09_RECOMMENDED_IMPROVEMENTS.md`:
   - **R2** — FileProvider path restriction and backup-rule audit.
   - **R3** — Release certificate fingerprint verification and Gradle distribution checksum
     verification.
   - **R4** — Scope WebView Safe Browsing to the URL→PDF flow.
4. HMXPDF's existing architecture must be preserved.
5. Existing functionality and UI/UX must remain unchanged.
6. Artefact remains a separate, read-only technical reference. No code is copied, merged or
   vendored.
7. No Rust engine migration.
8. No package name or branding changes.
9. No direct modifications to the default branch.
10. No local APK builds on this device.

## Scope guardrails

- Work only on `feature/hmxpdf-phase1-security-hardening`.
- Do not merge into the default branch.
- Do not create a release.
- Do not push until the implementation and required GitHub Actions are authorized.
- If a change requires work outside Phase 1 scope, stop and ask for approval.
- Preserve UI, Liquid Glass styling, Quick Preview layout, PDF/DOCX/XLSX/PPTX behaviour,
  branding, package name, application name, minimum SDK and the existing PDF engine.

## Reference documents

- `00_EXECUTIVE_SUMMARY.md`
- `07_SECURITY_AND_FILE_HANDLING.md`
- `08_BUILD_AND_TESTING.md`
- `09_RECOMMENDED_IMPROVEMENTS.md`
- `10_IMPLEMENTATION_ROADMAP.md`
- `11_SOURCE_FILE_REFERENCE.md`

This record does not modify any application source code.
