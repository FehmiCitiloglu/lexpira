# FSRS-6 Scheduler Reference Verification Tests

Test Suite: `core/learning/src/test/java/com/lexpira/core/learning/scheduler/Fsrs6SchedulerReferenceTest.kt`

## 1. Cross-Verification Against Official `open-spaced-repetition` Fixtures

| Reference Fixture | Source | Expected Reference Output | `Fsrs6Scheduler` Observed Output | Tolerance / Result |
|---|---|---|---|---|
| FSRS-6.1.0 13-review sequence (`6×G, 2×A, 5×G`) | `open-spaced-repetition/py-fsrs` (`tests/test_basic.py::test_review_card`) | `[0, 2, 11, 46, 163, 498, 0, 0, 2, 4, 7, 12, 21]` days | `[0, 2, 11, 46, 163, 498, 0, 0, 2, 4, 7, 12, 21]` days | **EXACT MATCH** |
| FSRS-6.1.0 Memo State (`A, 5×G` at `[0,0,1,3,8,21]`d) | `open-spaced-repetition/py-fsrs` (`tests/test_basic.py::test_memo_state`) | `S = 53.62691`, `D = 6.3574867` | Matches within `1e-4` | **PASS (`±1e-4`)** |
| FSRS-6.0.0 13-review live cross-check | Maven `io.github.open-spaced-repetition:fsrs:1.0.0` (`Scheduler`) | `[0, 4, 14, 45, 135, 372, 0, 0, 2, 5, 10, 20, 40]` days + step-by-step `S`, `D`, `due` | Every step `S` & `D` within `1e-6`, exact `due` `Instant` | **PASS (`±1e-6`)** |
| 10 same-day `EASY` reviews | `py-fsrs` / `java-fsrs` (`test_repeated_correct_reviews`) | `D == 1.0` | `1.0` | **EXACT MATCH** |

## 2. Edge-Case & Temporal Verification

- **Relearning Hard Step 0:** Verified 2-step `relearningSteps = [300s, 900s]` with 1-step `learningSteps = [60s]` produces `600_000 ms` (confirming fix of `java-fsrs:1.0.0` `learningSteps` indexing defect).
- **Spacing Effect & Overdue Cards:** Verified overdue successful recall produces strictly greater stability gain than on-time recall; repeated `EASY` grades clamp strictly at `maximumIntervalDays`.
- **Backward Device Clock Jump:** Verified reviewing at an earlier timestamp than `lastReviewAt` clamps elapsed days to `0`, keeping stability finite and retrievability `1.0`.
- **DST & Timezone Transitions (`StudyDayClock`):**
  - `America/New_York` spring-forward study day (`2026-03-07`, rollover 04:00): verified exact **23-hour** UTC span.
  - `America/New_York` fall-back study day (`2026-10-31`, rollover 04:00): verified exact **25-hour** UTC span.
  - `Europe/Istanbul` late-night `02:30` local (`23:30Z`) stays in prior study day; `04:05` local rolls over.
  - Timezone shift (`UTC` → `Asia/Tokyo`) preserves UTC `dueAt` while updating local study day.
- **Validation & Replay:** Unsorted review logs replay deterministically via `replayHistory`; invalid parameter lengths, out-of-bounds desired retention, `NaN` states, and unverified `"FSRS-7.0.0"` states are rejected cleanly.
