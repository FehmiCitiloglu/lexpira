package com.lexpira.core.ink

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class InkClipboardTest {

    private fun sampleStroke(id: String, pageIndex: Int = 0, x0: Float = 40f, y0: Float = 60f): InkStroke {
        val samples = listOf(
            StylusSample(x0, y0, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(x0 + 60f, y0, 0.5f, null, null, 12L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc-a",
            documentRevision = 0,
            pageIndex = pageIndex,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(Color.BLUE, 3f, 1f, 0.4f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 2,
            createdAt = 100L,
            updatedAt = 100L,
        )
    }

    @Test
    fun `copy and paste onto same page nudges coordinates and generates fresh ids`() {
        val clipboard = InkClipboard()
        assertFalse(clipboard.hasContent)
        val s1 = sampleStroke("s1", pageIndex = 1, x0 = 40f, y0 = 60f)
        assertTrue(clipboard.copy(listOf(s1)))
        assertEquals(1, clipboard.count)

        var z = 10
        var seq = 0
        val pasted = clipboard.paste(
            targetDocumentId = "doc-a",
            targetDocumentRevision = 0,
            targetPageIndex = 1,
            updatedAt = 500L,
            nextZOrder = { z++ },
            newId = { "paste-${++seq}" },
        )

        assertEquals(1, pasted.size)
        val copy = pasted.single()
        assertNotEquals("s1", copy.id)
        assertEquals(1, copy.pageIndex)
        assertEquals(10, copy.zOrder)
        assertEquals(40f + InkClipboard.DEFAULT_SAME_PAGE_OFFSET_PT, copy.bounds.left, 0.01f)
        assertEquals(60f + InkClipboard.DEFAULT_SAME_PAGE_OFFSET_PT, copy.bounds.top, 0.01f)
    }

    @Test
    fun `paste onto another page preserves original coordinates and updates pageIndex`() {
        val clipboard = InkClipboard()
        val s1 = sampleStroke("s1", pageIndex = 0, x0 = 80f, y0 = 120f)
        clipboard.copy(listOf(s1))

        var z = 5
        var seq = 0
        val pasted = clipboard.paste(
            targetDocumentId = "doc-a",
            targetDocumentRevision = 0,
            targetPageIndex = 4,
            updatedAt = 600L,
            nextZOrder = { z++ },
            newId = { "p-${++seq}" },
        )

        val copy = pasted.single()
        assertEquals(4, copy.pageIndex)
        assertEquals(80f, copy.bounds.left, 0.01f)
        assertEquals(120f, copy.bounds.top, 0.01f)
    }

    @Test
    fun `paste with targetCenter recenters selection on requested point`() {
        val clipboard = InkClipboard()
        val s1 = sampleStroke("s1", pageIndex = 0, x0 = 40f, y0 = 60f) // center (70, 60)
        clipboard.copy(listOf(s1))

        val pasted = clipboard.paste(
            targetDocumentId = "doc-b",
            targetDocumentRevision = 2,
            targetPageIndex = 3,
            updatedAt = 700L,
            nextZOrder = { 1 },
            newId = { "centered-1" },
            targetCenter = InkPagePoint(200f, 300f),
        )

        val copy = pasted.single()
        assertEquals("doc-b", copy.documentId)
        assertEquals(2, copy.documentRevision)
        assertEquals(3, copy.pageIndex)
        val cx = (copy.bounds.left + copy.bounds.right) * 0.5f
        val cy = (copy.bounds.top + copy.bounds.bottom) * 0.5f
        assertEquals(200f, cx, 0.01f)
        assertEquals(300f, cy, 0.01f)
    }

    @Test
    fun `cut removes originals undoably while retaining clipboard payload`() {
        val store = InMemoryInkStrokeStore()
        val history = InkHistoryManager()
        val clipboard = InkClipboard()
        val s1 = sampleStroke("s-cut", pageIndex = 0)
        history.execute(InkCommand.AddStroke(s1), store)

        val cutCmd = clipboard.cut(listOf(s1))
        assertNotNull(cutCmd)
        history.execute(cutCmd!!, store)
        assertTrue(store.allStrokes().isEmpty())
        assertTrue(clipboard.hasContent)

        history.undo(store)
        assertEquals(listOf("s-cut"), store.allStrokes().map { it.id })
        assertTrue(clipboard.hasContent)
    }

    @Test
    fun `stroke rotation command rotates accurately around pivot and supports undo and redo`() {
        val store = InMemoryInkStrokeStore()
        val history = InkHistoryManager()
        val controller = InkSelectionController()
        val horizontal = sampleStroke("rot-1", x0 = 100f, y0 = 100f) // (100,100) -> (160,100), center (130, 100)
        history.execute(InkCommand.AddStroke(horizontal), store)

        val cmd = controller.rotateCommand(
            selection = listOf(horizontal),
            angleRadians = (PI / 2.0).toFloat(), // +90 degrees
            originX = 130f,
            originY = 100f,
            updatedAt = 900L,
        )!!
        history.execute(cmd, store)

        val rotated = store.stroke("rot-1")!!
        // (100,100) rotated +90 deg around (130,100) -> (130, 70); (160,100) -> (130, 130)
        assertEquals(130f, rotated.samples[0].x, 0.05f)
        assertEquals(70f, rotated.samples[0].y, 0.05f)
        assertEquals(130f, rotated.samples[1].x, 0.05f)
        assertEquals(130f, rotated.samples[1].y, 0.05f)

        history.undo(store)
        val restored = store.stroke("rot-1")!!
        assertEquals(100f, restored.samples[0].x, 0.01f)
        assertEquals(160f, restored.samples[1].x, 0.01f)
    }
}
