# FSRS Implementation Evaluation

Date: 2026-11-20

## Candidates Evaluated

| Candidate | Algorithm Version | License | Packaging / Android Fit | Findings |
|---|---|---|---|---|
| `open-spaced-repetition/FSRS-Kotlin` | FSRS-6 (partial) | MIT | Source-only (not published on Maven Central) | Uses naive `LocalDateTime` instead of UTC `Instant` (conflicts with Section 12 DST/timezone rules); no learning/relearning step machine or historical replay helper. |
| `open-spaced-repetition/java-fsrs` (`io.github.open-spaced-repetition:fsrs:1.0.0`) | FSRS-6.0.0 | MIT | Maven Central, JVM 17 | Clean UTC `Instant` API, **but**: (1) pulls runtime Jackson 2.15.3 + `jackson-datatype-jsr310:2.19.2` (~2 MB reflection library conflicting with R8 minimal footprint & kotlinx.serialization), (2) uses older FSRS-6.0.0 weights (`0.2172...`) instead of FSRS-6.1.0 (`0.212...`), (3) contains two verified source bugs in `Scheduler.java`: line 558 reads `learningSteps` instead of `relearningSteps` in `RELEARNING/HARD` step 0, and line 198 computes `min(ivl, end - start)` instead of `min(ivl, end) - start` in fuzzing. |
| `open-spaced-repetition/fsrs-rs` (Rust + UniFFI/JNI) | FSRS-6 / FSRS-7 | MIT / Apache-2.0 | Native `.so` bridge | High build/NDK complexity across 16 KiB aligned Android ABIs (`arm64-v8a`, `x86_64`) unnecessary for pure scalar scheduling math (which executes in <0.1 ms in Kotlin). |
| **Selected: Clean-room pure-Kotlin `Fsrs6Scheduler` cross-verified against `py-fsrs` + `java-fsrs:1.0.0`** | **FSRS-6.1.0 (default) & FSRS-6.0.0** | Project native Kotlin (spec MIT) | Zero extra runtime dependencies; `io.github.open-spaced-repetition:fsrs:1.0.0` pinned as `testImplementation` oracle | Implements canonical 21-parameter FSRS-6 equations from `py-fsrs` / `fsrs-rs`, uses UTC `Instant` + injectable `StudyDayClock`, fixes both `java-fsrs:1.0.0` bugs, supports deterministic replay, and passes exact numerical cross-checks against both `py-fsrs` reference vectors (`1e-4`) and live `java-fsrs:1.0.0` oracle (`1e-6`). |

## Decision

Pin **FSRS-6.1.0** (`Fsrs6Parameters.DEFAULT_6_1_0`) as the default algorithm inside `Fsrs6Scheduler`, behind the algorithm-isolated `SpacedRepetitionScheduler` interface. Do **not** advertise or enable FSRS-7 until its 34-parameter / `stability_fast` specification stabilizes and a dedicated migration strategy is verified.
