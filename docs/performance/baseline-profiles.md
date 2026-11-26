# Lexpira / Tomevo — Baseline Profiles & Jetpack Macrobenchmark Setup

**Date:** 2026-11-26
**References:** `https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview`, `https://developer.android.com/topic/performance/baselineprofiles/overview`

---

## 1. Baseline Profile Packaging (`:app`)

- **Runtime Installer:** Added `androidx.profileinstaller:profileinstaller:1.4.1` (Apache-2.0) to `app/build.gradle.kts` (`libs.profileinstaller`).
- **Profile Rules (`app/src/main/baseline-prof.txt`):** Pre-compiles hot classes and methods across:
  - Cold startup & navigation (`LexpiraApplication`, `MainActivity`, `LexpiraAppKt`, `Routes`, `ThemeKt`, `AppStrings`, `UserPreferences`)
  - Library & Document Repository (`LibraryScreenKt`, `LibraryViewModel`, `DefaultDocumentRepository`)
  - Reader & PDF subsystem (`ReaderWorkspaceScreenKt`, `ReaderScreenKt`, `ReaderViewModel`, `PdfReaderView`, `AndroidxPdfEngine`, `RevisionScopedPdfCaches`, `PdfThumbnailGenerator`, `PdfCatalogParser`)
  - S Pen Ink & Hover pipeline (`InkOverlayView`, `CompletedStrokesView`, `InkToolStateMachine`, `StrokeCodec`, `ShapeSnapRecognizer`, `PartialStrokeEraser`, `HoverWordPipeline`, `HoverButtonScrollController`, `SpenAirActionBridge`)
  - Data & Learning hot paths (`LexpiraDatabase`, `Fsrs6Scheduler`, `HighlightRegionBuilder`, `HybridRetrievalEngine`)
- **Build Integration:** AGP `9.4.1` compiles `app/src/main/baseline-prof.txt` automatically into `assets/dexopt/baseline.prof` inside `app-smoke.apk` and `app-release.aab`.

---

## 2. Jetpack Macrobenchmark Module (`:benchmark`)

- **Module Path:** `benchmark/` (`com.android.test`, targeting `:app`, `benchmark` non-debuggable profileable build type).
- **Benchmarks Implemented:**
  - `StartupAndReaderBenchmark.startupColdNoCompilation()` (`CompilationMode.None()`, 5 cold iterations, `StartupTimingMetric`)
  - `StartupAndReaderBenchmark.startupColdBaselineProfile()` (`CompilationMode.Partial()`, 5 cold iterations, `StartupTimingMetric`)
  - `StartupAndReaderBenchmark.libraryScrollAndNavigationFrameTiming()` (`FrameTimingMetric`, warm scroll fling down/up)
  - `BaselineProfileGenerator.generateStartupAndNavigationProfile()` (`BaselineProfileRule`, API 28+, `includeInStartupProfile = true`)
- **Compilation Status:** `./gradlew :benchmark:compileBenchmarkKotlin` — **PASS**.

---

## 3. On-Device Execution Commands & Current Status

No physical Android device or rooted emulator was attached during Phase 10 execution, so on-device Macrobenchmark P50/P90/P95 cold-start and frame-timing results remain **`UNVERIFIED`** (zero fabricated numbers).

Run on connected Samsung Galaxy Tab S10 Ultra (or API 33+ device):

```bash
# 1. Measure cold startup (None vs Baseline Profile) & Library scroll frame timing:
./gradlew :benchmark:connectedBenchmarkAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.lexpira.benchmark.StartupAndReaderBenchmark

# 2. Regenerate device-collected Baseline Profile (rooted/userdebug emulator or API 33+):
./gradlew :benchmark:connectedBenchmarkAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.lexpira.benchmark.BaselineProfileGenerator
```
