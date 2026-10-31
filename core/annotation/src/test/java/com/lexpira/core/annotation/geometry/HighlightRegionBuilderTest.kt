package com.lexpira.core.annotation.geometry

import com.lexpira.core.annotation.geometry.HighlightRegionBuilder.HighlightBand
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.TextQuad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for [HighlightRegionBuilder]. Fixtures are hand-built and fully
 * deterministic. The central invariants under test: multiline selections stay
 * per-line rects (never one giant rect), and overlapping highlights have a
 * deterministic paint order with combined opacity capped at 0.75.
 */
class HighlightRegionBuilderTest {

    private fun quad(left: Float, top: Float, right: Float, bottom: Float) =
        TextQuad(left = left, top = top, right = right, bottom = bottom)

    private fun band(
        pageIndex: Int,
        rects: List<TextQuad>,
        annotationId: String,
        opacity: Float,
        semantic: HighlightSemantic = HighlightSemantic.CUSTOM,
        createdAt: Long = 0L,
        colorArgb: Long = 0x80FF0000,
    ) = HighlightBand(
        pageIndex = pageIndex,
        rects = rects,
        annotationId = annotationId,
        colorArgb = colorArgb,
        opacity = opacity,
        semantic = semantic,
        createdAt = createdAt,
    )

    // ---------------------------------------------------------------- bandsFor

    @Test
    fun multilineSelectionStaysMultipleRects() {
        val lines = listOf(
            quad(10f, 10f, 90f, 20f),
            quad(10f, 30f, 90f, 40f),
            quad(10f, 50f, 90f, 60f),
        )
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(PageGeometry(pageIndex = 0, quads = lines)),
            colorArgb = 0xFFFF0000,
            opacity = 0.5f,
        )
        assertEquals(1, bands.size)
        val rects = bands[0].rects
        // NOT collapsed to one giant rectangle.
        assertEquals(3, rects.size)
        assertNotEquals(1, rects.size)
        assertTrue(rects.containsAll(lines))
    }

    @Test
    fun sameLineWordQuadsMergeButLinesStaySeparate() {
        val word1 = quad(10f, 10f, 40f, 20f)
        val word2 = quad(42f, 10f, 80f, 20f) // gap 2 <= rowTolerance 2
        val line2 = quad(10f, 30f, 60f, 40f)
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(PageGeometry(pageIndex = 0, quads = listOf(word1, word2, line2))),
            colorArgb = 0xFFFF0000,
            opacity = 0.5f,
        )
        assertEquals(1, bands.size)
        val rects = bands[0].rects
        assertEquals(2, rects.size)
        assertTrue(rects.contains(quad(10f, 10f, 80f, 20f)))
        assertTrue(rects.contains(line2))
    }

    @Test
    fun crossPageSelectionProducesOneBandPerPage() {
        val page0 = listOf(quad(10f, 10f, 90f, 20f), quad(10f, 30f, 90f, 40f))
        val page2 = listOf(quad(5f, 5f, 50f, 15f))
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(
                PageGeometry(pageIndex = 0, quads = page0),
                PageGeometry(pageIndex = 2, quads = page2),
            ),
            colorArgb = 0xFF00FF00,
            opacity = 0.4f,
        )
        assertEquals(listOf(0, 2), bands.map { it.pageIndex })
        assertEquals(2, bands[0].rects.size)
        assertEquals(page2, bands[1].rects)
        assertEquals("a1", bands[0].annotationId)
    }

    @Test
    fun duplicatePageEntriesMergeIntoOneBand() {
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(
                PageGeometry(pageIndex = 1, quads = listOf(quad(10f, 10f, 40f, 20f))),
                PageGeometry(pageIndex = 1, quads = listOf(quad(10f, 30f, 40f, 40f))),
            ),
            colorArgb = 0xFF0000FF,
            opacity = 0.3f,
        )
        assertEquals(1, bands.size)
        assertEquals(2, bands[0].rects.size)
    }

    @Test
    fun bandsForCoercesOpacityIntoUnitRange() {
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(PageGeometry(pageIndex = 0, quads = listOf(quad(0f, 0f, 10f, 10f)))),
            colorArgb = 0xFF000000,
            opacity = 1.5f,
        )
        assertEquals(1.0f, bands[0].opacity, 0f)
    }

    @Test
    fun effectiveOpacityDefaultsToRequestedOpacity() {
        val bands = HighlightRegionBuilder.bandsFor(
            annotationId = "a1",
            geometry = listOf(PageGeometry(pageIndex = 0, quads = listOf(quad(0f, 0f, 10f, 10f)))),
            colorArgb = 0xFF000000,
            opacity = 0.5f,
        )
        assertEquals(0.5f, bands[0].effectiveOpacity, 0f)
    }

    // -------------------------------------------------------------- mergeQuads

    @Test
    fun mergeQuadsMergesSameLineAdjacentQuads() {
        val merged = HighlightRegionBuilder.mergeQuads(
            listOf(quad(10f, 10f, 40f, 20f), quad(42f, 10f, 80f, 20f))
        )
        assertEquals(listOf(quad(10f, 10f, 80f, 20f)), merged)
    }

    @Test
    fun mergeQuadsMergesOverlappingQuads() {
        val merged = HighlightRegionBuilder.mergeQuads(
            listOf(quad(0f, 0f, 20f, 10f), quad(15f, 0f, 30f, 10f))
        )
        assertEquals(listOf(quad(0f, 0f, 30f, 10f)), merged)
    }

    @Test
    fun mergeQuadsNeverMergesDifferentLines() {
        val line1 = quad(0f, 0f, 10f, 10f)  // centerY 5
        val line2 = quad(0f, 12f, 10f, 22f) // centerY 17
        val merged = HighlightRegionBuilder.mergeQuads(listOf(line1, line2))
        assertEquals(2, merged.size)
        assertTrue(merged.containsAll(listOf(line1, line2)))
    }

    @Test
    fun mergeQuadsKeepsSameLineQuadsApartWhenGapExceedsTolerance() {
        val quads = listOf(quad(0f, 0f, 10f, 10f), quad(15f, 0f, 25f, 10f))
        // Horizontal gap 5 > default tolerance 2: stays two rects.
        assertEquals(2, HighlightRegionBuilder.mergeQuads(quads).size)
        // With a bigger tolerance the same pair merges.
        assertEquals(listOf(quad(0f, 0f, 25f, 10f)), HighlightRegionBuilder.mergeQuads(quads, rowTolerance = 6f))
    }

    @Test
    fun mergeQuadsToleranceOnlyGroupsNearRows() {
        val quads = listOf(quad(0f, 0f, 10f, 10f), quad(0f, 7f, 10f, 17f))
        // centerY 5 vs centerY 12: difference 7 > 2.
        assertEquals(2, HighlightRegionBuilder.mergeQuads(quads).size)
        // Within tolerance they collapse to one line rect.
        val merged = HighlightRegionBuilder.mergeQuads(quads, rowTolerance = 8f)
        assertEquals(listOf(quad(0f, 0f, 10f, 17f)), merged)
    }

    @Test
    fun mergeQuadsHandlesEmptyAndSingle() {
        assertTrue(HighlightRegionBuilder.mergeQuads(emptyList()).isEmpty())
        val single = quad(1f, 2f, 3f, 4f)
        assertEquals(listOf(single), HighlightRegionBuilder.mergeQuads(listOf(single)))
    }

    @Test
    fun mergeQuadsOutputIsSortedAndDeterministic() {
        val quads = listOf(
            quad(21f, 50f, 40f, 60f),
            quad(10f, 10f, 20f, 20f),
            quad(21f, 10f, 40f, 20f),
            quad(10f, 50f, 20f, 60f),
        )
        val once = HighlightRegionBuilder.mergeQuads(quads)
        val twice = HighlightRegionBuilder.mergeQuads(quads.reversed())
        assertEquals(once, twice)
        assertEquals(listOf(quad(10f, 10f, 40f, 20f), quad(10f, 50f, 40f, 60f)), once)
    }

    // ---------------------------------------------------------- resolveOverlaps

    @Test
    fun defaultPrecedenceIsImportantFirst() {
        assertEquals(
            listOf(
                HighlightSemantic.IMPORTANT,
                HighlightSemantic.DEFINITION,
                HighlightSemantic.EVIDENCE,
                HighlightSemantic.QUESTION,
                HighlightSemantic.REVIEW,
                HighlightSemantic.CUSTOM,
            ),
            HighlightRegionBuilder.DEFAULT_PRECEDENCE,
        )
    }

    @Test
    fun loneBandIsCappedAtMaxCombinedOpacity() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.9f))
        )
        assertEquals(HighlightRegionBuilder.MAX_COMBINED_OPACITY, resolved[0].effectiveOpacity, 0f)
        assertEquals(0.75f, resolved[0].effectiveOpacity, 0f)
    }

    @Test
    fun nonOverlappingBandsKeepTheirOwnOpacity() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.6f),
                band(0, listOf(quad(20f, 0f, 30f, 10f)), "b", opacity = 0.6f),
            )
        )
        assertEquals(0.6f, resolved.first { it.annotationId == "a" }.effectiveOpacity, 0f)
        assertEquals(0.6f, resolved.first { it.annotationId == "b" }.effectiveOpacity, 0f)
    }

    @Test
    fun overlappingBandsCombinedOpacityIsCappedAtPoint75() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.6f, createdAt = 1L),
                band(0, listOf(quad(5f, 0f, 15f, 10f)), "b", opacity = 0.6f, createdAt = 2L),
            )
        )
        val combined = resolved.sumOf { it.effectiveOpacity.toDouble() }.toFloat()
        assertEquals(0.75f, combined, 1e-4f)
        // Uniform scaling preserves relative weights: 0.6 * (0.75 / 1.2) = 0.375.
        assertEquals(0.375f, resolved[0].effectiveOpacity, 1e-4f)
        assertEquals(0.375f, resolved[1].effectiveOpacity, 1e-4f)
    }

    @Test
    fun overlappingClusterMathScalesUniformly() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.4f),
                band(0, listOf(quad(5f, 0f, 15f, 10f)), "b", opacity = 0.4f),
                band(0, listOf(quad(8f, 0f, 18f, 10f)), "c", opacity = 0.4f),
            )
        )
        // Total 1.2 > 0.75: each becomes 0.4 * (0.75 / 1.2) = 0.25.
        for (r in resolved) assertEquals(0.25f, r.effectiveOpacity, 1e-4f)
        assertEquals(0.75f, resolved.sumOf { it.effectiveOpacity.toDouble() }.toFloat(), 1e-4f)
    }

    @Test
    fun chainOverlapsClusterTransitively() {
        // a touches b, b touches c, a and c are disjoint: still ONE cluster.
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.6f),
                band(0, listOf(quad(5f, 0f, 15f, 10f)), "b", opacity = 0.6f),
                band(0, listOf(quad(12f, 0f, 22f, 10f)), "c", opacity = 0.6f),
            )
        )
        assertEquals(0.75f, resolved.sumOf { it.effectiveOpacity.toDouble() }.toFloat(), 1e-4f)
    }

    @Test
    fun touchingEdgesDoNotCountAsOverlap() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.6f),
                band(0, listOf(quad(10f, 0f, 20f, 10f)), "b", opacity = 0.6f),
            )
        )
        assertEquals(0.6f, resolved[0].effectiveOpacity, 0f)
        assertEquals(0.6f, resolved[1].effectiveOpacity, 0f)
    }

    @Test
    fun sameRectsOnDifferentPagesNeverOverlap() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.6f),
                band(1, listOf(quad(0f, 0f, 10f, 10f)), "b", opacity = 0.6f),
            )
        )
        assertEquals(0.6f, resolved[0].effectiveOpacity, 0f)
        assertEquals(0.6f, resolved[1].effectiveOpacity, 0f)
    }

    @Test
    fun laterCreatedRendersOnTop() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "old", opacity = 0.3f, createdAt = 1L),
                band(0, listOf(quad(5f, 0f, 15f, 10f)), "new", opacity = 0.3f, createdAt = 2L),
            )
        )
        // Paint order: earlier creation first, so "new" renders on top.
        assertEquals(listOf("old", "new"), resolved.map { it.annotationId })
    }

    @Test
    fun semanticPrecedenceBreaksTimestampTies() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(
                    0, listOf(quad(0f, 0f, 10f, 10f)), "custom", opacity = 0.3f,
                    semantic = HighlightSemantic.CUSTOM, createdAt = 5L,
                ),
                band(
                    0, listOf(quad(5f, 0f, 15f, 10f)), "important", opacity = 0.3f,
                    semantic = HighlightSemantic.IMPORTANT, createdAt = 5L,
                ),
            )
        )
        // Higher semantic precedence (earlier in the precedence list) renders on top.
        assertEquals(listOf("custom", "important"), resolved.map { it.annotationId })
    }

    @Test
    fun unlistedSemanticsRankLowestAndTieById() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(
                    0, listOf(quad(0f, 0f, 10f, 10f)), "review", opacity = 0.3f,
                    semantic = HighlightSemantic.REVIEW, createdAt = 5L,
                ),
                band(
                    0, listOf(quad(5f, 0f, 15f, 10f)), "definition", opacity = 0.3f,
                    semantic = HighlightSemantic.DEFINITION, createdAt = 5L,
                ),
            ),
            precedence = listOf(HighlightSemantic.IMPORTANT),
        )
        // Only IMPORTANT is listed; DEFINITION and REVIEW both rank below it and
        // fall back to deterministic annotationId order among themselves.
        assertEquals(listOf("definition", "review"), resolved.map { it.annotationId })
    }

    @Test
    fun customPrecedenceIsHonored() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(
                    0, listOf(quad(0f, 0f, 10f, 10f)), "definition", opacity = 0.3f,
                    semantic = HighlightSemantic.DEFINITION, createdAt = 5L,
                ),
                band(
                    0, listOf(quad(5f, 0f, 15f, 10f)), "important", opacity = 0.3f,
                    semantic = HighlightSemantic.IMPORTANT, createdAt = 5L,
                ),
            ),
            precedence = listOf(HighlightSemantic.DEFINITION, HighlightSemantic.IMPORTANT),
        )
        // With this custom list DEFINITION outranks IMPORTANT.
        assertEquals(listOf("important", "definition"), resolved.map { it.annotationId })
    }

    @Test
    fun fullTiesBreakDeterministicallyByAnnotationId() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "zeta", opacity = 0.3f, createdAt = 7L),
                band(0, listOf(quad(5f, 0f, 15f, 10f)), "alpha", opacity = 0.3f, createdAt = 7L),
            )
        )
        assertEquals(listOf("alpha", "zeta"), resolved.map { it.annotationId })
    }

    @Test
    fun resolveOverlapsIsDeterministicRegardlessOfInputOrder() {
        val bands = listOf(
            band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 0.5f, createdAt = 1L),
            band(0, listOf(quad(5f, 0f, 15f, 10f)), "b", opacity = 0.7f, createdAt = 2L),
            band(1, listOf(quad(0f, 0f, 10f, 10f)), "c", opacity = 0.2f, createdAt = 2L),
        )
        val once = HighlightRegionBuilder.resolveOverlaps(bands)
        val twice = HighlightRegionBuilder.resolveOverlaps(bands.reversed())
        assertEquals(once, twice)
    }

    @Test
    fun resolveOverlapsOfEmptyListIsEmpty() {
        assertTrue(HighlightRegionBuilder.resolveOverlaps(emptyList()).isEmpty())
    }

    @Test
    fun paintOrderGroupsByPageThenCreation() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(
                band(2, listOf(quad(0f, 0f, 10f, 10f)), "p2", opacity = 0.3f, createdAt = 9L),
                band(0, listOf(quad(0f, 0f, 10f, 10f)), "p0-new", opacity = 0.3f, createdAt = 2L),
                band(0, listOf(quad(50f, 0f, 60f, 10f)), "p0-old", opacity = 0.3f, createdAt = 1L),
            )
        )
        assertEquals(listOf(0, 0, 2), resolved.map { it.pageIndex })
        assertEquals(listOf("p0-old", "p0-new", "p2"), resolved.map { it.annotationId })
    }

    @Test
    fun opacityCoercionAppliesBeforeCap() {
        val resolved = HighlightRegionBuilder.resolveOverlaps(
            listOf(band(0, listOf(quad(0f, 0f, 10f, 10f)), "a", opacity = 3f))
        )
        // 3f coerces to 1f, then the single-band cap brings it to 0.75f.
        assertEquals(0.75f, resolved[0].effectiveOpacity, 0f)
    }
}