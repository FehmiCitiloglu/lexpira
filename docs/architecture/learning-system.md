# Learning System Architecture (Phase 5)

## Overview

Lexpira Phase 5 transforms Phase 4's contextual `VocabularyCapture` layer into an offline-first, evidence-informed spaced-repetition and active-recall system built in native Kotlin, Jetpack Compose, Material 3, Room, Jetpack Ink, Android TextToSpeech, and WorkManager.

## Module Topology

```text
app                         Navigation routes (VOCABULARY, STUDY_SESSION, CARD_EDITOR,
                            LEARNING_SETTINGS, DICTIONARY_PACKS) & Hilt composition root
feature:learning            Vocabulary Studio (5 adaptive tabs), Study Session UI,
                            S Pen Handwriting Pad, Card Editor, Learning Settings & Export
core:learning               Domain models & Room repositories, FSRS-6 scheduler,
                            StudyDayClock, ClozeEngine, CardTemplateRenderer,
                            CardGenerationService, LearningSessionManager,
                            AnswerEvaluationEngine, PracticeEngine, Analytics,
                            PronunciationService, EVREN Card Assistant & Validator,
                            CSV/TSV, Anki Text Exporter, LearningBackupService,
                            WorkManager Study Reminders
core:database (v6)          10 additive Phase 5 tables + MIGRATION_5_6 (v1-v5 intact)
```

Dependency direction strictly preserves `feature:* -> core:* -> core:common`. The FSRS scheduler (`core:learning/scheduler`) has zero dependency on Compose UI, Android views, or network state.

## Strict Separation of Concerns

| Concern | Owner | Storage / Lifecycle |
|---|---|---|
| PDF Source Document & Anchors | `core:document`, `core:annotation` | `documents`, `text_anchors` |
| Dictionary Lexicon & Packs | `core:dictionary` | External read-only SQLite packs |
| Phase 4 Vocabulary Captures | `core:dictionary` | `vocabulary_captures` (v4, untouched) |
| Learning Knowledge Notes | `core:learning` | `learning_notes` (v6, survives PDF deletion) |
| Derived Retrieval Cards | `core:learning` | `study_cards` (v6, 1..N per note) |
| Versioned Scheduler State | `core:learning/scheduler` | `card_scheduling_states` (v6) |
| Durable Review Audit Log | `core:learning/review` | `review_events` (v6, idempotent + rollback) |
| Ephemeral S Pen Answer Ink | `feature:learning` (`StudyHandwritingPad`) | In-memory Compose session state only |
| Ungraded Practice Attempts | `core:learning/evaluation` | `practice_attempts` (v6, isolated from FSRS) |
| Optional AI Suggestions | `core:learning/ai` | Explicit opt-in, validated, labeled `AiGenerated` |

## Offline-First & Privacy Guarantees

- All flashcard reviews, FSRS-6 scheduling, cloze rendering, offline TTS playback, S Pen handwriting recall, analytics, CSV/TSV/Anki export, and JSON backup/restore work with **zero network access** and **EVREN disabled**.
- `LearningSettings.offlineOnlyStudyMode` blocks even optional user-initiated AI card assistance.
- Ephemeral S Pen strokes are never persisted into PDF `ink_strokes` and never sent to any AI provider.
