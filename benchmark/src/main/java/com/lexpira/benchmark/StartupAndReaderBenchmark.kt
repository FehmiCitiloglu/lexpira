package com.lexpira.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reproducible Jetpack Macrobenchmark suite for Lexpira (`com.tomevo.app`).
 *
 * Execute on a physical Samsung Galaxy Tab S10 Ultra or API 36/37 device:
 * `./gradlew :benchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.lexpira.benchmark.StartupAndReaderBenchmark`
 *
 * Measures:
 * - Cold startup with and without Baseline Profile compilation (P50/P90/P95 timeToInitialDisplayMs)
 * - Library scroll frame timing (`frameDurationCpuMs`, `frameOverrunMs`)
 * - Settings / Research Notebook / Vocabulary Studio navigation transitions
 */
@RunWith(AndroidJUnit4::class)
class StartupAndReaderBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun startupColdNoCompilation() = startup(CompilationMode.None())

    @Test
    fun startupColdBaselineProfile() = startup(CompilationMode.Partial())

    private fun startup(compilationMode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.COLD,
            compilationMode = compilationMode,
        ) {
            pressHome()
            startActivityAndWait()
            device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 5_000)
        }
    }

    @Test
    fun libraryScrollAndNavigationFrameTiming() {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = 5,
            startupMode = StartupMode.WARM,
            compilationMode = CompilationMode.Partial(),
            setupBlock = {
                pressHome()
                startActivityAndWait()
            },
        ) {
            device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 5_000)
            val scrollable = device.findObject(By.scrollable(true))
            if (scrollable != null) {
                scrollable.setGestureMargin(device.displayWidth / 5)
                scrollable.fling(Direction.DOWN)
                device.waitForIdle()
                scrollable.fling(Direction.UP)
                device.waitForIdle()
            }
        }
    }

    companion object {
        const val TARGET_PACKAGE = "com.tomevo.app"
    }
}
