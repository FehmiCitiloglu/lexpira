# Lexpira / Tomevo — S Pen Latency & Critical Drawing Path Analysis

**Date:** 2026-11-26
**Measurement Scope:** Host JVM proxy benchmarks (`SPenCriticalPathBenchmarkTest`).
**Physical Pen-to-Pixel Hardware Latency (Galaxy Tab S10 Ultra):** **`UNVERIFIED`** — never fabricated; requires physical S Pen + `dumpsys gfxinfo` / high-speed capture on device.

---

## 1. Critical Drawing Path Architecture Audit (`InkOverlayView.kt`)

Verified zero architectural bottlenecks on the wet-ink motion path:
- **Native View Hosting:** Wet ink renders through `androidx.ink.authoring.InProgressStrokesView` (`AndroidInProgressWetSurface`), bypassing Jetpack Compose recomposition completely on `ACTION_MOVE` samples.
- **Motion Prediction:** `androidx.input.motionprediction.MotionEventPredictor` feeds predicted samples directly into `wetSurface.addToStroke(..., prediction)` to minimize visual stroke lag.
- **Batched Historical Samples:** `MotionEvent` historical points are processed per event batch; coordinate conversion to `PdfPageSpace` occurs once at authoring time via `InkCoordinateBridge`.
- **Zero Blocking Work on Critical Path:** No network calls, Room queries, or PDF decoding execute during `dispatchTouchEvent` / `onTouchEvent`. Completed strokes hand off synchronously to `CompletedStrokesView` in the same HWUI frame before notifying `AnnotationViewModel` for asynchronous Room persistence.
- **Pre-allocated Paints & Paths:** `lassoPath`, `snappedPreviewPath`, `selectionBaseViewRect`, `selectionDrawRect`, and all `Paint` objects are allocated once on view construction — zero per-frame allocations during drawing or lasso feedback.
- **Strict Cancellation & Palm Rejection:** `ACTION_CANCEL` and `FLAG_CANCELED` roll back wet strokes cleanly; active pen strokes swallow concurrent palm/finger contacts (`swallowedPalmPointerIds`).

---

## 2. Measured JVM Proxy Benchmarks (`SPenCriticalPathBenchmarkTest`)

Executed via `./gradlew :core:ink:testDebugUnitTest --tests "com.lexpira.core.ink.SPenCriticalPathBenchmarkTest"`:

| Benchmark Operation | Workload | P50 | P90 | P95 | 120 Hz Frame Budget (`8.33 ms`) |
|---|---|---:|---:|---:|---|
| `StrokeCodec.encode` (binary v1) | 2,000 strokes · 80,000 samples (`2,283 KB`) | `6.60 ms` | `20.52 ms` | `20.52 ms` | Runs off-UI thread (IO persistence) |
| `StrokeCodec.decode` (binary v1) | 2,000 strokes · 80,000 samples | `5.78 ms` | `27.86 ms` | `27.86 ms` | Runs off-UI thread (page load) |
| `PartialStrokeEraser.eraseSegment` | 25 sweep segments vs 2,000 strokes on 1 dense page (`636` split hits) | `0.42 ms` | `2.48 ms` | `3.48 ms` | **PASS (`< 42%` of 8.33 ms budget even at 2,000 strokes/page)** |
| `ShapeSnapRecognizer.recognize` | 50 circle recognitions (48 samples each) | `124.13 µs` | `251.67 µs` | `355.54 µs` | **PASS (`< 5%` of 8.33 ms budget)** |

---

## 3. Physical Hardware Comparison Disclaimer

Per Master Prompt §8, no parity claim with Samsung Notes is made without equivalent side-by-side physical hardware testing on Samsung Galaxy Tab S10 Ultra.
