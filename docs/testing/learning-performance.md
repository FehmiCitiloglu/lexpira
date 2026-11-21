# Phase 5 Learning Performance Measurements

Test Suite: `core/learning/src/test/java/com/lexpira/core/learning/performance/LearningPerformanceBenchmarkTest.kt`
Environment: macOS workstation, OpenJDK 25.0.4, Robolectric 4.17 in-memory Room/SQLite (`allowMainThreadQueries`).

> **Honesty Note:** These are actual measured JVM/Robolectric SQLite timings from the test run on 2026-11-20. Physical Samsung Galaxy Tab S10 Ultra frame timings, disk fsync latencies, and real-device memory profiling remain **unverified** without a connected device.

## Measured Results — 1,000 Learning Notes / 10,000 Study Cards

Dataset characteristics: 1,000 learning notes (2 distinct senses per lemma across 10 simulated source PDFs), 10,000 active study cards spanning all 6 `CardType`s, 10,000 FSRS-6 `CardSchedulingState` rows (half `REVIEW` with prior history/lapses, half `NEW`).

| Operation | Measured Duration (ms) | Payload / Scope |
|---|---|---|
| Bulk seed (1,000 notes + 10,000 cards + 10,000 FSRS states) | **191 ms** | 21,000 Room rows |
| Due review queue generation (`startSession`) | **112 ms** | Scans 10,000 cards + sibling checks |
| Atomic transactional FSRS review grade (`submitGrade`) | **6 ms** | Room transaction + FSRS-6 + ReviewEvent + sibling bury |
| Indexed normalized-lemma lookup (`byNormalizedLemma`) | **< 1 ms** (`0 ms`) | Indexed query returning both senses |
| Full analytics computation (`computeAnalytics`) | **115 ms** | 10,000 cards, FSRS retrievability, 14-day forecast |
| UTF-8 CSV export of 10,000 cards | **79 ms** | `1,957,504` chars (~1.96 MB) |
| Versioned JSON backup serialization (1,000 notes, 10,000 cards, 10,000 states) | **185 ms** | `20,451,049` chars (~20.45 MB) |
| Clean-install transactional JSON backup restore | **1,004 ms** | Full parse + referential validation + Room transaction |

## Assessment

- Single-review grading latency (**6 ms**) and indexed lookup (**< 1 ms**) are well within interactive tablet budgets even at 10,000 active cards.
- Queue startup (**112 ms**) and full analytics (**115 ms**) stay well under 150 ms at 10,000 cards.
- Full 10,000-card JSON backup stays under the 32 MiB safety cap (~20.45 MB) and restores transactionally in ~1.0 s.
