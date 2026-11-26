# Lexpira / Tomevo — Release Quality Gates

**Release Candidate Target:** `0.5.0-beta4` (`versionCode = 8`, `com.tomevo.app`)
**Last Evaluated:** 2026-11-26

---

## 1. Defect Severity Classification

| Severity | Definition | Release Policy |
|---|---|---|
| **P0 — Release Blocker** | Data loss, PDF corruption, exposed credentials, startup crash, unrecoverable migration failure, critical security vulnerability, unintended document upload | **Must be 0 open.** Never release with unresolved P0 defects. |
| **P1 — High Severity** | Core reading failure, major S Pen drawing/hover failure, broken citation navigation, serious accessibility blocker, broken offline study session, store policy noncompliance | **Blocking by default** unless explicitly waived by owner with documented impact. |
| **P2 — Medium Severity** | Non-critical layout polish, secondary feature edge cases, recoverable AI provider errors, refactor debt | Tracked for post-RC iteration; non-blocking for internal/closed testing. |
| **P3 — Low Severity** | Cosmetic spacing, animation tweaks, non-essential refinements | Deferred to backlog. |

---

## 2. Phase 10 Audit Findings & Resolution Log

| ID | Severity | Finding | Resolution | Verification Evidence |
|---|---|---|---|---|
| **SEC-01** | **P1** | Exported `MainActivity` accepted unvalidated `EXTRA_NAVIGATE_ROUTE` strings and unfiltered `file://` URIs pointing to app-private storage. | Added `IntentRouteValidator` with strict route allowlist, `tomevo://doc/{id}` ID validation, and app-private `file://` rejection. | `IntentRouteValidatorTest` (PASS) |
| **SEC-02** | **P1** | `SafeLogger` emitted `Log.d` unconditionally and did not explicitly match `x-goog-api-key`, `AIza…`, `sk-ant-…`, `password=`, or Basic Auth URLs. | Hardened `SafeLogger` redaction patterns, suppressed `Log.d` and raw throwable messages in non-debuggable release builds via `LexpiraApplication`. | `SafeLoggerTest` (PASS) |
| **PERF-01** | **P1** | `PdfThumbnailGenerator` stored cover disk cache without content hash (`<docId>.webp`) and had no disk cap; `AndroidxPdfSession` lacked per-session text/hover geometry caching. | Revision-keyed covers + `evictStaleRevisions()` + 64 MiB LRU disk pruning + `RevisionScopedPdfCaches` wired into `AndroidxPdfEngine` & `PdfEditViewModel`. | `LargePdfStressAndCacheBenchmarkTest` (PASS) |
| **SPEN-01** | **P1** | `spen_remote_actions.xml` only declared `click` / `double_click`, causing Samsung One UI to display *"This screen does not support this action"* on air swipe/circle gestures. | Expanded `spen_remote_actions.xml` to all 8 gestures (`click`, `double_click`, `swipe_up/down/left/right`, `circle_cw/ccw`) with EN/TR `@string` labels, manifest `REMOTE_ACTION` intent-filter, and 6-action `SpenAirActionBridge` + `ReaderScreen` routing. | `Phase5StylusInputTest` (PASS); physical BLE check `UNVERIFIED` |
| **DEX-01** | **P1** | Missing `Ctrl+O` (Open), `Ctrl+S` (Save working revision), `Ctrl+Shift+S` (Save As) shortcuts; `keyboard|navigation` missing from `MainActivity` `configChanges`. | Added `Ctrl+O`/`Ctrl+S`/`Ctrl+Shift+S` in `ReaderShortcuts`, `ReaderScreen`, `PageOrganizerScreen`, `LibraryScreen`, updated shortcuts help, and added `keyboard|navigation` to `AndroidManifest.xml`. | `ReaderShortcutsTest`, `AccessibilityAndAiReportUiTest` (PASS) |
| **A11Y-01** | **P1** | `PageOrganizerScreen` contained hardcoded English strings (`"Select all"`, `"Page X"`, `"Move page earlier/later"`) and sub-48dp icon buttons (`28dp`/`32dp`); `AskPdfPanel` & `RegionOcrSheet` lacked `liveRegion` progress announcements and had `34dp` header icon buttons. | Full EN/TR localization, `48.dp` interactive touch targets, and `LiveRegionMode.Polite` progress announcements across Page Organizer, Ask PDF, and OCR sheets. | `AccessibilityAndAiReportUiTest` (PASS) |
| **POL-01** | **P1** | Google Play AI-Generated Content policy requires an in-app flagging/reporting mechanism directly accessible from AI outputs without external redirects. | Implemented privacy-preserving `AiContentFlagStore` + `AiContentReportDialog` directly reachable on `AskPdfPanel` (answers & summaries), `ExplanationCard`, `VisionAcademicHost`, and `SocraticReadingSheet`, with honest local-only vs user-shared status and zero PDF/key leakage. | `AiContentFlagStoreTest`, `AccessibilityAndAiReportUiTest` (PASS) |

---

## 3. Mandatory Release Quality Gates

| Gate | Owner | Verification Method | Blocking Severity | Status |
|---|---|---|---|---|
| **G1. Automated Unit, Migration & Security Suite** | QAAgent | `./gradlew testDebugUnitTest` (all modules, incl. Room `v1→v13`) + Python test suites | **P0** | **PASS** (944 JUnit + 16 Python = 960 PASS, 0 failures) |
| **G2. Android Lint (0 Errors)** | ArchitectureAuditAgent | `./gradlew :app:lintDebug` + `:app:lintVitalSmoke` + `:app:lintVitalRelease` | **P0** | **PASS** (0 errors, 22 warnings) |
| **G3. Third-Party Licenses & Zero Copyleft** | ReleaseEngineeringAgent | `:app:exportReleaseDependencyInventory`, `build_notices.py --fetch-missing`, `:app:verifyReleaseNotices` | **P0** | **PASS** (239 deps, 0 unresolved, 0 copyleft) |
| **G4. Release / Smoke Build, Baseline Profile & R8** | ReleaseEngineeringAgent | `:app:assembleDebug :app:assembleSmoke :app:bundleRelease` + `:benchmark:compileBenchmarkKotlin` | **P0** | **PASS** (`baseline.prof` 17,109 B bundled) |
| **G5. 64-bit ELF 16 KiB & ZIP Alignment** | ReleaseEngineeringAgent | `audit_native_alignment.py` + `zipalign -c -P 16 4` + `apksigner verify` | **P0** | **PASS** (14/14 64-bit `.so` aligned; `zipalign` & `apksigner` exit 0) |
| **G6. Multi-Provider AI & RAG Grounding Regression** | AIProviderReliabilityAgent | MockWebServer multi-provider, routing, fallback, fixed-corpus RAG & prompt-injection suites | **P0** | **PASS** (99 AI/RAG/provider tests passing) |
| **G7. FSRS-6 & Data Integrity / Backup Recovery** | DataIntegrityAgent | Reference oracle (`py-fsrs`), DST/TZ hardening, `.tomevo-backup` & BYOS conflict tests | **P0** | **PASS** (`FsrsProductionHardeningTest` & backup/migration suites passing) |
| **G8. Accessibility & In-App AI Content Flagging** | AccessibilityAgent | `AccessibilityAndAiReportUiTest`, `AiContentFlagStoreTest`, EN/TR parity | **P1** | **PASS** (tablet `1280x800dp` Compose UI + store tests passing) |
| **G9. Physical Samsung Galaxy Tab S10 Ultra Acceptance** | Project Owner | `docs/testing/spen-device-test-plan.md` & `phase-5-device-checklist.md` via `./tools/connect-tablet.sh --install` | **P1 (Blocks Public Store Submission)** | **UNVERIFIED (Tablet online in active user session; awaiting interactive test window)** |
| **G10. Production Signing Key & Store Portal Submission** | Project Owner | Private `LEXPIRA_UPLOAD_*` keystore + manual Play Console / Galaxy Store upload | **P0 (Blocks Public Store Submission)** | **AWAITING OWNER ACTION** |
