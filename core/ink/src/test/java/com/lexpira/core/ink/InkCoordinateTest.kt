package com.lexpira.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [InkPageRect] and [InkAffineTransform]. */
class InkCoordinateTest {

    private fun p(x: Float, y: Float) = InkPagePoint(x, y)

    private fun assertPointEquals(expected: InkPagePoint, actual: InkPagePoint, eps: Float = 1e-3f) {
        assertEquals(expected.x, actual.x, eps)
        assertEquals(expected.y, actual.y, eps)
    }

    // ---- InkPageRect ----

    @Test
    fun rectOfComputesMinMaxOfPoints() {
        val rect = InkPageRect.of(listOf(p(5f, 1f), p(-2f, 8f), p(3f, -4f), p(0f, 0f)))
        assertEquals(InkPageRect(-2f, -4f, 5f, 8f), rect)
        assertEquals(7f, rect.width, 0f)
        assertEquals(12f, rect.height, 0f)

        // Single point degenerates to zero size.
        val single = InkPageRect.of(listOf(p(3f, 3f)))
        assertEquals(InkPageRect(3f, 3f, 3f, 3f), single)
        assertEquals(0f, single.width, 0f)
        assertEquals(0f, single.height, 0f)

        // Empty input is rejected.
        assertThrows(IllegalArgumentException::class.java) { InkPageRect.of(emptyList()) }
    }

    @Test
    fun rectUnionExpandsToCoverBoth() {
        val a = InkPageRect(0f, 0f, 10f, 10f)
        val b = InkPageRect(-5f, 2f, 3f, 20f)
        assertEquals(InkPageRect(-5f, 0f, 10f, 20f), a.union(b))
        assertEquals(a.union(b), b.union(a))
    }

    @Test
    fun rectTranslatedShiftsAllEdges() {
        val rect = InkPageRect(1f, 2f, 3f, 4f)
        assertEquals(InkPageRect(6f, -1f, 8f, 1f), rect.translated(5f, -3f))
    }

    @Test
    fun rectContainsIsInclusiveOnEdges() {
        val rect = InkPageRect(0f, 0f, 10f, 10f)
        assertTrue(rect.contains(5f, 5f))
        assertTrue(rect.contains(0f, 0f))
        assertTrue(rect.contains(10f, 10f))
        assertTrue(rect.contains(0f, 10f))
        assertFalse(rect.contains(-0.1f, 5f))
        assertFalse(rect.contains(10.1f, 5f))
        assertFalse(rect.contains(5f, -0.1f))
        assertFalse(rect.contains(5f, 10.1f))
    }

    // ---- InkAffineTransform ----

    @Test
    fun fromAnchorsDerivesExactPageToViewportMappingAndRoundTrips() {
        // Known relationship: viewport = page * 2 + (10, 20).
        val t = InkAffineTransform.fromAnchors(
            p1v = p(10f, 20f), p1p = p(0f, 0f),
            p2v = p(30f, 60f), p2p = p(10f, 20f),
        )!!
        assertEquals(2f, t.scaleX, 0f)
        assertEquals(2f, t.scaleY, 0f)
        assertEquals(10f, t.translateX, 0f)
        assertEquals(20f, t.translateY, 0f)

        // Both anchors map exactly; arbitrary points round-trip through both directions.
        assertPointEquals(p(10f, 20f), t.pageToViewport(p(0f, 0f)))
        assertPointEquals(p(30f, 60f), t.pageToViewport(p(10f, 20f)))
        val page = p(-7.5f, 33.25f)
        assertPointEquals(page, t.viewportToPage(t.pageToViewport(page)))
        assertPointEquals(page, t.pageToViewport(t.viewportToPage(page)))
    }

    @Test
    fun invertComposesToIdentity() {
        val t = InkAffineTransform.fromAnchors(
            p1v = p(5f, -3f), p1p = p(1f, 2f),
            p2v = p(15f, 7f), p2p = p(3f, 4f),
        )!!
        val inv = t.invert()
        // inv.pageToViewport implements the viewport -> page direction of t.
        assertPointEquals(p(1f, 2f), inv.pageToViewport(p(5f, -3f)))
        assertPointEquals(p(3f, 4f), inv.pageToViewport(p(15f, 7f)))
        val point = p(12f, -8f)
        // t ∘ inv = identity and inv ∘ t = identity in both directions.
        assertPointEquals(point, t.pageToViewport(inv.pageToViewport(point)))
        assertPointEquals(point, inv.pageToViewport(t.pageToViewport(point)))
        // Double invert returns to the original mapping.
        assertPointEquals(t.pageToViewport(point), t.invert().invert().pageToViewport(point))
    }

    @Test
    fun degenerateAnchorsReturnNull() {
        // Identical page x or y -> division by zero -> non-finite scale.
        assertNull(
            InkAffineTransform.fromAnchors(p(1f, 1f), p(0f, 0f), p(2f, 2f), p(0f, 5f)),
        )
        assertNull(
            InkAffineTransform.fromAnchors(p(1f, 1f), p(0f, 0f), p(2f, 2f), p(5f, 0f)),
        )
        // Identical anchor pairs -> both axes degenerate.
        assertNull(
            InkAffineTransform.fromAnchors(p(1f, 1f), p(2f, 2f), p(1f, 1f), p(2f, 2f)),
        )
        // Zero viewport delta with distinct page anchors -> zero scale rejected.
        assertNull(
            InkAffineTransform.fromAnchors(p(4f, 4f), p(0f, 0f), p(4f, 4f), p(9f, 9f)),
        )
    }
}