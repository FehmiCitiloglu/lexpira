# Learning Note vs. Study Card Domain Model

## Separation of Knowledge and Retrieval Tasks

Phase 5 models lexical knowledge (`LearningNote`) separately from concrete retrieval tasks (`StudyCard`) and scheduling state (`CardSchedulingState`).

```text
VocabularyCapture (Phase 4, immutable occurrence)
        │  converted via DefaultLearningRepository.convertCaptureToNoteAndCards
        ▼
LearningNote (knowledge unit: lemma, senseId, contextual meaning, verbatim sourceSentence)
        │  1 : N
        ├── StudyCard [WORD_RECOGNITION]   ──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
        ├── StudyCard [REVERSE_TRANSLATION]──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
        ├── StudyCard [CONTEXTUAL_CLOZE]   ──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
        ├── StudyCard [LISTENING]          ──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
        ├── StudyCard [DISAMBIGUATION]     ──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
        └── StudyCard [SYNONYM_RECOGNITION]──► CardSchedulingState (FSRS-6) ──► ReviewEvent[]
```

## Sense-Specific Learning Rules

1. **No automatic sense merging:** Multiple senses of the same lemma (e.g., `bank` as financial institution vs. river shore vs. `bank on`) remain independent `LearningNote` rows distinguished by `lexicalSenseId`, `contextualMeaning`, and `sourceSentence`.
2. **Verbatim quote protection:** `LearningNote.sourceSentence` holds the exact quote extracted from the PDF. Editing a note keeps it locked behind an explicit unlock action; AI-generated examples are always stored in `additionalExamples` with `LexicalProvenance.AiGenerated`.
3. **Editing preserves history:** Updating a note's meaning, alternatives, synonyms, tags, or grammar note updates `learning_notes` without resetting or deleting `card_scheduling_states` or `review_events`.
4. **Duplicate detection & non-destructive merge:** `LearningNoteRepository.detectDuplicates` checks language pair, normalized lemma, `lexicalSenseId`, meaning equality, and source sentence. Intentional `mergeNotes(sourceNoteId, targetNoteId)` runs in a Room transaction, reassigns `study_cards` (`learningNoteId`, `siblingGroupId`) before removing the source note so **zero cards or review events are lost**, and preserves distinct source sentences as `AdditionalExample` entries.
5. **Deck deletion safety:** `DeckRepository.deleteDeckPreservingNotes` moves all cards to the fallback default deck (`Academic Vocabulary`) before deleting a custom deck so vocabulary notes and review history are never destroyed.
