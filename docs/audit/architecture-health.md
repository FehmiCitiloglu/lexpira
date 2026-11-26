# Lexpira / Tomevo — Architecture Health Audit

**Date:** 2026-11-26
**Scope:** Full 26-module Android repository (`:app`, 15 `:core:*` modules, 9 `:feature:*` modules, `:benchmark`).

---

## 1. Module Graph & Separation of Concerns

| Layer | Modules | Assessment |
|---|---|---|
| **Application Shell** | `:app` | Clean composition root (`LexpiraApplication`, `MainActivity`, `IntentRouteValidator`, `LexpiraApp` `NavHost`, `AboutScreen`). Zero business logic in Activity. |
| **Shared Foundation** | `:core:common`, `:core:designsystem`, `:core:security`, `:core:database` | Clean unidirectional dependencies. `SafeLogger`, `AppStrings` (EN/TR), `AiContentFlagStore`, `KeystoreCredentialStore`, and Room `v13` (`exportSchema = true`, `1.json`–`13.json`) are isolated cleanly. |
| **Document & PDF** | `:core:document`, `:core:pdf`, `:core:pdf-edit` | **Healthy boundary:** Read engine (`DocumentEngine` / `AndroidxPdfEngine`) is strictly decoupled from mutation engine (`PdfEditEngine` / `pdfbox-android`). `androidx.pdf:1.0.0-beta01` is isolated inside `:core:pdf`. Revision-scoped caches (`RevisionScopedPdfCaches`) added in Phase 10 prevent cross-revision staleness. |
| **Stylus & Ink** | `:core:input`, `:core:ink` | Pure-Kotlin testable gesture state machines (`StylusGestureController`, `DocumentGestureStateMachine`, `HoverButtonScrollController`, `HoverWordPipeline`, `SpenAirActionBridge`, `ShapeSnapRecognizer`, `PartialStrokeEraser`). Zero Compose recomposition on wet ink motion path. |
| **Academic & Learning** | `:core:annotation`, `:core:dictionary`, `:core:learning` | Clean domain models, FSRS-6.1.0 reference-verified scheduler, unified `.tomevo-backup` & BYOS sync engine. |
| **Multi-Provider AI** | `:core:ai:api`, `:core:ai:domain`, `:core:ai:provider-evren`, `:core:ai:provider-openai` | **Multi-provider integrity preserved:** `NoAiProvider` (`"disabled"`) remains default; EVREN, OpenAI Chat/Responses, Anthropic Messages, Google Gemini Native, Ollama Native, LM Studio, and custom OpenAI-compatible adapters coexist without single-vendor lock-in. |
| **Features** | `:feature:library`, `:feature:reader`, `:feature:annotate`, `:feature:research`, `:feature:dictionary`, `:feature:learning`, `:feature:settings`, `:feature:ai-settings` | Clean Hilt ViewModels; shared adaptive navigation & Material 3 surfaces. |
| **Performance** | `:benchmark` | Isolated `com.android.test` Macrobenchmark & Baseline Profile generator module (zero test-only deps leaked into `:app` release APK/AAB). |

---

## 2. Database & Migration Health

- **Schema Version:** `v13` (`LexpiraDatabase.kt`), with all 13 exported schemas committed under `core/database/schemas/com.lexpira.core.database.LexpiraDatabase/1.json` through `13.json`.
- **Migration Chain:** Explicit deterministic migrations `MIGRATION_1_2` through `MIGRATION_12_13`; zero `fallbackToDestructiveMigration` anywhere in production code.
- **Verification:** Stepwise and full `v1 → v13` `MigrationTestHelper` tests verified under `:core:database:testDebugUnitTest`.
- **FTS4 Cascade Guard:** Virtual FTS4 tables (`pdf_page_fts`, `research_chunks_fts`, `research_fts`) are purged explicitly in `DefaultDocumentRepository.delete()` and invalidated on PDF revision commit.

---

## 3. Dependency, License & Native Binary Health

- **Toolchain:** AGP `9.4.1`, Kotlin `2.4.21`, KSP `2.3.12`, Hilt `2.60.1`, Room `2.8.5`, Compose BOM `2026.09.00`, `compileSdk = 37`, `targetSdk = 36`, `minSdk = 28`.
- **License Gate:** `verifyReleaseNotices` + `tools/release/build_notices.py` enforces exact 1-to-1 match against `releaseRuntimeClasspath` with **0 unresolved licenses** and **0 copyleft (GPL/AGPL/LGPL) flags**. Zero MuPDF or OpenJPEG native binaries.
- **Native 16 KiB Alignment:** Verified independently by `tools/release/audit_native_alignment.py` (64-bit ELF `PT_LOAD` alignment ≥ 16,384 bytes) and `zipalign -c -P 16 4` across `app-smoke.apk` and `app-release.aab`.
- **Baseline Profiles:** `androidx.profileinstaller:1.4.1` (Apache-2.0) + `app/src/main/baseline-prof.txt` packaged into release/smoke builds.

---

## 4. Technical Debt & Watchlist (Non-Blocking P2/P3)

1. **`ReaderScreen.kt` file size (~6,190 lines):** Functionally sound and covered by regression tests, but a candidate for post-release decomposition into smaller composable files (`ReaderTopBar.kt`, `ReaderOverlays.kt`, `ReaderDialogs.kt`) to ease future maintenance.
2. **`androidx.pdf:1.0.0-beta01` stability:** Still a beta library; all calls remain properly encapsulated inside `:core:pdf` so upstream API changes stay localized.
3. **Gradle 10 deprecation notices:** Standard AGP/Gradle 9.x warning output; monitor ahead of future Gradle major upgrades.
4. **No automated hardware CI farm:** Physical S Pen, DeX, and AICore checks require manual execution on Samsung Galaxy Tab S10 Ultra using `tools/connect-tablet.sh`.
