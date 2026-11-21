# FSRS-6 Scheduler Architecture

## Algorithm & Pinned Parameters

Lexpira Phase 5 pins **FSRS-6** (`Fsrs6Scheduler`, `core/learning/src/main/java/com/lexpira/core/learning/scheduler/Fsrs6Scheduler.kt`) implementing the official DSR (Difficulty, Stability, Retrievability) memory model with 21 parameters (`w[0..20]`):

- **Default pinned version:** `FSRS-6.1.0` (`parametersVersion = "fsrs-6.1.0-default"`), matching `open-spaced-repetition/fsrs-rs` `FSRS6_DEFAULT_PARAMETERS`, `py-fsrs`, and Anki 25.07+:
  `[0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542]`
- **Supported legacy reference version:** `FSRS-6.0.0` (`parametersVersion = "fsrs-6.0.0-default"`), matching `java-fsrs:1.0.0`.
- **FSRS-7 status:** Explicitly NOT advertised or enabled. `validateState` and `validateConfiguration` reject unverified versions (such as `"FSRS-7.0.0"`) because FSRS-7 introduces an additional fast-stability trace (`stability_fast`) and 34 parameters requiring a dedicated migration.

## Core Equations

- **Forgetting curve:** `DECAY = -w[20]`, `FACTOR = 0.9^(1 / DECAY) - 1`, `R(t, S) = (1 + FACTOR * t / S)^DECAY`.
- **Interval inversion:** `I = round((S / FACTOR) * (DR^(1 / DECAY) - 1))`, clamped to `[1, maximumIntervalDays]`. Default desired retention `DR = 0.90`.
- **Initial memory trace:** `S_0(G) = max(w[G-1], 0.001)`, `D_0(G) = clamp(w[4] - exp(w[5]*(G-1)) + 1, 1, 10)`.
- **Short-term stability (same-day reviews, elapsed days < 1):** `S' = S * exp(w[17] * (G - 3 + w[18])) * S^(-w[19])` (with growth factor floored at `1.0` for Hard/Good/Easy in FSRS-6.1.0).
- **Difficulty update:** Linear damping `(10 - D) * (-w[6] * (G - 3)) / 9` + mean reversion toward `D_0(Easy)` weighted by `w[7]`, clamped to `[1, 10]`.
- **Long-term recall stability:** `S_r' = S * (1 + exp(w[8]) * (11 - D) * S^(-w[9]) * (exp((1 - R) * w[10]) - 1) * hardPenalty * easyBonus)`.
- **Post-lapse stability (`AGAIN`):** `min(w[11] * D^(-w[12]) * ((S+1)^w[13] - 1) * exp((1 - R) * w[14]), S / exp(w[17] * w[18]))`.
- **Interval fuzzing:** Applied only to graduated `REVIEW` cards with intervals >= 2.5 days, using injectable deterministic randomness in tests and disabled during live button previews.

## Preset Changes & Historical Replay

Moving a card to another deck updates `schedulerPresetId` for future reviews while preserving existing memory state and review history. Reassigning a deck preset with `replayHistory = true` deterministically replays all active `ReviewEvent`s in chronological order through `SpacedRepetitionScheduler.replayHistory`.
