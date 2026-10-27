package com.lexpira.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [InkStroke] validation and transform invariants. */
class InkStrokeModelTest {

    private fun sample(
        x: Float,
        y: Float,
        t: Long = 0L,
        pressure: Float? = null,
        tool: StylusSample.SampleToolType = StylusSample.SampleToolType.STYLUS,
    ) = StylusSample(x, y, pressure, null, null, t, tool)

    private fun style(
        color: Int = 0xFF000000.toInt(),
        thickness: Float = 2f,
        opacity: Float = 1f,
        sensitivity: Float = 0.5f,
    ) = InkStrokeStyle(color, thickness, opacity, sensitivity)

    private fun stroke(
        id: String = "s1",
        samples: List<StylusSample> = listOf(sample(0f, 0f), sample(10f, 10f)),
        strokeStyle: InkStrokeStyle = style(),
        batch: ByteArray? = null,
        brush: ByteArray? = null,
    ): InkStroke {
        val bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) })
        return InkStroke(
            id = id,
            documentId = "doc",
            documentRevision = 1,
            pageIndex = 0,
            brushPresetId = "ballpoint",
            style = strokeStyle,
            samples = samples,
            bounds = bounds,
            zOrder = 0,
            createdAt = 100L,
            updatedAt = 100L,
            inputBatchBlob = batch,
            brushFamilyBlob = brush,
        )
    }

    @Test
    fun strokeConstructionValidatesSamplesAndCoordinateSpaceVersion() {
        assertThrows(IllegalArgumentException::class.java) {
            InkStroke(
                id = "s1", documentId = "doc", documentRevision = 1, pageIndex = 0,
                brushPresetId = "p", style = style(),
                samples = emptyList(),
                bounds = InkPageRect(0f, 0f, 0f, 0f), zOrder = 0,
                createdAt = 0L, updatedAt = 0L,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            InkStroke(
                id = "s1", documentId = "doc", documentRevision = 1, pageIndex = 0,
                brushPresetId = "p", style = style(),
                coordinateSpaceVersion = COORDINATE_SPACE_VERSION + 1,
                samples = listOf(sample(0f, 0f)),
                bounds = InkPageRect(0f, 0f, 0f, 0f), zOrder = 0,
                createdAt = 0L, updatedAt = 0L,
            )
        }
        assertEquals(1, COORDINATE_SPACE_VERSION)
    }

    @Test
    fun styleRangesAreValidated() {
        assertThrows(IllegalArgumentException::class.java) { style(thickness = 0f) }
        assertThrows(IllegalArgumentException::class.java) { style(thickness = -1f) }
        assertThrows(IllegalArgumentException::class.java) { style(opacity = -0.01f) }
        assertThrows(IllegalArgumentException::class.java) { style(opacity = 1.01f) }
        assertThrows(IllegalArgumentException::class.java) { style(sensitivity = -0.5f) }
        assertThrows(IllegalArgumentException::class.java) { style(sensitivity = 1.5f) }
        // Boundary values are legal.
        style(opacity = 0f)
        style(opacity = 1f)
        style(sensitivity = 0f)
        style(sensitivity = 1f)
    }

    @Test
    fun translatedMovesSamplesAndBoundsExactly() {
        val original = stroke()
        val moved = original.translated(dx = 5f, dy = -3f, updatedAt = 999L)

        assertEquals(999L, moved.updatedAt)
        assertEquals(listOf(sample(5f, -3f), sample(15f, 7f)), moved.samples)
        assertEquals(InkPageRect(5f, -3f, 15f, 7f), moved.bounds)
        // Translating a bounds computed from samples keeps them consistent.
        assertEquals(InkPageRect.of(moved.samples.map { InkPagePoint(it.x, it.y) }), moved.bounds)
        // Original untouched, blob invalidated.
        assertEquals(listOf(sample(0f, 0f), sample(10f, 10f)), original.samples)
        assertNull(moved.inputBatchBlob)
    }

    @Test
    fun transformedScalesAndOffsetsSamplesAndBounds() {
        val original = stroke(samples = listOf(sample(1f, 2f), sample(3f, 4f)))
        val scaled = original.transformed(scale = 2f, dx = 10f, dy = 20f, updatedAt = 500L)

        assertEquals(500L, scaled.updatedAt)
        assertEquals(listOf(sample(12f, 24f), sample(16f, 28f)), scaled.samples)
        assertEquals(InkPageRect(12f, 24f, 16f, 28f), scaled.bounds)
        assertEquals(InkPageRect.of(scaled.samples.map { InkPagePoint(it.x, it.y) }), scaled.bounds)
        assertNull(scaled.inputBatchBlob)

        // Non-positive scale is rejected.
        assertThrows(IllegalArgumentException::class.java) {
            original.transformed(scale = 0f, dx = 0f, dy = 0f, updatedAt = 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            original.transformed(scale = -1f, dx = 0f, dy = 0f, updatedAt = 1L)
        }
    }

    @Test
    fun withStyleReplacesStyleAndInvalidatesBrushFamily() {
        val original = stroke(brush = byteArrayOf(1, 2, 3))
        val newStyle = style(color = 0xFF00FF00.toInt(), thickness = 4f, opacity = 0.5f, sensitivity = 0f)
        val restyled = original.withStyle(newStyle, updatedAt = 700L)

        assertEquals(newStyle, restyled.style)
        assertEquals(700L, restyled.updatedAt)
        assertNull(restyled.brushFamilyBlob)
        // Samples untouched.
        assertEquals(original.samples, restyled.samples)
    }

    @Test
    fun withSamplesRecomputesBoundsRejectsEmptyAndInvalidatesBatch() {
        val original = stroke(batch = byteArrayOf(9, 9))
        val replacement = listOf(sample(2f, 3f), sample(4f, 8f), sample(-1f, 0f))
        val updated = original.withSamples(replacement, updatedAt = 300L)

        assertEquals(replacement, updated.samples)
        assertEquals(InkPageRect(-1f, 0f, 4f, 8f), updated.bounds)
        assertEquals(300L, updated.updatedAt)
        assertNull(updated.inputBatchBlob)

        assertThrows(IllegalArgumentException::class.java) {
            original.withSamples(emptyList(), updatedAt = 1L)
        }
    }

    @Test
    fun equalityAndHashingAreByIdOnly() {
        val a = stroke(id = "same", samples = listOf(sample(1f, 1f)))
        val b = stroke(id = "same", samples = listOf(sample(99f, 99f)), strokeStyle = style(thickness = 9f))
        val c = stroke(id = "other")

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)
        assertNotEquals(a, "same")
        assertFalse(a.equals(null))
    }
}