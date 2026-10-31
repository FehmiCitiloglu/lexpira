package com.lexpira.core.annotation.geometry

import com.lexpira.core.annotation.geometry.MarginNoteLayoutEngine.MarginCardRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for [MarginNoteLayoutEngine]. Fixtures are hand-built and fully
 * deterministic. The central invariant under test everywhere: cards NEVER overlap
 * (each card's top at or below the previous card's bottom, gaps compressed to zero
 * at worst).
 */
class MarginNoteLayoutEngineTest {

    /** Asserts the documented non-overlap invariant across the whole result. */
    private fun assertNoOverlap(result: MarginNoteLayoutEngine.MarginLayoutResult) {
        val placements = result.placements
        for (i in placements.indices) {
            for (j in i + 1 until placements.size) {
                val a = placements[i]
                val b = placements[j]
                assertTrue(
                    "overlap: ${a.id}[${a.top}, ${a.bottom}] vs ${b.id}[${b.top}, ${b.bottom}]",
                    b.top >= a.bottom || a.top >= b.bottom,
                )
            }
        }
    }

    private fun placement(result: MarginNoteLayoutEngine.MarginLayoutResult, id: String) =
        result.placements.first { it.id == id }

    @Test
    fun emptyInputProducesEmptyResult() {
        val result = MarginNoteLayoutEngine.layout(emptyList(), viewportTop = 0f, viewportBottom = 100f)
        assertTrue(result.placements.isEmpty())
        assertTrue(result.overflowIds.isEmpty())
        assertEquals(0f, result.totalContentHeight, 0f)
    }

    @Test
    fun singleCardSitsAtItsAnchor() {
        val result = MarginNoteLayoutEngine.layout(
            listOf(MarginCardRequest(id = "a", anchorY = 40f, measuredHeight = 30f)),
            viewportTop = 0f,
            viewportBottom = 100f,
        )
        val a = placement(result, "a")
        assertEquals(40f, a.top, 0f)
        assertEquals(30f, a.height, 0f)
        assertFalse(a.isClamped)
        assertFalse(a.isOverflowing)
        assertFalse(a.isVirtual)
        assertTrue(result.overflowIds.isEmpty())
        assertEquals(70f, result.totalContentHeight, 0f)
    }

    @Test
    fun minGapIsRespectedBetweenNeighbors() {
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 0f, measuredHeight = 50f),
            MarginCardRequest(id = "b", anchorY = 20f, measuredHeight = 30f),
        )
        val result = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 500f)
        val a = placement(result, "a")
        val b = placement(result, "b")
        assertEquals(0f, a.top, 0f)
        // Pushed below the previous card's bottom by exactly the default gap (8).
        assertEquals(58f, b.top, 0f)
        assertEquals(8f, b.top - a.bottom, 0f)
        assertTrue(b.isClamped)
    }

    @Test
    fun customMinGapIsRespected() {
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 0f, measuredHeight = 50f),
            MarginCardRequest(id = "b", anchorY = 20f, measuredHeight = 30f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 500f, minGap = 20f,
        )
        assertEquals(70f, placement(result, "b").top, 0f)
        assertEquals(20f, placement(result, "b").top - placement(result, "a").bottom, 0f)
    }

    @Test
    fun manyNotesOnOnePageKeepOrderAndNeverOverlap() {
        val cards = (0 until 25).map { i ->
            MarginCardRequest(id = "n%02d".format(i), anchorY = i * 65f, measuredHeight = 40f)
        }
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 3000f, maxConcurrentVisible = 30,
        )
        assertEquals(25, result.placements.size)
        assertNoOverlap(result)
        // Anchored far enough apart: every gap still honors minGap and every card
        // stays exactly at its anchor.
        for (i in 0 until 24) {
            val a = result.placements[i]
            val b = result.placements[i + 1]
            assertTrue("gap too small at $i", b.top - a.bottom >= 8f)
            assertEquals(i * 65f, a.top, 0f)
            assertFalse(a.isClamped)
        }
        assertTrue(result.overflowIds.isEmpty())
    }

    @Test
    fun longNoteTallerThanViewportNeverOverlapsNeighbors() {
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 100f, measuredHeight = 50f),
            MarginCardRequest(id = "long", anchorY = 120f, measuredHeight = 5000f),
            MarginCardRequest(id = "b", anchorY = 200f, measuredHeight = 50f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 1000f, maxConcurrentVisible = 30,
        )
        assertNoOverlap(result)
        val a = placement(result, "a")
        val long = placement(result, "long")
        val b = placement(result, "b")
        // The long note is packed right below its predecessor, and the next note
        // right below it: gaps compressed to zero, but never overlapping.
        assertTrue(a.bottom <= long.top)
        assertTrue(long.bottom <= b.top)
        // Impossible to fit inside the viewport: the overflowing tail is reported.
        assertFalse(a.isOverflowing)
        assertTrue(long.isOverflowing)
        assertTrue(b.isOverflowing)
        assertEquals(listOf("long", "b"), result.overflowIds)
        assertEquals(b.bottom, result.totalContentHeight, 0f)
    }

    @Test
    fun anchorOrderingIsRespectedRegardlessOfInputOrder() {
        val cards = listOf(
            MarginCardRequest(id = "c", anchorY = 300f, measuredHeight = 10f),
            MarginCardRequest(id = "a", anchorY = 100f, measuredHeight = 10f),
            MarginCardRequest(id = "b", anchorY = 200f, measuredHeight = 10f),
        )
        val result = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 500f)
        assertEquals(listOf("a", "b", "c"), result.placements.map { it.id })
    }

    @Test
    fun equalAnchorsTieBreakById() {
        val cards = listOf(
            MarginCardRequest(id = "x", anchorY = 50f, measuredHeight = 20f),
            MarginCardRequest(id = "a", anchorY = 50f, measuredHeight = 20f),
        )
        val result = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 500f)
        assertEquals(listOf("a", "x"), result.placements.map { it.id })
        assertEquals(50f, placement(result, "a").top, 0f)
        assertEquals(78f, placement(result, "x").top, 0f)
    }

    @Test
    fun anchorsAboveViewportAreClampedToViewportTop() {
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = -50f, measuredHeight = 30f),
            MarginCardRequest(id = "b", anchorY = 10f, measuredHeight = 30f),
        )
        val result = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 500f)
        val a = placement(result, "a")
        assertEquals(0f, a.top, 0f)
        assertTrue(a.isClamped)
        // The next card is pushed below the clamped one, never through it.
        assertEquals(38f, placement(result, "b").top, 0f)
        assertNoOverlap(result)
    }

    @Test
    fun overflowShiftsGroupUpWithCardsAbove() {
        // Viewport 100 tall: B anchored at 85 with height 25 overflows; the whole
        // {A, B} group shifts up (gaps to zero) so B ends exactly at the bottom.
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 80f, measuredHeight = 10f),
            MarginCardRequest(id = "b", anchorY = 85f, measuredHeight = 25f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 100f, maxConcurrentVisible = 30,
        )
        val a = placement(result, "a")
        val b = placement(result, "b")
        assertEquals(65f, a.top, 0f)
        assertEquals(75f, b.top, 0f)
        assertEquals(100f, b.bottom, 0f)
        assertTrue(a.isClamped)
        assertTrue(b.isClamped)
        assertTrue(result.overflowIds.isEmpty())
        assertNoOverlap(result)
    }

    @Test
    fun overflowShiftsMinimalSuffixWithCardsAbove() {
        // Only C overflows slightly, but C cannot clear B alone, so the {B, C}
        // suffix shifts up; A anchored at the very top stays put.
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 0f, measuredHeight = 5f),
            MarginCardRequest(id = "b", anchorY = 90f, measuredHeight = 5f),
            MarginCardRequest(id = "c", anchorY = 96f, measuredHeight = 10f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 100f, maxConcurrentVisible = 30,
        )
        val a = placement(result, "a")
        val b = placement(result, "b")
        val c = placement(result, "c")
        assertEquals(0f, a.top, 0f)
        assertFalse(a.isClamped)
        assertEquals(85f, b.top, 0f)
        assertEquals(90f, c.top, 0f)
        assertEquals(100f, c.bottom, 0f)
        assertTrue(result.overflowIds.isEmpty())
        assertNoOverlap(result)
    }

    @Test
    fun zeroGapCompressionFitsWithoutOverflow() {
        // minGap pushes B past the viewport, but with gaps compressed to 0 the
        // chain fits: B lands exactly on A's bottom and nothing overflows.
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 0f, measuredHeight = 50f),
            MarginCardRequest(id = "b", anchorY = 45f, measuredHeight = 45f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 100f, maxConcurrentVisible = 30,
        )
        val a = placement(result, "a")
        val b = placement(result, "b")
        assertEquals(0f, a.top, 0f)
        assertEquals(50f, b.top, 0f)
        assertEquals(0f, b.top - a.bottom, 0f)
        assertTrue(b.isClamped)
        assertTrue(result.overflowIds.isEmpty())
        assertNoOverlap(result)
    }

    @Test
    fun impossibleChainReportsOverflowAndContentHeight() {
        // Two 80pt cards cannot both fit in a 100pt viewport.
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 0f, measuredHeight = 80f),
            MarginCardRequest(id = "b", anchorY = 10f, measuredHeight = 80f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 100f, maxConcurrentVisible = 30,
        )
        val a = placement(result, "a")
        val b = placement(result, "b")
        assertEquals(0f, a.top, 0f)
        assertEquals(80f, b.top, 0f)
        assertFalse(a.isOverflowing)
        assertTrue(b.isOverflowing)
        assertEquals(listOf("b"), result.overflowIds)
        assertEquals(160f, result.totalContentHeight, 0f)
        assertNoOverlap(result)
    }

    @Test
    fun virtualizationActivatesBeyondMaxConcurrentVisible() {
        // 30 cards, 24 may stay physical: the 6 farthest from the viewport center
        // (anchor 0, 30, 60, 90, 120 and 870) become virtual, positions still reported.
        val cards = (0 until 30).map { i ->
            MarginCardRequest(id = "n%02d".format(i), anchorY = i * 30f, measuredHeight = 10f)
        }
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 1000f, maxConcurrentVisible = 24,
        )
        assertEquals(30, result.placements.size)
        val virtual = result.placements.filter { it.isVirtual }
        assertEquals(6, virtual.size)
        assertEquals(
            setOf("n00", "n01", "n02", "n03", "n04", "n29"),
            virtual.map { it.id }.toSet(),
        )
        // Virtual cards still report their computed positions.
        for (placement in virtual) {
            val index = placement.id.removePrefix("n").toInt()
            assertEquals(index * 30f, placement.top, 0f)
        }
        assertEquals(24, result.placements.count { !it.isVirtual })
        assertNoOverlap(result)
    }

    @Test
    fun allCardsPhysicalAtOrBelowLimit() {
        val cards = (0 until 24).map { i ->
            MarginCardRequest(id = "n%02d".format(i), anchorY = i * 30f, measuredHeight = 10f)
        }
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 1000f, maxConcurrentVisible = 24,
        )
        assertTrue(result.placements.none { it.isVirtual })
    }

    @Test
    fun layoutIsDeterministicAcrossInputOrder() {
        val cards = listOf(
            MarginCardRequest(id = "a", anchorY = 10f, measuredHeight = 30f),
            MarginCardRequest(id = "b", anchorY = 10f, measuredHeight = 30f),
            MarginCardRequest(id = "c", anchorY = 40f, measuredHeight = 100f),
            MarginCardRequest(id = "d", anchorY = 35f, measuredHeight = 20f),
        )
        val first = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 120f)
        val second = MarginNoteLayoutEngine.layout(cards.reversed(), viewportTop = 0f, viewportBottom = 120f)
        val third = MarginNoteLayoutEngine.layout(cards, viewportTop = 0f, viewportBottom = 120f)
        assertEquals(first, second)
        assertEquals(first, third)
    }

    @Test
    fun heightTallerThanViewportAloneOverflows() {
        val cards = listOf(
            MarginCardRequest(id = "big", anchorY = 50f, measuredHeight = 400f),
            MarginCardRequest(id = "next", anchorY = 80f, measuredHeight = 10f),
        )
        val result = MarginNoteLayoutEngine.layout(
            cards, viewportTop = 0f, viewportBottom = 100f, maxConcurrentVisible = 30,
        )
        assertNoOverlap(result)
        val big = placement(result, "big")
        val next = placement(result, "next")
        // The single huge card keeps its anchor; the neighbor sits below it.
        assertEquals(50f, big.top, 0f)
        assertEquals(big.bottom, next.top, 0f)
        assertTrue(big.isOverflowing)
        assertTrue(next.isOverflowing)
        assertEquals(listOf("big", "next"), result.overflowIds)
        assertEquals(next.bottom, result.totalContentHeight, 0f)
    }
}