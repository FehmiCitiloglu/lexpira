# Study Session Manager Architecture

## Durable Session Lifecycle (`study_sessions`)

Implemented in `core/learning/src/main/java/com/lexpira/core/learning/review/LearningSessionManager.kt` (`DefaultLearningSessionManager`).

Sessions have stable UUID identifiers and persist their ordered `queueCardIds`, `currentIndex`, `completedCardIds`, daily limits (`newCardsLimit`, `reviewCardsLimit`), and grade counters to Room on start and on every grade, pause, resume, undo, or termination.

### Session States

- `ACTIVE`: user is reviewing cards; survives process death and configuration changes without rebuilding the queue on Compose recompositions.
- `PAUSED`: user paused review; completed reviews remain committed, active card is NOT auto-graded, and session resumes cleanly at the same `currentIndex`.
- `COMPLETED`: queue exhausted; displays summary with option to Undo the final rating.
- `TERMINATED`: manually ended early without grading the active unrevealed/unrated card.

### Queue Construction & Sibling Burying

1. Loads active, non-suspended cards whose `buriedUntilStudyDay` is null or `< todayStudyDay`.
2. Partitions into short-term due (`LEARNING`/`RELEARNING` with `dueAt <= now`), due `REVIEW` cards (capped by remaining `maxReviewsPerDay`), and `NEW` cards (capped by `newCardsPerDay`).
3. Orders according to `SchedulerConfiguration.reviewOrder` (`DUE_DATE_ASC`, `OVERDUE_FIRST`, `NEW_FIRST`, `MIXED`).
4. Applies configurable sibling burying (`buryNewSiblings`, `buryReviewSiblings`) both during initial queue creation and transactionally upon grading a card, storing `buriedUntilStudyDay = studyDay` on sibling `study_cards` rows so they automatically unbury at the next local study-day boundary without ever being deleted.
5. Cards remaining in short-term `LEARNING` or `RELEARNING` steps (interval <= 20 minutes) are re-queued at the end of the active session queue.
