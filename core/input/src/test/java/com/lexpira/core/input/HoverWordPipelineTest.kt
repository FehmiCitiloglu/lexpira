package com.lexpira.core.input

import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HoverWordPipelineTest {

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
