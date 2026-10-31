package com.lexpira.core.dictionary.extraction

import app.cash.turbine.test
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageRect
import com.lexpira.core.input.HoverWordPipeline
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.input.StylusEvent
import com.lexpira.core.input.StylusGestureController
import com.lexpira.core.input.StylusToolKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HoverWordTargetingResolverTest {

    private val pageText = "The quantum state evolves unitarily. Measurement collapses it."

    private fun hit(sentence: String? = "The quantum state evolves.") = com.lexpira.core.document.WordHit(
        pageIndex = 0,
        word = "quantum",
        bounds = PageRect(10f, 20f, 30f, 40f),
        charStart = pageText.indexOf("quantum"),
        charEnd = pageText.indexOf("quantum") + "quantum".length,
        sentence = sentence,
    )

    private fun resolver(
        provider: FakeTextSelectionProvider,
    ): HoverWordTargetingResolver {
        val targeter = WordTargeter(FakeGeometryMapper(), provider)
        return HoverWordTargetingResolver(
            wordTargeter = targeter,
            contextExtractor = ContextExtractor(provider),
            transformProvider = { testTransform() },
            pageIndexProvider = { 0 },
        )
    }

    private fun <T> List<app.cash.turbine.Event<T>>.values(): List<T> =
        mapNotNull { event -> (event as? app.cash.turbine.Event.Item)?.value }

    private fun hoverEvent(type: StylusEvent.Type, time: Long) = StylusEvent(
        type = type,
        x = 15f,
        y = 25f,
        eventTimeMillis = time,
        toolKind = StylusToolKind.STYLUS,
    )

    @Test
    fun `resolver surfaces the targeted word with its sentence and word anchor`() = runTest {
        val provider = FakeTextSelectionProvider(
            texts = mapOf(0 to pageText),
            wordHit = AppResult.ok(hit()),
        )

        val result = resolver(provider).resolve(15f, 25f)

        val candidate = result as HoverWordResult.Candidate
        assertEquals("quantum", candidate.word)
        assertEquals("The quantum state evolves.", candidate.sentence)
        assertEquals(20f, candidate.anchorX, 0.0001f)
        assertEquals(20f, candidate.anchorY, 0.0001f)
    }

    @Test
    fun `resolver never guesses when no word can be determined`() = runTest {
        val provider = FakeTextSelectionProvider(texts = mapOf(0 to pageText), wordHit = AppResult.ok(null))

        val result = resolver(provider).resolve(15f, 25f)

        assertEquals(HoverWordResult.None, result)
    }

    @Test
    fun `resolver collapses failures to none`() = runTest {
        val provider = FakeTextSelectionProvider(
            texts = mapOf(0 to pageText),
            wordHit = AppResult.ok(hit()),
            textError = AppError.Storage("no page"),
        )

        val result = resolver(provider).resolve(15f, 25f)

        assertEquals(HoverWordResult.None, result)
    }

    @Test
    fun `hover move over a word requests a popup through the pipeline`() = runTest {
        val provider = FakeTextSelectionProvider(
            texts = mapOf(0 to pageText),
            wordHit = AppResult.ok(hit()),
        )
        val pipeline = pipeline(this, resolver(provider))

        pipeline.outputs.test {
            pipeline.onEvent(hoverEvent(StylusEvent.Type.HOVER_ENTER, time = 0))
            pipeline.onEvent(hoverEvent(StylusEvent.Type.HOVER_MOVE, time = 500))
            advanceUntilIdle()
            val requests = cancelAndConsumeRemainingEvents().values()
                .filterIsInstance<HoverWordPipeline.Output.PopupRequested>()
            assertEquals(1, requests.size)
            assertEquals("quantum", requests.single().result.word)
            assertEquals("The quantum state evolves.", requests.single().result.sentence)
        }
    }

    @Test
    fun `hover exit dismisses the popup through the pipeline`() = runTest {
        val provider = FakeTextSelectionProvider(
            texts = mapOf(0 to pageText),
            wordHit = AppResult.ok(hit()),
        )
        val pipeline = pipeline(this, resolver(provider))

        pipeline.outputs.test {
            pipeline.onEvent(hoverEvent(StylusEvent.Type.HOVER_ENTER, time = 0))
            pipeline.onEvent(hoverEvent(StylusEvent.Type.HOVER_MOVE, time = 500))
            advanceUntilIdle()
            pipeline.onEvent(hoverEvent(StylusEvent.Type.HOVER_EXIT, time = 600))
            advanceUntilIdle()
            val events = cancelAndConsumeRemainingEvents().values()
            assertTrue(events.isNotEmpty())
            assertEquals(HoverWordPipeline.Output.PopupDismissed, events.last())
        }
    }

    private fun pipeline(scope: TestScope, resolver: HoverWordTargetingResolver) = HoverWordPipeline(
        scope = scope,
        resolver = resolver,
        gestureController = StylusGestureController(
            hoverDwellMillis = 100L,
            wordLookupDebounceMillis = 50L,
        ),
    )
}