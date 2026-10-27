package com.lexpira.core.pdf

import android.net.Uri
import com.lexpira.core.common.AppResult
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.StylusSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(androidx.pdf.ExperimentalPdfApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExportGuardrailTest {

    private fun stroke(id: String = "s1"): InkStroke {
        val samples = listOf(
            StylusSample(10f, 20f, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(30f, 40f, 0.8f, null, null, 12L, StylusSample.SampleToolType.STYLUS),
            StylusSample(50f, 25f, null, null, null, 24L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc",
            documentRevision = 0,
            pageIndex = 2,
            brushPresetId = "builtin_ballpoint",
            style = InkStrokeStyle(0xFF112233.toInt(), 2.5f, 1f, 0.3f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 1L,
            updatedAt = 2L,
        )
    }

    @Test
    fun `path object keeps stroke geometry, color and width`() {
        val path = stroke().toPathPdfObject()
        assertEquals(0xFF112233.toInt(), path.brushColor)
        assertEquals(2.5f, path.brushWidth, 0.001f)
        assertEquals(3, path.inputs.size)
        assertEquals(androidx.pdf.annotation.content.PathPdfObject.PathInput.MOVE_TO, path.inputs[0].command)
        assertEquals(androidx.pdf.annotation.content.PathPdfObject.PathInput.LINE_TO, path.inputs[1].command)
        assertEquals(10f, path.inputs[0].x, 0.001f)
        assertEquals(40f, path.inputs[1].y, 0.001f)
        assertEquals(50f, path.inputs[2].x, 0.001f)
    }

    @Test
    fun `export refuses to overwrite the source document`() = runBlocking {
        val service = AnnotationExportService(RuntimeEnvironment.getApplication())
        val uri = Uri.parse("content://documents/1")
        val result = service.export(
            sourceUri = uri,
            strokesByPage = mapOf(0 to listOf(stroke())),
            outputUri = uri,
            mode = AnnotationExportService.Mode.VECTOR_PATHS,
        )
        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `export refuses empty annotation sets`() = runBlocking {
        val service = AnnotationExportService(RuntimeEnvironment.getApplication())
        val result = service.export(
            sourceUri = Uri.parse("content://documents/1"),
            strokesByPage = emptyMap(),
            outputUri = Uri.parse("content://documents/2"),
            mode = AnnotationExportService.Mode.VECTOR_PATHS,
        )
        assertTrue(result is AppResult.Err)
    }
}