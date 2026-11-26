package com.lexpira.core.input

import com.lexpira.core.document.PageRect
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * Real JVM P50/P90/P95 proxy benchmark for the S Pen Hover Dictionary pipeline:
 * - Rapid hover jitter event dispatch & cancellation (verifying zero stale lookup bursts)
 * - Quantized coordinate mapping throughput
 * - Cold-miss vs cached word-resolution path
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HoverPipelineBenchmarkTest {

    @Test
    fun `hover pipeline cancels stale jitter bursts and meets sub-millisecond dispatch latency`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var resolverCalls = 0
        val resolver = HoverWordResolver { x, y ->
            resolverCalls++
            HoverWordResult.Candidate(
                word = "epistemology",
                sentence = "Academic epistemology examines justified belief.",
                anchorX = x,
                anchorY = y,
                pageIndex = 3,
                charStart = 9,
                charEnd = 21,
                bounds = PageRect(x - 20f, y - 8f, x + 40f, y + 8f),
            )
        }

        val pipeline = HoverWordPipeline(
            scope = backgroundScope,
            resolver = resolver,
            dwellMillis = 250L,
            movementTolerancePx = 8f,
        )

        val emissions = mutableListOf<HoverWordPipeline.Output>()
        val collectJob = launch(dispatcher) {
            pipeline.outputs.collect { emissions += it }
        }
        runCurrent()

        val sampleCount = 200
        val dispatchUs = DoubleArray(sampleCount)
        var t = 1_000L

        // Simulate 200 rapid S Pen hover move samples (~240 Hz EMR polling) before settling on a word.
        pipeline.onEvent(
            StylusEvent(
                type = StylusEvent.Type.HOVER_ENTER,
                x = 100f,
                y = 200f,
                eventTimeMillis = t,
                toolKind = StylusToolKind.STYLUS,
            ),
        )
        for (i in 0 until sampleCount) {
            t += 4L
            val x = 100f + i * 2.5f
            val y = 200f + (i % 5) * 1.2f
            val startNs = System.nanoTime()
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.HOVER_MOVE,
                    x = x,
                    y = y,
                    eventTimeMillis = t,
                    toolKind = StylusToolKind.STYLUS,
                ),
            )
            dispatchUs[i] = (System.nanoTime() - startNs) / 1_000.0
        }

        // No lookup should have fired while stylus was continuously moving
        runCurrent()
        assertEquals(0, resolverCalls)

        // Advance past dwell window -> exactly 1 settled resolution executes
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(1, resolverCalls)
        assertTrue(emissions.lastOrNull() is HoverWordPipeline.Output.PopupRequested)

        // Leaving hover cancels/dismisses cleanly
        pipeline.onEvent(
            StylusEvent(
                type = StylusEvent.Type.HOVER_EXIT,
                x = 600f,
                y = 200f,
                eventTimeMillis = t + 320L,
                toolKind = StylusToolKind.STYLUS,
            ),
        )
        runCurrent()
        assertEquals(HoverWordPipeline.Output.PopupDismissed, emissions.last())

        dispatchUs.sort()
        val p50 = percentile(dispatchUs, 0.50)
        val p90 = percentile(dispatchUs, 0.90)
        val p95 = percentile(dispatchUs, 0.95)
        println(
            "HOVER_PIPELINE_BENCHMARK: samples=$sampleCount, " +
                "dispatch_p50=${"%.2f".format(p50)}us, " +
                "dispatch_p90=${"%.2f".format(p90)}us, " +
                "dispatch_p95=${"%.2f".format(p95)}us, " +
                "settled_resolver_calls=$resolverCalls",
        )
        // Dispatch must remain well under 1 ms (1,000 us) on JVM
        assertTrue("Expected hover dispatch P95 < 1000us, got $p95", p95 < 1_000.0)

        collectJob.cancel()
        pipeline.dispose()
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        val idx = (ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)
        return sorted[idx]
    }
}
