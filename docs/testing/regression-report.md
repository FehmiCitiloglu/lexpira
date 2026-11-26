# Lexpira / Tomevo — Full Regression Report (Phases 1–10)

**Date:** 2026-11-26
**Build Under Test:** `0.5.0-beta4` (`versionCode = 8`, `com.tomevo.app`)
**Verification Command:** `bash tools/release/check_release.sh && ./gradlew :app:verifyReleaseNotices :benchmark:compileBenchmarkKotlin --console=plain && python3 -m unittest discover -s tools/tests -p 'test_*.py'`
**Overall Automated Verdict:** **PASS — 960 / 960 automated tests passing (944 JUnit/Robolectric + 16 Python), 0 failures, 0 errors, 0 skipped; `:app:lintDebug` 0 errors**

---

## 1. Per-Module JUnit & Robolectric Test Summary

Captured directly from `**/build/test-results/testDebugUnitTest/TEST-*.xml` after the final Phase 10 `check_release.sh` run:

| Module | Test Classes | Tests | Failures | Errors | Skipped | Duration | Key Regression Coverage |
|---|---:|---:|---:|---:|---:|---:|---|
| `:app` | 1 | 3 | 0 | 0 | 0 | 1.72 s | `IntentRouteValidatorTest` (allowlist, `tomevo://` validation, private `file://` rejection) |
| `:core:ai:domain` | 8 | 48 | 0 | 0 | 0 | 9.18 s | Multi-provider routing, fallback, RAG grounding, prompt-injection defense, embedding isolation, `RuntimeAiCapabilityProbeTest` |
| `:core:ai:provider-evren` | 3 | 35 | 0 | 0 | 0 | 2.41 s | Optional EVREN provider MockWebServer, LAN diagnostics, bearer redaction, circuit breaker |
| `:core:ai:provider-openai` | 2 | 16 | 0 | 0 | 0 | 0.49 s | OpenAI-compatible & BYOK HTTP client, timeouts, malformed payload recovery |
| `:core:annotation` | 12 | 121 | 0 | 0 | 0 | 10.44 s | PDFBox-verified highlight/underline/strikeout/ink/text annotation export & round-trip, citation deep-links, XFDF/PDF write-back |
| `:core:common` | 5 | 20 | 0 | 0 | 0 | 0.73 s | `SafeLoggerTest` (secret redaction + release suppression), `AiContentFlagStoreTest`, EN/TR parity, preferences |
| `:core:database` | 13 | 31 | 0 | 0 | 0 | 11.88 s | Room `v1 → v13` full migration chain (`Migration1To2` … `Migration12To13`), FTS5 triggers, referential integrity |
| `:core:dictionary` | 19 | 208 | 0 | 0 | 0 | 14.35 s | Offline bilingual lookup, Turkish/English morphology & deinflection, LRU cache, multi-pack priority |
| `:core:document` | 5 | 22 | 0 | 0 | 0 | 0.57 s | SHA-256 revision identity, library indexing, metadata normalization, SAF persistence |
| `:core:ink` | 14 | 97 | 0 | 0 | 0 | 13.01 s | `StrokeCodec`, `PartialStrokeEraser`, `ShapeSnapRecognizer`, `SPenCriticalPathBenchmarkTest`, spatial index, lasso |
| `:core:input` | 6 | 36 | 0 | 0 | 0 | 0.43 s | `Phase5StylusInputTest` (all 8 S Pen Air Actions + Pen/Read separation), `HoverPipelineBenchmarkTest`, palm rejection |
| `:core:learning` | 16 | 55 | 0 | 0 | 0 | 18.36 s | `py-fsrs` reference oracle parity, `FsrsProductionHardeningTest` (DST/TZ, leap year, clock skew, corrupt JSON, deleted docs), `.apkg` codec, `LearningPerformanceBenchmarkTest` |
| `:core:pdf` | 11 | 49 | 0 | 0 | 0 | 18.33 s | `RevisionScopedPdfCaches`, `PdfCatalogParser`, `LargePdfStressAndCacheBenchmarkTest` (5–1,000 pages + 500p 2-col chunking), outline/bookmarks |
| `:core:pdf-edit` | 4 | 14 | 0 | 0 | 0 | 13.85 s | Page reorder, rotate, delete, duplicate, blank/image insert, merge/split, atomic working revision & Save As |
| `:core:security` | 1 | 5 | 0 | 0 | 0 | 0.28 s | Android Keystore / AES-GCM encryption, `.tomevo-backup` password wrapping, secret isolation |
| `:feature:ai-settings` | 1 | 8 | 0 | 0 | 0 | 0.58 s | Provider toggle, `NoAiProvider` default, consent switches, LAN configuration validation |
| `:feature:annotate` | 5 | 19 | 0 | 0 | 0 | 7.18 s | Margin notes, color swatches, quote/citation copy, research inbox integration |
| `:feature:dictionary` | 5 | 19 | 0 | 0 | 0 | 10.69 s | Hover dictionary popup, word selection lookup, one-tap flashcard creation |
| `:feature:learning` | 2 | 6 | 0 | 0 | 0 | 7.24 s | Vocabulary Studio study queue, FSRS rating transitions, Anki `.apkg` export |
| `:feature:reader` | 16 | 71 | 0 | 0 | 0 | 13.03 s | `AccessibilityAndAiReportUiTest` (tablet `1280x800dp` EN/TR a11y + AI flag dialog), `ReaderShortcutsTest` (`Ctrl+O/S/Shift+S/F/Z/Y/Esc`), dual-pane, dark mode, Reading Ruler |
| `:feature:research` | 7 | 61 | 0 | 0 | 0 | 4.68 s | BibTeX/RIS/CSL-JSON/Obsidian Markdown export, Research Notebook filtering, backup & BYOS conflict merge |
| **TOTAL (JVM/Robolectric)** | **156** | **944** | **0** | **0** | **0** | — | **100% PASS** |

---

## 2. Python Release, Dictionary & Utility Test Summary

| Test Suite | Command | Tests | Result | Duration |
|---|---|---:|---|---:|
| Release Engineering & Alignment | `python3 -m unittest discover -s tools/release -p 'test_*.py'` | 4 | **PASS** | 0.006 s |
| Dictionary Pack Builder | `python3 -m unittest discover -s tools/dictionary-pack-builder -p 'test_*.py'` | 1 | **PASS** | 0.009 s |
| Workspace Tooling Tests | `python3 -m unittest discover -s tools/tests -p 'test_*.py'` | 11 | **PASS** | 4.415 s |
| **TOTAL (Python)** | — | **16** | **PASS** | — |

---

## 3. Additional Static & Compilation Gates

| Check | Command | Result |
|---|---|---|
| Android Lint (Debug) | `./gradlew :app:lintDebug --console=plain` | **PASS** (0 errors, 22 non-blocking warnings) |
| Android Lint Vital (Smoke & Release) | `:app:lintVitalSmoke`, `:app:lintVitalRelease` | **PASS** (0 fatal/error issues) |
| Benchmark Module Compilation | `./gradlew :benchmark:compileBenchmarkKotlin --console=plain` | **PASS** |
| License & Third-Party Notices | `:app:exportReleaseDependencyInventory`, `build_notices.py --fetch-missing`, `:app:verifyReleaseNotices` | **PASS** (239 dependencies; 0 unresolved POM entries; 0 copyleft flags; 5 bundled notices) |
| Git Whitespace & Conflict Markers | `git diff --check` | **PASS** (clean) |

---

## 4. Phase 10 Regression Fixes Verified

1. **SEC-01 (`IntentRouteValidatorTest`):** Exported `MainActivity` now rejects arbitrary deep-link routes, malformed `tomevo://` IDs, and `file://` URIs pointing to `/data/data/`, `/data/user/`, `/proc/`, or app `dataDir`.
2. **SEC-02 (`SafeLoggerTest`):** Extended redaction for `x-goog-api-key`, `AIza…`, `sk-ant-…`, `sk-proj-…`, `password=`, and Basic Auth URLs; suppressed `Log.d` and raw exception messages in non-debuggable builds.
3. **PERF-01 (`LargePdfStressAndCacheBenchmarkTest`):** Revision-keyed `RevisionScopedPdfCaches` and hash-versioned `PdfThumbnailGenerator` with 64 MiB LRU disk pruning and automatic invalidation on PDF edit saves.
4. **SPEN-01 (`Phase5StylusInputTest`):** All 8 Samsung S Pen Air Actions (`click`, `double_click`, `swipe_up/down/left/right`, `circle_cw/ccw`) declared in `spen_remote_actions.xml` v1.2 with EN/TR labels, manifest `REMOTE_ACTION` intent-filter, and 6 reader actions with calm smooth scroll and strict Pen/Read separation.
5. **DEX-01 (`ReaderShortcutsTest`):** Added `Ctrl+O`, `Ctrl+S`, `Ctrl+Shift+S` across Reader, Page Organizer, and Library, plus `keyboard|navigation` in `MainActivity` `android:configChanges`.
6. **A11Y-01 (`AccessibilityAndAiReportUiTest`):** Eliminated mixed-language hardcoded English strings in `PageOrganizerScreen`, raised compact icon buttons to `48.dp`, and added `LiveRegionMode.Polite` progress announcements in Page Organizer, Ask PDF, and OCR sheets.
7. **POL-01 (`AiContentFlagStoreTest`, `AccessibilityAndAiReportUiTest`):** Added Google Play AI-Generated Content policy in-app flagging directly from all AI output surfaces (`AskPdfPanel`, `ExplanationCard`, `VisionAcademicHost`, `SocraticReadingSheet`) with local-only vs user-shared transparency and zero PDF/API-key leakage.

---

## 5. Explicitly Unverified Regressions (Deferred to Hardware / External Apps)

- **Physical Galaxy Tab S10 Ultra interactive acceptance** (`SM-X920` observed online via ADB running Android 16 / One UI 8.5, but intentionally not interrupted during user's active session): S Pen EMR latency, palm rejection, Hold-to-Snap, BLE Air Actions, DeX windowing, TalkBack live navigation, and on-device Macrobenchmark remain **UNVERIFIED**.
- **External desktop application interoperability:** Automated Apache PDFBox, SQLite `.apkg`, BibTeX/RIS, and Markdown round-trip tests pass, while live import into Adobe Acrobat/Foxit, Anki Desktop, Zotero, and Obsidian remains **UNVERIFIED**.
