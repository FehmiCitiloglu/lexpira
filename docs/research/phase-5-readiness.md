# Phase 5 Readiness Audit — Vocabulary Learning Studio & FSRS

Date: 2026-11-20
Auditor: Autonomous Android Engineering Agent
Target Device Class: Samsung Galaxy Tab S10 Ultra (minSdk 28, compileSdk 37, targetSdk 36)

## 1. Repository & Build Verification

- **Gradle / Toolchain:** Gradle 9.8.1, AGP 9.4.1, Kotlin 2.4.21, KSP 2.3.12, Hilt 2.60.1, Compose BOM 2026.09.00, Room 2.8.5, Jetpack Ink 1.0.0, AndroidX PDF 1.0.0-beta01.
- **JDK:** Android Studio JBR OpenJDK 25.0.4 (`/Applications/Android Studio.app/Contents/jbr/Contents/Home`).
- **Baseline Test Suite:** `./gradlew testDebugUnitTest --console=plain` succeeded (exit code 0, all existing Phase 1–4 and release-polish unit/Robolectric/Compose tests green).
- **Existing Modules (21):** `:app`, `:core:common`, `:core:designsystem`, `:core:database`, `:core:document`, `:core:pdf`, `:core:input`, `:core:ink`, `:core:annotation`, `:core:dictionary`, `:core:security`, `:core:ai:api`, `:core:ai:domain`, `:core:ai:provider-evren`, `:core:ai:provider-openai`, `:feature:library`, `:feature:reader`, `:feature:settings`, `:feature:ai-settings`, `:feature:annotate`, `:feature:research`, `:feature:dictionary`.
- **Database Version:** Room `LexpiraDatabase` currently at **version 5** with exported schemas `1.json` through `5.json` under `core/database/schemas/com.lexpira.core.database.LexpiraDatabase/`.
- **Hardware Status:** `adb devices -l` reports **no physical Android device connected**. All physical Galaxy Tab S10 Ultra S Pen / DeX / TalkBack / real-device latency validations remain **Requires physical device validation**.
- **Anki Desktop Environment:** `anki` CLI/app is not installed locally in this workstation environment. Text/TSV/CSV Anki compatibility must be verified via strict parser/spec round-trip tests; binary `.apkg` support will not be claimed unless genuinely verified against real Anki.

## 2. Prerequisite Classification Matrix

| Area / Prerequisite | Classification | Observed Evidence & Notes |
|---|---|---|
| Phase 1 Native PDF Reader & Reading Themes | **Verified and working** | `core:pdf`, `core:document`, `feature:reader`, `feature:library` compile and pass existing JVM/Robolectric tests. |
| Phase 1 & 4 EVREN / OpenAI AI Provider Infrastructure | **Verified and working** | `core:ai:api`, `core:ai:domain`, `core:ai:provider-evren`, `core:ai:provider-openai`, `DefaultAIProviderRegistry`, `DefaultAiRequestRouter`, `AiResponseCache`, `AiUsageRecorder`, Keystore `CredentialStore` all present and tested. |
| Phase 2 S Pen Ink Engine & Palm Rejection | **Verified and working** (software); **Requires physical device validation** (hardware) | `core:ink` (`InkOverlayView`, `WetStrokeSurface`, `CompletedStrokesView`, `InkToolStateMachine`, `BuiltInBrushPresets`) provides low-latency vector ink with stylus-only mode and palm rejection. Reusable for ephemeral S Pen study canvas without persisting to `ink_strokes`. |
| Phase 3 Semantic Document Anchors & Research Notebook | **Verified and working** | `core:annotation` (`DocumentTextAnchor`, `AnchorResolver`, `ReanchorService`, `JsonBackupService`) and `feature:research` present and tested. |
| Phase 4 Sense-Based Dictionary & `VocabularyCapture` | **Verified and working** | `core:dictionary` (`VocabularyCapture`, `RoomVocabularyCaptureRepository`, `VocabularySourceResolver`, `LexicalEntry`, `LexicalSense`, `LexicalProvenance`, `DefaultWordNormalizer`, EN/TR morphology analyzers) and `vocabulary_captures` table (Room v4) exist and preserve verbatim sentences, senses, anchors, and provenance. |
| Phase 4 Pronunciation (`TextToSpeech`) | **Partially implemented** | `feature/dictionary/LocalSpeech.kt` supports basic offline TTS `speak(text, language)`, but lacks voice selection, speech rate controls, sentence playback helpers, installed-language queries, and clean core abstraction (`PronunciationService`). |
| Phase 4 Flashcard Review (`VocabularyReviewEntity` / `ReviewScheduler`) | **Partially implemented** | Room v5 has a minimal `vocabulary_reviews` table using a simple SM-2-style formula (`ReviewScheduler`) coupled 1:1 to `captureId` with no Note vs Card separation, no FSRS, no durable review event log, no undo, no sessions, no cloze, no sibling burying, no decks, no analytics, and no Anki/CSV export. |
| Learning Note vs Study Card Domain Model | **Missing** | Must be added in Room v6 (`learning_notes`, `study_cards`, `learning_decks`, `learning_card_templates`, `card_scheduling_states`, `review_events`, `study_sessions`, `practice_attempts`, `scheduler_presets`) with safe `MIGRATION_5_6` and `VocabularyCaptureMigrationService`. |
| Verified FSRS-6 Scheduler & Timezone Study-Day Engine | **Missing** | Must evaluate open-spaced-repetition implementations (`FSRS-Kotlin`, `java-fsrs`, `py-fsrs`, `fsrs-rs`), pin FSRS-6, implement clean adapter + UTC/local study-day clock, and verify against official reference vectors. |
| Cloze Deletion Engine (Span-Aware) | **Missing** | Needs exact offset/word-boundary/Unicode/Turkish/multiword/ambiguity-safe implementation. |
| S Pen Study Mode (Ephemeral Handwriting Recall) | **Missing** | Needs study-session handwriting pad reusing `core:ink` without touching PDF annotations or EVREN. |
| Practice / Quiz Engine & Answer Evaluation | **Missing** | Needs separate non-FSRS practice modes + deterministic normalized matching strictly separated from self-rating. |
| Optional EVREN Card Assistant & Validation Layer | **Missing** | Needs explicit-consent AI suggestion workflow reusing `core:ai:domain` with deterministic validation and AI labeling. |
| Vocabulary Studio Tablet UX, Analytics & Reminders | **Missing** | Needs Material 3 adaptive 5-section Studio (`Today`, `My Vocabulary`, `Decks`, `Practice`, `Insights`), focused Study Session UI, Card Editor, Learning Settings, and WorkManager-based respectful reminders. |
| CSV/TSV, Anki Text Export & Learning JSON Backup/Restore | **Missing** | Needs RFC 4180 UTF-8 CSV/TSV, Anki 2.1.54+ headered text exports (Basic/Reversed/Cloze), and versioned transactional JSON learning backup/restore. |
| Release Dependency Notice Gate | **Verified and working** | `app/build.gradle.kts` (`verifyReleaseNotices`) and `tools/release/build_notices.py` enforce exact third-party runtime dependency inventory; any new runtime dependency (e.g., `androidx.work:work-runtime-ktx`) must update `app/src/main/assets/legal/third-party.txt`. |
| Physical Samsung Galaxy Tab S10 Ultra Hardware Checks | **Requires physical device validation** | No physical tablet attached. S Pen latency, hover feel, palm rejection ergonomics, DeX windowing, TalkBack, and real TTS voices on hardware must be reported as unverified until run on hardware. |

## 3. Readiness Decision

All Phase 1–4 foundations required for Phase 5 (`VocabularyCapture`, `DocumentTextAnchor`, `VocabularySourceResolver`, `core:ink`, `core:ai:domain`, Room v5 with exported schemas) are **verified and working**. Phase 5 can proceed directly without rewriting any prior phase:

1. Preserve all v1–v5 Room tables and Phase 4 dictionary/pack/language-tool flows intact.
2. Add Room v6 (`MIGRATION_5_6`) for the dedicated Phase 5 learning schema.
3. Introduce `:core:learning` and `:feature:learning` following existing module dependency rules (`feature:* -> core:* -> core:common`).
4. Wire `Routes.VOCABULARY` to the full Phase 5 Vocabulary Studio while retaining full access to Phase 4 Dictionary Packs & Google Language Tools inside the Studio.
