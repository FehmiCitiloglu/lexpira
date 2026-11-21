# Vocabulary Source Linking & Resilience

## Preserving Context from Phase 4 to Phase 5

When a Phase 4 `VocabularyCapture` is converted via `DefaultLearningRepository.convertCaptureToNoteAndCards`:

- Preserves `sourceVocabularyCaptureId`, `surfaceForm`, `lemma`, `lexicalSenseId`, `contextualMeaning`, `alternativeMeanings`, `synonyms`, verbatim `sourceSentence`, `translatedSentence`, `pronunciationMetadata.ipa`, `documentId`, `documentRevision`, `documentAnchorId`, `pageIndex`, and `providerProvenance`.
- Captures a durable `documentTitleSnapshot` from `documents` at conversion time.

## Survival When a Source PDF Is Deleted or Revoked

- `learning_notes` intentionally has **no `ON DELETE CASCADE` foreign key** to `documents` or `vocabulary_captures`.
- Deleting a PDF from the library or revoking SAF permissions never deletes `learning_notes`, `study_cards`, `card_scheduling_states`, or `review_events`.
- Both `My Vocabulary` and `StudySessionScreen` check `DocumentRepository` live:
  - When available and not revoked: **Open Source** navigates directly to `Routes.reader(documentId, pageIndex, captureId)` where Phase 4's `VocabularySourceResolver` highlights or repairs the exact passage.
  - When deleted or access-revoked: displays a clear **`Source document unavailable (<title snapshot>)`** state and disables the jump button while retaining the full verbatim sentence, meaning, and study schedule.
