# Lexpira / Tomevo — Hover Dictionary Responsiveness & Caching Report

**Date:** 2026-11-26
**Pipeline:** `S Pen Hover → StylusGestureController → HoverWordPipeline (dwell) → AndroidxTextSelectionProvider (RevisionScopedPdfCaches 2 pt grid) → Local Dictionary Lookup → Compact Theme-Aware Popup`

---

## 1. Optimization Summary (Phase 10)

1. **Zero OCR / Zero Remote AI on Passive Hover:** `HoverWordPipeline` never triggers OCR or cloud AI requests during passive stylus hover movement.
2. **Jitter Cancellation & Dwell Debouncing:** Continuous hover movement (`> movementTolerancePx`) cancels previous coroutines immediately via monotonic `generation` tokens so zero stale lookups pile up when moving the S Pen across a page.
3. **Quantized 2 pt Word-Hit & Negative-Hit Cache (Added in Phase 10):** `AndroidxTextSelectionProvider.wordAt` and `pageText` now consult `RevisionScopedPdfCaches` first. Previously, hovering over whitespace or jittering slightly above a word executed up to **7 Binder IPC calls** (`HOVER_LOCAL_PROBE_OFFSETS`) per dwell; cached hits and cached misses now resolve in memory with zero Binder IPC until revision change or session close.
4. **Hover-Scroll & Mode Isolation:** During `HoverButtonScrollController` motion or Air Actions scrolling, hover lookups are cancelled and stale popups dismissed cleanly (`300 ms` cooldown). In Pen Mode (`WRITE`/`ERASE`/`LASSO`), hover popups never interrupt writing.

---

## 2. Measured JVM Dispatch Benchmark (`HoverPipelineBenchmarkTest`)

Executed via `./gradlew :core:input:testDebugUnitTest --tests "com.lexpira.core.input.HoverPipelineBenchmarkTest"`:

| Metric | Workload | P50 | P90 | P95 | Settled Lookups |
|---|---|---:|---:|---:|---:|
| `HoverWordPipeline.onEvent` (`HOVER_MOVE` burst) | 200 samples at 4 ms intervals (~240 Hz EMR rate) | `3.38 µs` | `99.38 µs` | `252.83 µs` | `1` (199 intermediate moves cancelled cleanly) |

---

## 3. Physical Tablet Evaluation Status

Usability at high zoom, rotated text, multi-column journals, and split-pane transitions on physical Galaxy Tab S10 Ultra S Pen hardware remains **`UNVERIFIED`** until hardware testing (tracked in `docs/testing/spen-device-test-plan.md`).
