package com.lexpira.core.input

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HoverWordPipelineTest {
    @Test fun `stationary hover resolves after dwell without needing more move events`() = runTest {
        var calls = 0
        val pipeline = pipeline(this) { _, _ -> calls++; HoverWordResult.None }
        pipeline.onEvent(hoverEnter(0))
        advanceTimeBy(299); runCurrent(); assertEquals(0, calls)
        advanceTimeBy(1); runCurrent(); assertEquals(1, calls)
        pipeline.dispose()
    }
    @Test fun `moving to a new target restarts dwell while small jitter does not`() = runTest {
        var calls = 0
        val pipeline = pipeline(this) { _, _ -> calls++; HoverWordResult.None }
        pipeline.onEvent(hoverEnter(0))
        advanceTimeBy(200)
        pipeline.onEvent(hoverMove(200, 100f, 100f))
        advanceTimeBy(200); runCurrent(); assertEquals(0, calls)
        pipeline.onEvent(hoverMove(400, 102f, 101f))
        advanceTimeBy(100); runCurrent(); assertEquals(1, calls)
        pipeline.dispose()
    }

    private fun <T> List<app.cash.turbine.Event<T>>.values(): List<T> =
        mapNotNull { event -> (event as? app.cash.turbine.Event.Item)?.value }

    private fun hoverMove(time: Long, x: Float = 10f, y: Float = 10f) = StylusEvent(
        type = StylusEvent.Type.HOVER_MOVE,
        x = x,
        y = y,
        eventTimeMillis = time,
        toolKind = StylusToolKind.STYLUS,
    )

    private fun hoverEnter(time: Long) = StylusEvent(
        type = StylusEvent.Type.HOVER_ENTER,
        x = 10f,
        y = 10f,
        eventTimeMillis = time,
        toolKind = StylusToolKind.STYLUS,
    )

    @Test
    fun `candidate word produces a popup request`() = runTest {
        val pipeline = pipeline(this) { _, _ ->
            HoverWordResult.Candidate("quantum", "The quantum state.", 10f, 10f)
        }
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0))
            pipeline.onEvent(hoverMove(time = 500))
            advanceUntilIdle()
            val requests = cancelAndConsumeRemainingEvents().values()
                .filterIsInstance<HoverWordPipeline.Output.PopupRequested>()
            assertEquals(1, requests.size)
            assertEquals("quantum", requests.single().result.word)
        }
    }

    @Test
    fun `no reliable word produces no popup`() = runTest {
        val pipeline = pipeline(this) { _, _ -> HoverWordResult.None }
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0))
            pipeline.onEvent(hoverMove(time = 500))
            advanceUntilIdle()
            val events = cancelAndConsumeRemainingEvents().values()
                .filterIsInstance<HoverWordPipeline.Output.PopupRequested>()
            assertTrue(events.isEmpty())
        }
    }

    @Test
    fun `hover session end dismisses the popup`() = runTest {
        val pipeline = pipeline(this) { _, _ ->
            HoverWordResult.Candidate("word", null, 1f, 1f)
        }
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0))
            pipeline.onEvent(hoverMove(time = 500))
            advanceUntilIdle()
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.HOVER_EXIT,
                    x = 1f, y = 1f, eventTimeMillis = 600L, toolKind = StylusToolKind.STYLUS,
                )
            )
            advanceUntilIdle()
            val events = cancelAndConsumeRemainingEvents().values()
            assertEquals(HoverWordPipeline.Output.PopupDismissed, events.last())
        }
    }

    @Test
    fun `a new hover lookup supersedes the previous one`() = runTest {
        var calls = 0
        val pipeline = pipeline(this) { _, _ ->
            calls++
            HoverWordResult.Candidate("word$calls", null, 1f, 1f)
        }
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0))
            pipeline.onEvent(hoverMove(time = 500))
            pipeline.onEvent(hoverMove(time = 700))
            advanceUntilIdle()
            val items = cancelAndConsumeRemainingEvents().values()
            val requests = items.filterIsInstance<HoverWordPipeline.Output.PopupRequested>()
            assertTrue(requests.isNotEmpty())
            assertEquals("word${calls}", requests.last().result.word)
        }
    }

    @Test
    fun `dispose cancels in-flight work`() = runTest {
        val pipeline = pipeline(this) { _, _ ->
            HoverWordResult.Candidate("late", null, 1f, 1f)
        }
        pipeline.onEvent(hoverEnter(time = 0))
        pipeline.onEvent(hoverMove(time = 500))
        pipeline.dispose()
        advanceUntilIdle()
        // No crash, no output after disposal.
    }

    @Test
    fun `pinned popup survives hover move and hover exit until unpinned or stroke starts`() = runTest {
        var resolveCalls = 0
        val pipeline = pipeline(this) { x, _ ->
            resolveCalls++
            HoverWordResult.Candidate("founding", "Every founding team learns.", x, 100f)
        }
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0L))
            advanceTimeBy(350L)
            runCurrent()
            assertEquals(1, resolveCalls)
            assertTrue(awaitItem() is HoverWordPipeline.Output.PopupRequested)

            pipeline.setPopupPinned(true)
            assertTrue(pipeline.isPopupPinned)

            // Moving stylus down toward the popup card or briefly exiting hover must NOT dismiss or re-lookup.
            pipeline.onEvent(hoverMove(time = 400L, x = 250f, y = 320f))
            advanceTimeBy(350L)
            runCurrent()
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.HOVER_EXIT,
                    x = 250f,
                    y = 320f,
                    eventTimeMillis = 800L,
                    toolKind = StylusToolKind.STYLUS,
                )
            )
            advanceTimeBy(350L)
            runCurrent()
            assertEquals(1, resolveCalls)
            expectNoEvents()

            // Explicit dismissPopup unpins and emits PopupDismissed.
            pipeline.dismissPopup()
            org.junit.Assert.assertFalse(pipeline.isPopupPinned)
            assertTrue(awaitItem() is HoverWordPipeline.Output.PopupDismissed)

            // Re-hover, pin, then start a stylus stroke -> must unpin and dismiss immediately.
            pipeline.onEvent(hoverEnter(time = 1200L))
            advanceTimeBy(350L)
            runCurrent()
            assertTrue(awaitItem() is HoverWordPipeline.Output.PopupRequested)
            pipeline.setPopupPinned(true)
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.DOWN,
                    x = 50f,
                    y = 50f,
                    eventTimeMillis = 1250L,
                    toolKind = StylusToolKind.STYLUS,
                    pressure = 0.5f,
                )
            )
            org.junit.Assert.assertFalse(pipeline.isPopupPinned)
            assertTrue(awaitItem() is HoverWordPipeline.Output.PopupDismissed)
            cancelAndIgnoreRemainingEvents()
        }
        pipeline.dispose()
    }

    @Test
    fun `cancelPendingLookup cancels active dwell lookup silently without emitting PopupDismissed`() = runTest {
        var resolveCalls = 0
        val pipeline = pipeline(this) { _, _ ->
            resolveCalls++
            HoverWordResult.Candidate("example", null, 12f, 18f)
        }
        pipeline.outputs.test {
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.HOVER_ENTER,
                    x = 12f,
                    y = 18f,
                    eventTimeMillis = 0L,
                    toolKind = StylusToolKind.STYLUS,
                )
            )
            advanceTimeBy(60L)
            runCurrent()
            pipeline.cancelPendingLookup()

            advanceTimeBy(400L)
            runCurrent()
            assertEquals(0, resolveCalls)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
        pipeline.dispose()
    }

    @Test
    fun `miss reprobe triggers on small nudge onto word and unpin clears stale target`() = runTest {
        var calls = 0
        val pipeline = HoverWordPipeline(
            scope = this,
            resolver = { x, _ ->
                calls++
                if (x >= 105f) {
                    HoverWordResult.Candidate("target", "A target word.", x, 100f)
                } else {
                    HoverWordResult.None
                }
            },
            gestureController = StylusGestureController(
                hoverDwellMillis = 100L,
                wordLookupDebounceMillis = 50L,
            ),
            dwellMillis = 200L,
            movementTolerancePx = 16f,
        )
        pipeline.outputs.test {
            // 1. Hover lands 6px short of the word -> resolves to None.
            pipeline.onEvent(
                StylusEvent(
                    type = StylusEvent.Type.HOVER_ENTER,
                    x = 100f,
                    y = 100f,
                    eventTimeMillis = 0L,
                    toolKind = StylusToolKind.STYLUS,
                )
            )
            advanceTimeBy(250L)
            runCurrent()
            assertEquals(1, calls)
            assertEquals(HoverWordPipeline.Output.PopupDismissed, awaitItem())

            // 2. Small 6px nudge (smaller than 16px dwell tolerance) onto the word must re-probe!
            pipeline.onEvent(hoverMove(time = 300L, x = 106f, y = 100f))
            advanceTimeBy(250L)
            runCurrent()
            assertEquals(2, calls)
            val popup = awaitItem() as HoverWordPipeline.Output.PopupRequested
            assertEquals("target", popup.result.word)

            // 3. Pin while over card, then unpin -> stale target must clear so hovering near old pos resolves immediately.
            pipeline.setPopupPinned(true)
            pipeline.setPopupPinned(false)
            pipeline.onEvent(hoverMove(time = 650L, x = 107f, y = 100f))
            advanceTimeBy(250L)
            runCurrent()
            assertEquals(3, calls)
            assertTrue(awaitItem() is HoverWordPipeline.Output.PopupRequested)
            cancelAndIgnoreRemainingEvents()
        }
        pipeline.dispose()
    }

    @Test
    fun `stale lookup that ignores cancellation cannot overwrite newer lookup`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var calls = 0
        val pipeline = HoverWordPipeline(
            scope = this,
            resolver = { x, _ ->
                val callNum = ++calls
                if (callNum == 1) {
                    try {
                        gate.await()
                    } catch (_: kotlinx.coroutines.CancellationException) {
                        // Simulate a buggy engine catching CancellationException and returning None.
                        return@HoverWordPipeline HoverWordResult.None
                    }
                }
                HoverWordResult.Candidate("fresh", null, x, 100f)
            },
            dwellMillis = 100L,
            movementTolerancePx = 8f,
        )
        pipeline.outputs.test {
            pipeline.onEvent(hoverEnter(time = 0L))
            advanceTimeBy(100L)
            runCurrent()
            assertEquals(1, calls)

            // Move to new word while lookup #1 is suspended; lookup #1's stale None must be ignored.
            pipeline.onEvent(hoverMove(time = 150L, x = 200f, y = 100f))
            advanceTimeBy(150L)
            runCurrent()
            assertEquals(2, calls)
            val item = awaitItem() as HoverWordPipeline.Output.PopupRequested
            assertEquals("fresh", item.result.word)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
        pipeline.dispose()
    }

    private fun pipeline(
        scope: TestScope,
        resolver: suspend (Float, Float) -> HoverWordResult,
    ) = HoverWordPipeline(
        scope = scope,
        resolver = resolver,
        gestureController = StylusGestureController(
            hoverDwellMillis = 100L,
            wordLookupDebounceMillis = 50L,
        ),
    )
}
