# Phase 5 Completion Report — Vocabulary Learning Studio, Contextual Flashcards, FSRS-6 Scheduling, Active Recall, S Pen Study Mode & Anki Interoperability

Date: 2026-11-20
Status: **Implementation complete; 706 automated tests green, 0 lint errors, debug APK built; physical Galaxy Tab S10 Ultra hardware validation UNVERIFIED (no connected device).**

> Note: This report documents the Phase 5 Vocabulary Learning Studio & FSRS implementation while preserving all prior Phase 1–4 and release-engineering polish work (two-document workspace, keyboard commands, PDF handoff, R8/notice gate, and 16 KiB alignment).

## 1. Delivered Functionality

### A. Room Database v6 & Safe Migrations (`:core:database`)
- Preserved all v1–v5 tables (`documents`, `ink_strokes`, `annotations`, `text_anchors`, `vocabulary_captures`, `vocabulary_reviews`, etc.) untouched.
- Added 10 Phase 5 learning tables in Room schema v6 (`core/database/schemas/com.lexpira.core.database.LexpiraDatabase/6.json`): `scheduler_presets`, `learning_decks`, `learning_notes`, `learning_card_templates`, `study_cards`, `card_scheduling_states`, `review_events`, `study_sessions`, `practice_attempts`, and `learning_settings`.
- Implemented and verified `MIGRATION_5_6` alongside the full v1→v6 migration chain (`LearningMigrationTest`).
- `learning_notes` holds no cascading delete FK to `documents` or `vocabulary_captures`, ensuring vocabulary and review history always survive PDF deletion or permission revocation.

### B. Learning Note vs. Study Card Domain & Phase 4 Bridge (`:core:learning/domain`)
- Strict domain separation of `LearningNote`, `StudyCard` (1..N independent retrieval tasks per note), `SchedulerMemoryState`, `ReviewEvent`, and `PracticeAttempt`.
- Implemented `DefaultLearningRepository` converting Phase 4 `VocabularyCapture`s into sense-specific `LearningNote`s and quality-guarded `StudyCard`s while preserving verbatim source sentences, document title snapshots, page indices, anchors, and lexical/AI provenance.
- Implemented sense-aware duplicate detection (`detectDuplicates`) and intentional transactional non-destructive merge (`mergeNotes`) that moves cards and preserves all review events while appending distinct sentences as `AdditionalExample`s.

### C. Verified FSRS-6 Scheduler & Timezone/DST Engine (`:core:learning/scheduler`)
- Evaluated `FSRS-Kotlin`, `java-fsrs:1.0.0`, and `fsrs-rs` (see `docs/research/fsrs-implementation-evaluation.md`).
- Implemented pure-Kotlin, zero-runtime-dependency `Fsrs6Scheduler` pinning **FSRS-6.1.0** (`DEFAULT_6_1_0` 21-parameter vector, desired retention default `0.90`) and supporting **FSRS-6.0.0** for exact cross-verification.
- Fixed two verified bugs observed in `java-fsrs:1.0.0` (`relearningSteps` in Hard step 0 and fuzz interval range calculation).
- Cross-verified against official `open-spaced-repetition/py-fsrs` reference vectors (`1e-4`) and live Maven `io.github.open-spaced-repetition:fsrs:1.0.0` (`testImplementation` oracle, `1e-6`).
- Explicitly rejects unverified algorithm versions such as FSRS-7 until verified.
- Implemented `StudyDayClock` separating UTC `Instant` timestamps from user-local study days (configurable 04:00 rollover), verified across 23-hour spring-forward and 25-hour fall-back DST transitions, timezone changes, and backward device clock jumps.

### D. Transactional Review Sessions, Four-Button Grading & Sibling Burying (`:core:learning/review`)
- Implemented `DefaultLearningSessionManager` with persistent Room sessions (`study_sessions`) surviving process death, pause/resume, and manual termination without auto-grading.
- Atomic Room transactions in `submitGrade` enforce `eventId` idempotency (preventing double-tap duplicate grading), write durable `ReviewEvent`s with pre/post snapshots, update `card_scheduling_states`, apply configurable study-day sibling burying, and re-queue short-term learning/relearning cards.
- Atomic `undoLastGrade` restores the exact previous FSRS memory state, marks the event undone, unburies affected siblings, and rewinds session state.

### E. Card Templates & Span-Aware Cloze Engine (`:core:learning/templates`)
- Implemented `CardTemplateRenderer` and `DefaultCardGenerationService` supporting all 6 card types: `WORD_RECOGNITION`, `REVERSE_TRANSLATION`, `CONTEXTUAL_CLOZE`, `LISTENING_RECOGNITION`, `MEANING_DISAMBIGUATION`, and `SYNONYM_RECOGNITION`.
- Enforced data quality guards: skips nonsensical reverse cards, skips synonym cards without verified synonyms, and never guesses ambiguous clozes.
- Implemented `ClozeEngine`: exact offset support, word-boundary enforcement (`"run"` never removed from `"runtime"`), multiword expressions, inflected forms, Unicode & Turkish casing (`İ`/`i`/`I`/`ı`), multiple-occurrence ambiguity detection, OCR uncertainty preservation, and Anki `{{c1::...}}` output.

### F. Tablet-First Vocabulary Studio, S Pen Study Mode & Offline Pronunciation (`:feature:learning`, `:core:learning/audio`)
- Adaptive Material 3 `VocabularyStudioScreen` (`NavigationRail` >= 840 dp for Galaxy Tab S10 Ultra; `NavigationBar` on compact screens) with all 5 sections: **Today**, **My Vocabulary**, **Decks**, **Practice**, and **Insights**, plus **Packs & Tools** access preserving all Phase 4 Dictionary Pack and ML Kit tools.
- `StudySessionScreen`: large readable question/answer UI, distraction-free fullscreen mode, hardware keyboard shortcuts (`Space`/`Enter`, `1`–`4`, `U`/`Ctrl+Z`, `R`, `H`, `F`, `/`), one-time FSRS grading onboarding banner, live interval previews, undo, pause/resume, and safe source passage navigation (`Source document unavailable` when PDF removed).
- `StudyHandwritingPad`: reuses Phase 2's native Jetpack Ink `InkOverlayView` (Pen, Eraser, Clear, dark-mode contrast, palm rejection, stylus-only toggle so fingers scroll) strictly isolated in session memory — never touches PDF `ink_strokes` or EVREN.
- `AndroidPronunciationService`: offline-first Android `TextToSpeech` supporting word/sentence/repeat playback, speech rate (`0.5x`–`1.5x`), offline voice discovery/selection, and graceful unavailable handling.
- `CardEditorScreen`: edits notes without losing review history, protects verbatim `sourceSentence` behind explicit unlock, resolves ambiguous clozes, manages derived cards/decks/resets, detects & merges duplicates, and integrates optional EVREN assistance.

### G. Practice Engine, Honest Analytics, Optional EVREN Assist & Reminders
- `PracticeEngine` & `DefaultAnswerEvaluationEngine`: 6 non-FSRS practice modes (`CONTEXT_COMPLETION`, `MEANING_SELECTION`, `REVERSE_TRANSLATION`, `SYNONYM_SELECTION`, `LISTENING_CHALLENGE`, `HANDWRITTEN_RECALL`) with credible distractors, verified explanations, deterministic normalized match explanations strictly separated from self-rating, and zero mutation of FSRS states.
- `DefaultLearningStatisticsRepository`: explicitly separates inventory counts, observed recall outcomes (`isSampleSizeLimited` when `< 20` reviews), FSRS-6 model-based retrievability estimates, 14-day upcoming workload, difficult/lapsed cards, domain/document breakdowns, and practice counts. Zero guilt or streak pressure.
- `AiCardSuggestionService` & `AiCardSuggestionValidator`: opt-in EVREN assistant reusing `core:ai:domain`, exact JSON preview before sending, offline-only mode block, XSS/markup/prompt-injection/duplicate-distractor rejection, `AiGenerated` provenance labeling, and verbatim PDF quote protection.
- `StudyReminderManager` & `StudyReminderWorker`: optional WorkManager reminders (no exact-alarm permission), Android 13+ `POST_NOTIFICATIONS` requested only on explicit opt-in, quiet hours, minimum due cards, per-study-day deduplication, and neutral EN/TR messages.

### H. Anki Interoperability, CSV/TSV & Versioned JSON Backup (`:core:learning/interoperability`)
- `CsvTsvCodec`: RFC 4180 UTF-8 (no BOM) CSV/TSV export & round-trip import preserving quotes, newlines, Turkish characters, and `StableId` duplicate safety.
- `AnkiTextExporter`: Anki 2.1.54+ headered TSV exports (`Basic`, `Basic (and reversed card)`, `Cloze` with `{{c1::...}}`, `#guid column:1`, `#tags column:4`) plus built-in Anki Import Guide. Binary `.apkg` is explicitly deferred (see `docs/research/anki-compatibility.md`).
- `LearningBackupService`: versioned JSON backup/restore covering notes, cards, decks, templates, presets, FSRS scheduling states, review events, and learning settings. Credential-free, PDF-byte-free, size-capped (32 MiB), dry-run validated, path-traversal hardened, and transactionally restored with selectable conflict resolution.

## 2. Verification Summary

- **JVM / Robolectric / Compose Tests:** **706 passed**, 0 failures, 0 errors, 0 skips (`./gradlew testDebugUnitTest`).
- **Python Release & Pack Builder Tests:** **4 passed**, 0 failures.
- **Android Lint:** **0 errors, 0 source warnings** (13 Gradle dependency/target advisories only).
- **Third-Party Dependency Notice Gate:** **PASSED** (`235 dependencies`, `0 unresolved POM license entries`, `0 copyleft flags`).
- **Debug APK:** Built cleanly at `app/build/outputs/apk/debug/app-debug.apk`.
- **1,000 Notes / 10,000 Study Cards Benchmark:** Queue generation `112 ms`, atomic FSRS grade `6 ms`, indexed search `< 1 ms`, analytics `115 ms`, 10k CSV export `79 ms`, full JSON backup `185 ms`, clean-install restore `1,004 ms` (see `docs/testing/learning-performance.md`).

## 3. Known Limitations & Pending Validations

1. **Physical Galaxy Tab S10 Ultra Hardware Validation (UNVERIFIED):** No Android device was connected during implementation. Real S Pen latency/palm rejection on `StudyHandwritingPad`, DeX windowing, TalkBack, real device TTS voices, and on-device performance must be validated on hardware.
2. **Binary `.apkg` Export (DEFERRED):** Deferred per Section 28 because Anki Desktop is not installed in this environment to perform real client import verification; verified Anki 2.1.54+ headered TSV exports (`Basic`, `Reversed`, `Cloze`) are delivered instead.
3. **Live EVREN Inference (UNVERIFIED):** Not exercised against live remote endpoints without user BYOK credentials; covered by automated fake-provider consent, privacy, offline, and validation tests.
4. **FSRS-7 (NOT CLAIMED):** Intentionally excluded until FSRS-7's 34-parameter / `stability_fast` format stabilizes and a verified migration path is tested.

## 4. Phase 5 Documentation Index

- `docs/research/phase-5-readiness.md`
- `docs/research/fsrs-implementation-evaluation.md`
- `docs/research/anki-compatibility.md`
- `docs/architecture/learning-system.md`
- `docs/architecture/learning-note-model.md`
- `docs/architecture/card-template-system.md`
- `docs/architecture/fsrs-scheduler.md`
- `docs/architecture/review-event-history.md`
- `docs/architecture/study-session-manager.md`
- `docs/architecture/scheduling-timezones.md`
- `docs/architecture/vocabulary-source-linking.md`
- `docs/architecture/import-export.md`
- `docs/ux/vocabulary-studio.md`
- `docs/ux/study-session.md`
- `docs/testing/phase-5-results.md`
- `docs/testing/scheduler-reference-tests.md`
- `docs/testing/learning-performance.md`
- `docs/PHASE_5_COMPLETION.md`
