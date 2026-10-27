package com.lexpira.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure-JVM tests for [InkSelectionController] lasso geometry and selection commands. */
class InkSelectionControllerTest {

    private lateinit var controller: InkSelectionController
    private lateinit var store: InMemoryInkStrokeStore

    private fun p(x: Float, y: Float) = InkPagePoint(x, y)

    private fun strokeAt(id: String, vararg points: Pair<Float, Float>): InkStroke {
        val samples = points.mapIndexed { i, (x, y) ->
            StylusSample(x, y, 0.5f, null, null, i.toLong(), StylusSample.SampleToolType.STYLUS)
        }
        return InkStroke(
            id = id, documentId = "doc", documentRevision = 1, pageIndex = 0,
            brushPresetId = "ballpoint",
            style = InkStrokeStyle(0xFF000000.toInt(), 2f, 1f, 0.5f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { p(it.x, it.y) }),
            zOrder = 0, createdAt = 1L, updatedAt = 1L,
        )
    }

    /** Square lasso (0,0)-(100,100). */
    private fun squareLasso() = listOf(p(0f, 0f), p(100f, 0f), p(100f, 100f), p(0f, 100f))

    @Before
    fun setUp() {
        controller = InkSelectionController()
        store = InMemoryInkStrokeStore()
    }

    // ---- select / geometry ----

    @Test
    fun enclosedStrokeIsSelected() {
        val inside = strokeAt("inside", 10f to 10f, 20f to 20f)
        assertTrue(controller.enclosedBy(inside, squareLasso()))
        assertEquals(listOf(inside), controller.select(squareLasso(), listOf(inside)))

        // Endpoint fallback: a single-sample stroke has no segments to intersect,
        // yet its endpoint inside the lasso still selects it.
        val dot = strokeAt("dot", 50f to 50f)
        assertTrue(controller.crosses(dot, squareLasso()))
        assertEquals(listOf(dot), controller.select(squareLasso(), listOf(dot)))
    }

    @Test
    fun crossingStrokeIsSelected() {
        // Crosses the lasso boundary on both sides; not fully enclosed.
        val crossing = strokeAt("crossing", -10f to 50f, 110f to 50f)
        assertFalse(controller.enclosedBy(crossing, squareLasso()))
        assertTrue(controller.crosses(crossing, squareLasso()))
        assertEquals(listOf(crossing), controller.select(squareLasso(), listOf(crossing)))
    }

    @Test
    fun untouchedStrokeIsNotSelected() {
        val outside = strokeAt("outside", 200f to 200f, 210f to 210f)
        assertFalse(controller.enclosedBy(outside, squareLasso()))
        assertFalse(controller.crosses(outside, squareLasso()))
        assertTrue(controller.select(squareLasso(), listOf(outside)).isEmpty())
    }

    @Test
    fun degenerateLassoSelectsNothing() {
        val inside = strokeAt("inside", 10f to 10f, 20f to 20f)
        assertTrue(controller.select(emptyList(), listOf(inside)).isEmpty())
        assertTrue(controller.select(listOf(p(0f, 0f)), listOf(inside)).isEmpty())
        assertTrue(controller.select(listOf(p(0f, 0f), p(100f, 100f)), listOf(inside)).isEmpty())
    }

    @Test
    fun pointInPolygonEdgeCases() {
        val square = squareLasso()
        assertTrue(InkSelectionController.pointInPolygon(p(50f, 50f), square))
        assertFalse(InkSelectionController.pointInPolygon(p(150f, 50f), square))
        assertFalse(InkSelectionController.pointInPolygon(p(50f, -1f), square))
        // Ray-cast boundary convention: the left edge counts as inside, while
        // vertices land inconsistently (start vertex in, top-right vertex out).
        assertTrue(InkSelectionController.pointInPolygon(p(0f, 50f), square))
        assertTrue(InkSelectionController.pointInPolygon(p(0f, 0f), square))
        assertFalse(InkSelectionController.pointInPolygon(p(100f, 100f), square))
        // Degenerate polygons enclose nothing.
        assertFalse(InkSelectionController.pointInPolygon(p(0f, 0f), emptyList()))
        assertFalse(InkSelectionController.pointInPolygon(p(0f, 0f), listOf(p(0f, 0f))))
        assertFalse(
            InkSelectionController.pointInPolygon(p(50f, 50f), listOf(p(0f, 0f), p(100f, 0f))),
        )
    }

    @Test
    fun segmentsIntersectEdgeCases() {
        fun seg(a1: InkPagePoint, a2: InkPagePoint, b1: InkPagePoint, b2: InkPagePoint) =
            InkSelectionController.segmentsIntersect(a1, a2, b1, b2)
        // Proper X crossing.
        assertTrue(seg(p(0f, 0f), p(10f, 10f), p(0f, 10f), p(10f, 0f)))
        // Disjoint parallel segments.
        assertFalse(seg(p(0f, 0f), p(10f, 0f), p(0f, 10f), p(10f, 10f)))
        // Endpoint touch, T-junctions and collinear overlap are not strict crossings.
        assertFalse(seg(p(0f, 0f), p(10f, 10f), p(10f, 10f), p(20f, 20f)))
        assertFalse(seg(p(0f, 0f), p(10f, 0f), p(5f, 0f), p(5f, 10f)))
        assertFalse(seg(p(0f, 0f), p(10f, 0f), p(5f, 0f), p(20f, 0f)))
    }

    // ---- selection commands ----

    @Test
    fun moveCommandMovesSelectionAndUndoRestoresExactly() {
        val target = strokeAt("a", 10f to 10f, 20f to 20f)
        store.add(target)

        assertNull(controller.moveCommand(emptyList(), 5f, 5f, 1L))
        assertNull(controller.moveCommand(listOf(target), 0f, 0f, 1L))

        val cmd = controller.moveCommand(listOf(target), 5f, -5f, 900L)!!
        assertEquals(setOf("a"), cmd.affectedStrokeIds)
        cmd.apply(store)
        assertEquals(listOf(p(15f, 5f), p(25f, 15f)), store.stroke("a")!!.samples.map { p(it.x, it.y) })
        assertEquals(InkPageRect(15f, 5f, 25f, 15f), store.stroke("a")!!.bounds)
        assertEquals(900L, store.stroke("a")!!.updatedAt)

        cmd.revert(store)
        assertEquals(target.samples, store.stroke("a")!!.samples)
        assertEquals(target.bounds, store.stroke("a")!!.bounds)
        assertEquals(target.updatedAt, store.stroke("a")!!.updatedAt)
    }

    @Test
    fun transformCommandScalesAboutOriginAndUndoRestores() {
        val target = strokeAt("a", 20f to 20f, 30f to 30f)
        store.add(target)

        assertNull(controller.transformCommand(emptyList(), 2f, 0f, 0f, 1L))
        assertNull(controller.transformCommand(listOf(target), 1f, 0f, 0f, 1L))
        assertNull(controller.transformCommand(listOf(target), 0f, 0f, 0f, 1L))
        assertNull(controller.transformCommand(listOf(target), -2f, 0f, 0f, 1L))

        // Scale 2 about (10, 10): p' = 2p - 10.
        val cmd = controller.transformCommand(listOf(target), 2f, 10f, 10f, 950L)!!
        assertEquals(setOf("a"), cmd.affectedStrokeIds)
        cmd.apply(store)
        assertEquals(listOf(p(30f, 30f), p(50f, 50f)), store.stroke("a")!!.samples.map { p(it.x, it.y) })

        cmd.revert(store)
        assertEquals(target.samples, store.stroke("a")!!.samples)
        assertEquals(target.bounds, store.stroke("a")!!.bounds)
    }

    @Test
    fun styleAndDeleteCommandsChangeStoreAndUndoRestores() {
        val target = strokeAt("a", 1f to 1f, 2f to 2f)
        store.add(target)

        assertNull(controller.styleCommand(emptyList(), InkStrokeStyle(1, 2f, 1f, 0f), 1L))
        assertNull(controller.deleteCommand(emptyList()))

        val newStyle = InkStrokeStyle(0xFF123456.toInt(), 5f, 0.2f, 1f)
        val styleCmd = controller.styleCommand(listOf(target), newStyle, 880L)!!
        styleCmd.apply(store)
        assertEquals(newStyle, store.stroke("a")!!.style)
        styleCmd.revert(store)
        assertEquals(target.style, store.stroke("a")!!.style)

        val deleteCmd = controller.deleteCommand(listOf(target))!!
        assertEquals(setOf("a"), deleteCmd.affectedStrokeIds)
        deleteCmd.apply(store)
        assertNull(store.stroke("a"))
        deleteCmd.revert(store)
        assertEquals(target.samples, store.stroke("a")!!.samples)
    }

    @Test
    fun duplicateCommandCreatesOffsetCopiesWithFreshIdsAndUndoRemovesOnlyCopies() {
        val a = strokeAt("a", 10f to 10f, 20f to 20f)
        val b = strokeAt("b", 30f to 30f)
        store.add(a)
        store.add(b)

        assertNull(controller.duplicateCommand(emptyList(), 5f, 5f, 1L) { "x" })

        var counter = 0
        val cmd = controller.duplicateCommand(listOf(a, b), 5f, -5f, 700L) { "copy-${++counter}" }!!
        assertEquals(setOf("copy-1", "copy-2"), cmd.affectedStrokeIds)
        cmd.apply(store)

        // Copies: fresh ids, offset samples/bounds, stamped updatedAt; originals untouched.
        assertEquals(4, store.allStrokes().size)
        val copyA = store.stroke("copy-1")!!
        assertEquals(listOf(p(15f, 5f), p(25f, 15f)), copyA.samples.map { p(it.x, it.y) })
        assertEquals(700L, copyA.updatedAt)
        assertEquals(listOf(p(35f, 25f)), store.stroke("copy-2")!!.samples.map { p(it.x, it.y) })
        assertEquals(a.samples, store.stroke("a")!!.samples)
        assertEquals(b.samples, store.stroke("b")!!.samples)

        cmd.revert(store)
        assertEquals(setOf("a", "b"), store.allStrokes().map { it.id }.toSet())
    }
}