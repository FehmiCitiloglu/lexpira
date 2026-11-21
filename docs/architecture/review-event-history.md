# Review Event History & Atomic Grading Integrity

## Durable Audit Log (`review_events`)

Every completed graded review writes a permanent row to `review_events`:

- `eventId` (PK): client-generated UUID providing strict idempotency against repeated rapid taps.
- `cardId`, `sessionId`, `grade` (`AGAIN`, `HARD`, `GOOD`, `EASY`).
- `reviewedAt` (UTC epoch millis), `studyDay` (`YYYY-MM-DD` under user's local rollover hour), `timeZoneId`.
- `previousDueAt`, `newDueAt`, `schedulerVersion`, `parametersVersion`.
- `previousStateSnapshotJson` and `resultingStateSnapshotJson`: complete serialized `SchedulerMemoryState` before and after grading.
- `responseDurationMs`: observational metadata only — never treated as recall evidence.
- `undone`: boolean flag set atomically on Undo so active statistics, replay, and exports ignore mis-taps while keeping an auditable log.

## Atomic Transaction Sequence (`DefaultLearningSessionManager.submitGrade`)

All mutations execute inside a single `db.withTransaction` block:

1. Check `reviewEventDao().byId(eventId)`; if already committed, return `wasDuplicateSubmission = true` with zero duplicate mutation.
2. Validate session status (`ACTIVE`/`PAUSED`) and verify `cardId == session.currentCardId`.
3. Load current `CardSchedulingStateEntity` and deck/card `SchedulerPreset`.
4. Invoke `SpacedRepetitionScheduler.schedule(...)`.
5. Compute and apply sibling burying (`buriedUntilStudyDay = studyDay`) when enabled in preset, recording buried sibling IDs inside `resultingStateSnapshot` metadata.
6. Insert `ReviewEventEntity` (`OnConflictStrategy.ABORT`).
7. Upsert updated `CardSchedulingStateEntity`.
8. Update `StudySessionEntity` (advancing `currentIndex`, removing newly buried siblings ahead in queue, and re-queuing short-term learning/relearning cards due within 20 minutes).
9. Commit atomically.

## Atomic Undo (`undoLastGrade`)

1. Fetches latest active `ReviewEvent` for the session.
2. Restores `previousStateSnapshot` verbatim to `card_scheduling_states`.
3. Marks the event `undone = true`.
4. Clears `buriedUntilStudyDay` on any sibling cards buried by that event.
5. Rewinds session index, counts, and status (`ACTIVE`).
