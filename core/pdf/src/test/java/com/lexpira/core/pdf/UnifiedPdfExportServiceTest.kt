package com.lexpira.core.pdf

import android.net.Uri
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginPreset
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.StylusSample
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnifiedPdfExportServiceTest {

    private fun sampleStroke(id: String, pageIndex: Int): InkStroke {
        val samples = listOf(
            StylusSample(20f, 30f, 0.6f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(90f, 45f, 0.7f, null, null, 12L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc-1",
            documentRevision = 0,
            pageIndex = pageIndex,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(0xFF1B3A6B.toInt(), 2.5f, 1f, 0.4f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 1L,
            updatedAt = 1L,
        )
    }

    private fun sampleMark(id: String, pageIndex: Int, type: TextMarkPdfExportService.TextMarkType) =
        TextMarkPdfExportService.TextMark(
            annotationId = id,
            pageIndex = pageIndex,
            type = type,
            colorArgb = 0xFFFFE066,
            quads = listOf(TextMarkPdfExportService.MarkQuad(10f, 100f, 200f, 116f)),
        )

    private class FakeUnifiedExportBackend(
        private val totalPages: Int = 5,
        private val requiredPassword: String? = null,
    ) : UnifiedPdfExportBackend {
        var invocationCount: Int = 0
        var lastOptions: UnifiedExportOptions? = null

        override suspend fun export(
            sourceUri: Uri,
            outputUri: Uri,
            strokesByPage: Map<Int, List<InkStroke>>,
            textMarks: List<TextMarkPdfExportService.TextMark>,
            options: UnifiedExportOptions,
        ): AppResult<UnifiedExportReport> {
            invocationCount++
            lastOptions = options
            if (requiredPassword != null && options.password != requiredPassword) {
                return AppResult.Err(AppError.DocumentProtected("Source document is password protected"))
            }
            val selectedPages = when (val r = UnifiedPdfExportService.resolvePages(options.pageRange, totalPages)) {
                is AppResult.Ok -> r.value
                is AppResult.Err -> return r
            }
            val selectedSet = selectedPages.toSet()
            val strokeCount = if (options.inkMode == UnifiedInkExportMode.NONE) {
                0
            } else {
                selectedPages.sumOf { strokesByPage[it].orEmpty().size }
            }
            val (marks, skipped) = UnifiedPdfExportService.filterApplicableMarks(
                textMarks = textMarks,
                selectedPages = selectedSet,
                includeHighlights = options.includeTextHighlights,
                includeApproximations = options.includeTextMarkApproximations,
            )
            val expanded = options.includeExtendedMargin && options.extendedMarginConfig.isEnabled
            val renderedCanvas = expanded || selectedPages.size < totalPages
            return AppResult.Ok(
                UnifiedExportReport(
                    inkMode = options.inkMode,
                    exportedStrokeCount = strokeCount,
                    exportedTextMarkCount = marks.size,
                    skippedTextMarkCount = skipped,
                    exportedPageCount = selectedPages.size,
                    totalSourcePageCount = totalPages,
                    extendedMarginApplied = expanded,
                    renderedWithExpandedCanvas = renderedCanvas,
                    outputUri = outputUri,
                ),
            )
        }
    }

    @Test
    fun `refuses to overwrite source document for identical content or canonical file Uris`() = runBlocking {
        val backend = FakeUnifiedExportBackend()
        val service = UnifiedPdfExportService(RuntimeEnvironment.getApplication(), backend)

        val contentUri = Uri.parse("content://com.lexpira/docs/paper.pdf")
        val sameContent = service.export(
            sourceUri = contentUri,
            outputUri = contentUri,
            strokesByPage = mapOf(0 to listOf(sampleStroke("s1", 0))),
            textMarks = emptyList(),
        )
        assertTrue(sameContent is AppResult.Err)
        assertEquals(0, backend.invocationCount)

        val tempDir = File(RuntimeEnvironment.getApplication().cacheDir, "export-guard-test").apply { mkdirs() }
        val file = File(tempDir, "source.pdf")
        val srcFileUri = Uri.fromFile(file)
        val dotSlashUri = Uri.parse("file://${tempDir.absolutePath}/./source.pdf")
        val sameCanonical = service.export(
            sourceUri = srcFileUri,
            outputUri = dotSlashUri,
            strokesByPage = mapOf(0 to listOf(sampleStroke("s1", 0))),
            textMarks = emptyList(),
        )
        assertTrue(sameCanonical is AppResult.Err)
        assertEquals(0, backend.invocationCount)
    }

    @Test
    fun `refuses empty export intent when all options are off`() = runBlocking {
        val backend = FakeUnifiedExportBackend()
        val service = UnifiedPdfExportService(RuntimeEnvironment.getApplication(), backend)

        val res = service.export(
            sourceUri = Uri.parse("content://docs/1"),
            outputUri = Uri.parse("content://docs/2"),
            strokesByPage = emptyMap(),
            textMarks = emptyList(),
            options = UnifiedExportOptions(
                inkMode = UnifiedInkExportMode.NONE,
                includeTextHighlights = false,
                includeTextMarkApproximations = false,
                includeExtendedMargin = false,
                pageRange = ExportPageRange.All,
            ),
        )
        assertTrue(res is AppResult.Err)
        assertEquals(0, backend.invocationCount)
    }

    @Test
    fun `password protected source fails without valid password and succeeds when password supplied`() = runBlocking {
        val backend = FakeUnifiedExportBackend(totalPages = 3, requiredPassword = "secret-password")
        val service = UnifiedPdfExportService(RuntimeEnvironment.getApplication(), backend)
        val strokes = mapOf(0 to listOf(sampleStroke("s1", 0)))

        val missingPw = service.export(
            sourceUri = Uri.parse("content://docs/protected"),
            outputUri = Uri.parse("content://docs/out-1"),
            strokesByPage = strokes,
            textMarks = emptyList(),
            options = UnifiedExportOptions(password = null),
        )
        assertTrue(missingPw is AppResult.Err)
        assertTrue((missingPw as AppResult.Err).error is AppError.DocumentProtected)

        val validPw = service.export(
            sourceUri = Uri.parse("content://docs/protected"),
            outputUri = Uri.parse("content://docs/out-2"),
            strokesByPage = strokes,
            textMarks = listOf(sampleMark("m1", 0, TextMarkPdfExportService.TextMarkType.HIGHLIGHT)),
            options = UnifiedExportOptions(
                inkMode = UnifiedInkExportMode.VECTOR_PATHS,
                includeTextHighlights = true,
                password = "secret-password",
            ),
        )
        assertTrue(validPw is AppResult.Ok)
        val report = (validPw as AppResult.Ok).value
        assertEquals(UnifiedInkExportMode.VECTOR_PATHS, report.inkMode)
        assertEquals(1, report.exportedStrokeCount)
        assertEquals(1, report.exportedTextMarkCount)
        assertFalse(report.renderedWithExpandedCanvas)
    }

    @Test
    fun `filters highlights, approximations, extended margin, and custom page ranges accurately`() = runBlocking {
        val backend = FakeUnifiedExportBackend(totalPages = 6)
        val service = UnifiedPdfExportService(RuntimeEnvironment.getApplication(), backend)

        val strokes = mapOf(
            0 to listOf(sampleStroke("s0", 0)),
            2 to listOf(sampleStroke("s2a", 2), sampleStroke("s2b", 2)),
            5 to listOf(sampleStroke("s5", 5)),
        )
        val marks = listOf(
            sampleMark("h0", 0, TextMarkPdfExportService.TextMarkType.HIGHLIGHT),
            sampleMark("u2", 2, TextMarkPdfExportService.TextMarkType.UNDERLINE),
            sampleMark("st2", 2, TextMarkPdfExportService.TextMarkType.STRIKETHROUGH),
            sampleMark("h5", 5, TextMarkPdfExportService.TextMarkType.HIGHLIGHT),
        )

        val pages = (ExportPageRangeParser.parse("1, 3", 6) as AppResult.Ok).value
        assertEquals(listOf(0, 2), pages)

        val res = service.export(
            sourceUri = Uri.parse("content://docs/paper"),
            outputUri = Uri.parse("content://docs/export"),
            strokesByPage = strokes,
            textMarks = marks,
            options = UnifiedExportOptions(
                inkMode = UnifiedInkExportMode.APPEARANCE_STAMPS,
                includeTextHighlights = true,
                includeTextMarkApproximations = false,
                includeExtendedMargin = true,
                extendedMarginConfig = ExtendedMarginPref(ExtendedMarginPreset.MEDIUM, ExtendedMarginSide.RIGHT),
                pageRange = ExportPageRange.Custom(pages),
            ),
        )

        assertTrue(res is AppResult.Ok)
        val report = (res as AppResult.Ok).value
        assertEquals(2, report.exportedPageCount)
        assertEquals(6, report.totalSourcePageCount)
        assertEquals(3, report.exportedStrokeCount) // s0 + s2a + s2b (s5 excluded by range)
        assertEquals(1, report.exportedTextMarkCount) // h0 only (u2 & st2 skipped; h5 out of range)
        assertEquals(2, report.skippedTextMarkCount)
        assertTrue(report.extendedMarginApplied)
        assertTrue(report.renderedWithExpandedCanvas)
    }

    @Test
    fun `ExportPageRangeParser validates syntax, ordering, deduplication, and bounds`() {
        val all = ExportPageRangeParser.parse("   ", pageCount = 4)
        assertEquals(listOf(0, 1, 2, 3), (all as AppResult.Ok).value)

        val complex = ExportPageRangeParser.parse("5, 1-3, 2, 3-4", pageCount = 6)
        assertEquals(listOf(0, 1, 2, 3, 4), (complex as AppResult.Ok).value)

        assertTrue(ExportPageRangeParser.parse("0-2", pageCount = 5) is AppResult.Err)
        assertTrue(ExportPageRangeParser.parse("4-2", pageCount = 5) is AppResult.Err)
        assertTrue(ExportPageRangeParser.parse("1-8", pageCount = 5) is AppResult.Err)
        assertTrue(ExportPageRangeParser.parse("abc", pageCount = 5) is AppResult.Err)
    }
}
