package com.lexpira.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure-JVM tests for [InkHistoryManager] command execution, undo/redo and bounds. */
class InkHistoryManagerTest {

    private lateinit var store: InMemoryInkStrokeStore
    private lateinit var history: InkHistoryManager

    private fun sample(x: Float, y: Float, t: Long = 0L) =
        StylusSample(x, y, 0.5f, null, null, t, StylusSample.SampleToolType.STYLUS)

    private fun stroke(
        id: String,
        pageIndex: Int = 0,
        zOrder: Int = 0,
        samples: List<StylusSample> = listOf(sample(0f, 0f), sample(10f, 10f)),
    ): InkStroke = InkStroke(
        id = id,
        documentId = "doc",
        documentRevision = 1,
        pageIndex = pageIndex,
        brushPresetId = "ballpoint",
        style = InkStrokeStyle(0xFF000000.toInt(), 2f, 1f, 0.5f),
        samples = samples,
        bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
        zOrder = zOrder,
        createdAt = 1L,
        updatedAt = 1L,
    )

    /** InkStroke equality is id-based; compare real state field by field. */
    private fun assertSameState(expected: InkStroke, actual: InkStroke?) {
        assertEquals(expected.id, actual?.id)
        assertEquals(expected.samples, actual?.samples)
        assertEquals(expected.bounds, actual?.bounds)
        assertEquals(expected.style, actual?.style)
        assertEquals(expected.updatedAt, actual?.updatedAt)
        assertEquals(expected.documentRevision, actual?.documentRevision)
        assertEquals(expected.pageIndex, actual?.pageIndex)
        assertEquals(expected.zOrder, actual?.zOrder)
    }

    @Before
    fun setUp() {
        store = InMemoryInkStrokeStore()
        history = InkHistoryManager()
    }

    @Test
    fun addStrokeExecuteUndoRedo() {
        val target = stroke("a")
        val ids = history.execute(InkCommand.AddStroke(target), store)
        assertEquals(setOf("a"), ids)
        assertSameState(target, store.stroke("a"))
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        assertEquals(setOf("a"), history.undo(store))
        assertNull(store.stroke("a"))
        assertTrue(history.canRedo)

        assertEquals(setOf("a"), history.redo(store))
        assertSameState(target, store.stroke("a"))
    }

    @Test
    fun eraseStrokeExecuteUndoRedo() {
        val target = stroke("a")
        store.add(target)
        val ids = history.execute(InkCommand.EraseStroke(target), store)
        assertEquals(setOf("a"), ids)
        assertNull(store.stroke("a"))

        history.undo(store)
        assertSameState(target, store.stroke("a"))

        history.redo(store)
        assertNull(store.stroke("a"))
    }

    @Test
    fun moveStrokesExecuteUndoRestoresSamplesAndBoundsExactly() {
        val s1 = stroke("a")
        val s2 = stroke("b")
        store.add(s1)
        store.add(s2)

        val ids = history.execute(InkCommand.MoveStrokes(listOf(s1, s2), 5f, -2f, 500L), store)
        assertEquals(setOf("a", "b"), ids)
        assertEquals(listOf(sample(5f, -2f), sample(15f, 8f)), store.stroke("a")!!.samples)
        assertEquals(InkPageRect(5f, -2f, 15f, 8f), store.stroke("b")!!.bounds)
        assertEquals(500L, store.stroke("a")!!.updatedAt)

        history.undo(store)
        assertSameState(s1, store.stroke("a"))
        assertSameState(s2, store.stroke("b"))
    }

    @Test
    fun transformStrokesExecuteUndoRestoresState() {
        val s1 = stroke("a")
        store.add(s1)
        val ids = history.execute(InkCommand.TransformStrokes(listOf(s1), 2f, 0f, 0f, 600L), store)
        assertEquals(setOf("a"), ids)
        assertEquals(listOf(sample(0f, 0f), sample(20f, 20f)), store.stroke("a")!!.samples)
        assertEquals(InkPageRect(0f, 0f, 20f, 20f), store.stroke("a")!!.bounds)

        // Non-positive scale is rejected at command construction.
        assertThrows(IllegalArgumentException::class.java) {
            InkCommand.TransformStrokes(listOf(s1), 0f, 0f, 0f, 1L)
        }

        history.undo(store)
        assertSameState(s1, store.stroke("a"))
    }

    @Test
    fun changeStrokeStyleExecuteUndoRestoresStyle() {
        val s1 = stroke("a")
        store.add(s1)
        val newStyle = InkStrokeStyle(0xFF00FF00.toInt(), 6f, 0.3f, 0.9f)
        val ids = history.execute(InkCommand.ChangeStrokeStyle(listOf(s1), newStyle, 700L), store)
        assertEquals(setOf("a"), ids)
        assertEquals(newStyle, store.stroke("a")!!.style)
        assertEquals(700L, store.stroke("a")!!.updatedAt)

        history.undo(store)
        assertSameState(s1, store.stroke("a"))
    }

    @Test
    fun deleteSelectionExecuteUndoRestoresAll() {
        val s1 = stroke("a")
        val s2 = stroke("b", pageIndex = 1)
        store.add(s1)
        store.add(s2)

        val ids = history.execute(InkCommand.DeleteSelection(listOf(s1, s2)), store)
        assertEquals(setOf("a", "b"), ids)
        assertTrue(store.allStrokes().isEmpty())

        history.undo(store)
        assertSameState(s1, store.stroke("a"))
        assertSameState(s2, store.stroke("b"))
    }

    @Test
    fun duplicateSelectionExecuteUndoRemovesOnlyCopies() {
        val s1 = stroke("a")
        store.add(s1)
        val copy = s1.copy(id = "a-copy", updatedAt = 800L).translated(3f, 4f, 800L)

        val ids = history.execute(InkCommand.DuplicateSelection(listOf(copy)), store)
        assertEquals(setOf("a-copy"), ids)
        assertEquals(2, store.allStrokes().size)
        assertEquals(listOf(sample(3f, 4f), sample(13f, 14f)), store.stroke("a-copy")!!.samples)

        history.undo(store)
        assertEquals(listOf("a"), store.allStrokes().map { it.id })
        assertSameState(s1, store.stroke("a"))
    }

    @Test
    fun redoStackClearedOnDivergentEdit() {
        val s1 = stroke("a")
        history.execute(InkCommand.AddStroke(stroke("x")), store)
        history.undo(store)
        assertTrue(history.canRedo)

        history.execute(InkCommand.AddStroke(s1), store) // divergent edit
        assertFalse(history.canRedo)
        assertNull(history.redo(store))
        assertEquals(listOf("a"), store.allStrokes().map { it.id })
    }

    @Test
    fun alternatingUndoRedoSequencesNeverLoseEntries() {
        val a = stroke("a")
        val b = stroke("b")
        history.execute(InkCommand.AddStroke(a), store)
        history.execute(InkCommand.AddStroke(b), store)
        history.execute(InkCommand.DeleteSelection(listOf(a)), store)

        assertEquals(setOf("a"), history.undo(store)) // undo delete
        assertEquals(setOf("b"), history.undo(store)) // undo add b
        assertEquals(setOf("b"), history.redo(store)) // redo add b
        assertEquals(setOf("b"), history.undo(store)) // undo add b again
        assertEquals(setOf("a"), history.undo(store)) // undo add a
        assertFalse(history.canUndo)
        assertNull(history.undo(store))
        assertTrue(store.allStrokes().isEmpty())

        // Redo all the way forward.
        assertEquals(setOf("a"), history.redo(store))
        assertEquals(setOf("b"), history.redo(store))
        assertEquals(setOf("a"), history.redo(store))
        assertFalse(history.canRedo)
        assertNull(history.redo(store))
        assertEquals(listOf("b"), store.allStrokes().map { it.id })
    }

    @Test
    fun boundedMemoryDropsOldestCommands() {
        history = InkHistoryManager(maxEntries = 3)
        for (i in 1..5) {
            history.execute(InkCommand.AddStroke(stroke("s$i")), store)
        }
        assertEquals(3, history.undoCount)

        // Only the newest 3 can be undone; the two oldest strokes stay applied.
        history.undo(store)
        history.undo(store)
        history.undo(store)
        assertFalse(history.canUndo)
        assertEquals(listOf("s1", "s2"), store.allStrokes().map { it.id })

        // clear() empties both stacks.
        history.execute(InkCommand.AddStroke(stroke("s6")), store)
        history.undo(store)
        history.clear()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertNull(history.undo(store))
        assertNull(history.redo(store))
    }
}