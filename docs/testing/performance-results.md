# Lexpira / Tomevo — Performance & Benchmark Results

**Date:** 2026-11-26
**Host Environment:** macOS workstation, OpenJDK 21, Gradle 9.8.1, Robolectric 4.17 (SDK 34)
**Target Hardware:** Samsung Galaxy Tab S10 Ultra (`SM-X920`, `arm64-v8a`, `1848x2960` @ `280 dpi`, Android 16 / API 36, One UI 8.5)
**Rule:** Every number below is an actual measured observation from executed benchmark tests or build artifacts. On-device Macrobenchmark runs are explicitly marked **`UNVERIFIED`** until executed interactively on the tablet.

---

## 1. JVM Critical-Path P50 / P90 / P95 Benchmark Results

Two real measurement runs were captured on 2026-11-26:
- **Isolated Run:** Targeted module test execution (`./gradlew :core:pdf:testDebugUnitTest :core:ink:testDebugUnitTest :core:input:testDebugUnitTest`) with minimal parallel JVM contention.
- **Full-Suite Run:** Measured inside the full parallel `check_release.sh` (`./gradlew testDebugUnitTest :app:lintDebug`) run across all 26 modules under heavy CPU load.

### 1.1 PDF Parsing, Large-Document Stress & Layout-Aware Chunking (`LargePdfStressAndCacheBenchmarkTest`)

| Workload | Payload / Scale | Isolated P50 / P90 / P95 | Full-Suite Parallel P50 / P90 / P95 | Target Budget | Result |
|---|---|---:|---:|---:|---|
| `PdfCatalogParser.parse` (5 pages) | 1 KB synthetic PDF | 0.48 / 15.22 / 15.22 ms | 0.64 / 6.63 / 6.63 ms | < 50 ms | **PASS** |
| `PdfCatalogParser.parse` (50 pages) | 10 KB synthetic PDF | 1.64 / 2.32 / 2.32 ms | 3.64 / 21.38 / 21.38 ms | < 100 ms | **PASS** |
| `PdfCatalogParser.parse` (200 pages) | 24 KB synthetic PDF | 1.87 / 2.57 / 2.57 ms | 2.64 / 23.41 / 23.41 ms | < 200 ms | **PASS** |
| `PdfCatalogParser.parse` (500 pages) | 54 KB synthetic PDF | 3.40 / 10.07 / 10.07 ms | 9.65 / 44.46 / 44.46 ms | < 400 ms | **PASS** |
| `PdfCatalogParser.parse` (1,000 pages) | 103 KB synthetic PDF | 15.00 / 17.87 / 17.87 ms | 15.92 / 40.18 / 40.18 ms | < 800 ms | **PASS** |
| `LayoutAwareChunker.chunkDocumentPages` (500 pages, 2-col) | 1,000 academic chunks | 23.11 / 62.31 / 62.31 ms | 64.21 / 191.53 / 191.53 ms | < 2,000 ms | **PASS** |
| `RevisionScopedPdfCaches` isolation & eviction | Multi-revision + bounded LRU | Deterministic (0 stale reads across revisions) | Deterministic (0 stale reads across revisions) | 0 stale hits | **PASS** |

### 1.2 S Pen Critical Path (`SPenCriticalPathBenchmarkTest`)

Dataset: 2,000 ink strokes (80,000 stylus samples, `2,283 KB` binary payload).

| Workload | Scale | Isolated P50 / P90 / P95 | Full-Suite Parallel P50 / P90 / P95 | Target Budget | Result |
|---|---|---:|---:|---:|---|
| `StrokeCodec.encode` | 2,000 strokes / 80,000 samples | 6.60 / 20.52 / 20.52 ms | 2.76 / 25.19 / 25.19 ms | < 150 ms | **PASS** |
| `StrokeCodec.decode` | 2,000 strokes / 80,000 samples | 5.78 / 27.86 / 27.86 ms | 7.13 / 71.93 / 71.93 ms | < 150 ms | **PASS** |
| `PartialStrokeEraser.eraseSegment` | 25 sweeps vs 2,000 strokes (`636` hits) | 0.42 / 2.48 / 3.48 ms | 0.83 / 3.87 / 6.15 ms | < 16.6 ms (60 Hz) / < 8.3 ms (120 Hz) | **PASS** |
| `ShapeSnapRecognizer.recognize` | 50 circles × 48 samples | 124.13 / 251.67 / 355.54 µs | 158.75 / 3,156.42 / 10,332.17 µs | < 16 ms | **PASS** |

### 1.3 Hover Dictionary Pipeline (`HoverPipelineBenchmarkTest`)

Dataset: 200 continuous `HOVER_MOVE` samples simulating ~240 Hz EMR hover input across a 2-column academic page.

| Metric | Isolated Run | Full-Suite Parallel Run | Target Budget | Result |
|---|---:|---:|---:|---|
| `dispatch_p50` | **3.38 µs** | **2.08 µs** | < 1,000 µs (1 ms) | **PASS** |
| `dispatch_p90` | **99.38 µs** | **60.50 µs** | < 2,000 µs (2 ms) | **PASS** |
| `dispatch_p95` | **252.83 µs** | **128.75 µs** | < 4,000 µs (4 ms) | **PASS** |
| `settled_resolver_calls` (debounce coalescing) | **1** | **1** | Exactly 1 call after dwell | **PASS** |

### 1.4 Learning, FSRS-6 & Backup Scale (`LearningPerformanceBenchmarkTest`)

Dataset: 1,000 vocabulary notes, 10,000 FSRS-6 cards.

| Operation | Measured Duration (Full-Suite Run) | Output Volume | Result |
|---|---:|---:|---|
| Seed 1,000 notes / 10,000 cards | **196 ms** | 10,000 cards | **PASS** |
| Build daily review queue | **121 ms** | Due queue | **PASS** |
| Grade single card (FSRS-6) | **4 ms** | State update + log | **PASS** |
| Full-text vocabulary search | **2 ms** | Matching rows | **PASS** |
| Learning analytics aggregation | **242 ms** | Retention / heatmap stats | **PASS** |
| CSV export | **155 ms** | `1,947,504` chars | **PASS** |
| Full workspace backup export | **284 ms** | `22,068,225` chars | **PASS** |
| Full workspace backup restore | **1,960 ms** | 1,000 notes + 10,000 cards | **PASS** |

---

## 2. Baseline Profile & Artifact Compilation Verification

| Check | Artifact | Observed Evidence | Status |
|---|---|---|---|
| Baseline Profile rules source | `app/src/main/baseline-prof.txt` | Present; covers startup, Library, Reader, PDF caches, Ink, Hover, Room, FSRS, RAG | **VERIFIED** |
| ProfileInstaller runtime dependency | `androidx.profileinstaller:profileinstaller:1.4.1` | Bundled in `:app` | **VERIFIED** |
| Smoke APK compiled ART profile | `app/build/outputs/apk/smoke/app-smoke.apk` | `assets/dexopt/baseline.prof` (`17,109 B`), `assets/dexopt/baseline.profm` (`2,197 B`) | **VERIFIED** |
| Release AAB compiled ART profile | `app/build/outputs/bundle/release/app-release.aab` | `BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof` (`17,109 B`), `baseline.profm` (`2,197 B`) | **VERIFIED** |
| Macrobenchmark module compilation | `:benchmark:compileBenchmarkKotlin` | Compiles cleanly (`StartupAndReaderBenchmark`, `BaselineProfileGenerator`) | **VERIFIED** |

---

## 3. On-Device Jetpack Macrobenchmark & Hardware Profiling Status

| Benchmark / Metric | Target Device | Command | Status |
|---|---|---|---|
| Cold Startup (`CompilationMode.None()` vs `Partial()`) | Galaxy Tab S10 Ultra (`SM-X920`, API 36) | `./gradlew :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.lexpira.benchmark.StartupAndReaderBenchmark` | **UNVERIFIED** *(tablet observed online in active user session; not interrupted)* |
| Library Scroll `FrameTimingMetric` (`frameDurationCpuMs`, `frameOverrunMs`) | Galaxy Tab S10 Ultra (`SM-X920`) | Same as above | **UNVERIFIED** |
| Real 120 Hz S Pen Motion-to-Photon Latency & GPU Overdraw | Galaxy Tab S10 Ultra (`SM-X920`) | Android Studio Profiler + `dumpsys gfxinfo com.tomevo.app framestats` | **UNVERIFIED** |
| Sustained 30-Min Reading + Indexing Thermal / Battery Profile | Galaxy Tab S10 Ultra (`SM-X920`) | `dumpsys batterystats` / `dumpsys thermalservice` | **UNVERIFIED** |
| Live 16 KiB Kernel Page-Size Boot Verification | API 35/36 16 KiB emulator or device | Static 16 KiB ELF + ZIP alignment **PASS**; runtime 16 KiB kernel boot pending | **STATIC PASS / RUNTIME UNVERIFIED** |
