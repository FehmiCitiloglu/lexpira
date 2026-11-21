# Timezone, Midnight Rollover & DST Scheduling Correctness

Implemented in `core/learning/src/main/java/com/lexpira/core/learning/scheduler/StudyDayClock.kt`.

## Three Distinct Temporal Representations

1. **Authoritative Due & Review Timestamps (`Instant` / UTC epoch millis):**
   - `card_scheduling_states.dueAt`, `lastReviewAt`, and `review_events.reviewedAt` are always persisted as UTC epoch milliseconds.
   - Never uses naive `LocalDateTime` as durable scheduling state.
2. **User-Local Study Day (`LocalDate`, stored as ISO `YYYY-MM-DD`):**
   - Computed from `(instant, zoneId, dayStartHour)` where `dayStartHour` defaults to `4` (04:00 local time, configurable `0..12`).
   - Late-night reviews before 04:00 local time remain attributed to the previous study day so sibling burying and daily limits do not unexpectedly reset at 00:01.
3. **Session Display Date:**
   - Derived dynamically from the active `ZoneId`.

## Real-World Edge Cases Handled & Verified

- **DST Transitions:** `startOfStudyDay` and `endOfStudyDay` construct `ZonedDateTime` instants at `LocalTime.of(dayStartHour, 0)` rather than adding fixed 24-hour durations. Verified on `America/New_York` 23-hour spring-forward (`2026-03-07`→`2026-03-08`) and 25-hour fall-back (`2026-10-31`→`2026-11-01`) days.
- **Timezone Travel:** Changing `ZoneId` leaves underlying UTC `dueAt` intact while recomputing local study day cleanly.
- **Backward Device Clock Jumps:** `Fsrs6Scheduler` clamps `daysSinceLastReview = max(0, ChronoUnit.DAYS.between(last, now))` so negative elapsed intervals can never produce `NaN`, negative stability, or invalid retrievability.
- **Deterministic Tests:** All repositories, session managers, analytics, and backups inject `StudyDayClock` (`SystemStudyDayClock` in production, `FixedStudyDayClock` in tests).
