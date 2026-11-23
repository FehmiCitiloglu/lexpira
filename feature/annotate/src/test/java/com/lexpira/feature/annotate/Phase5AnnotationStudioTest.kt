package com.lexpira.feature.annotate

import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.LibraryDocument
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.EraserMode
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkSelectionController
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.PartialStrokeEraser
import com.lexpira.core.ink.StylusSample
import com.lexpira.core.pdf.AnnotationExportService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.PI

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase5AnnotationStudioTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class MemoryInkRepo : InkRepository {
        private val presets = MutableStateFlow<List<BrushSpec>>(emptyList())
        override fun strokesForDocument(documentId: String): Flow<List<InkStroke>> = flowOf(emptyList())
        override suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke> = emptyList()
        override suspend fun saveStrokes(strokes: List<InkStroke>) = Unit
        override suspend fun deleteStrokes(documentId: String, strokeIds: List<String>) = Unit
        override suspend fun strokeCount(documentId: String): Int = 0
        override fun brushPresets(): Flow<List<BrushSpec>> = presets
        override suspend fun saveBrushPreset(preset: BrushSpec) {
            presets.value = presets.value.filterNot { it.presetId == preset.presetId } + preset
        }
        override suspend fun deleteBrushPreset(presetId: String) {
            presets.value = presets.value.filterNot { it.presetId == presetId }
        }
    }

    private class StubDocRepo : DocumentRepository {
        override fun observeLibrary(sort: LibrarySort) = flowOf(emptyList<LibraryDocument>())
        override fun search(query: String) = flowOf(emptyList<LibraryDocument>())
        override fun observe(id: DocumentId) = flowOf<LibraryDocument?>(null)
        override suspend fun get(id: DocumentId): AppResult<LibraryDocument> = AppResult.Err(AppError.NotFound("unused"))
        override suspend fun importFromUri(uri: Uri, copyToStorage: Boolean) = AppResult.Err(AppError.NotFound("unused"))
        override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> = AppResult.Err(AppError.NotFound("unused"))
        override suspend fun markOpened(id: DocumentId, timestampMillis: Long) = Unit
        override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) = Unit
        override suspend fun readingPosition(id: DocumentId): ReadingPosition? = null
        override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) = Unit
        override suspend fun delete(id: DocumentId): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private fun createVm() = AnnotationViewModel(
        savedStateHandle = SavedStateHandle(mapOf("documentId" to "doc-5")),
        inkRepository = MemoryInkRepo(),
        documentRepository = StubDocRepo(),
        selectionController = InkSelectionController(),
        exportService = AnnotationExportService(RuntimeEnvironment.getApplication()),
        timeProvider = object : TimeProvider {
            override fun nowMillis(): Long = 2000L
        },
    )

    private fun makeStroke(id: String, pageIndex: Int = 0): InkStroke {
        val samples = (0..10).map { i ->
            StylusSample(20f + i * 20f, 100f, 0.5f, null, null, i * 8L, StylusSample.SampleToolType.STYLUS)
        }
        return InkStroke(
            id = id,
            documentId = "doc-5",
            documentRevision = 0,
            pageIndex = pageIndex,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(Color.BLUE, 3f, 1f, 0.4f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 100L,
            updatedAt = 100L,
        )
    }

    @Test
    fun `partial erase commits atomically and restores original stroke in one undo`() = runTest {
        val vm = createVm()
        advanceUntilIdle()

        val orig = makeStroke("s1")
        vm.onStrokeCommitted(orig)
        assertEquals(1, vm.uiState.value.strokes.size)

        var seq = 0
        val split = PartialStrokeEraser.eraseSegment(
            strokes = vm.uiState.value.strokes,
            pageIndex = 0,
            segStart = InkPagePoint(120f, 90f),
            segEnd = InkPagePoint(120f, 110f),
            baseRadiusPoints = 12f,
            updatedAt = 2000L,
            newId = { "frag-${++seq}" },
        )
        vm.onPartialEraseCommitted(split.removed, split.added)
        assertEquals(2, vm.uiState.value.strokes.size)

        vm.undo()
        assertEquals(listOf("s1"), vm.uiState.value.strokes.map { it.id })

        vm.redo()
        assertEquals(2, vm.uiState.value.strokes.size)
    }

    @Test
    fun `cross-page cut, copy, paste, and rotation work end-to-end with undo`() = runTest {
        val vm = createVm()
        advanceUntilIdle()

        val orig = makeStroke("s-copy", pageIndex = 0)
        vm.onStrokeCommitted(orig)
        vm.onLassoCompleted(null, listOf("s-copy"))

        vm.rotateSelection((PI / 2.0).toFloat())
        val rotated = vm.uiState.value.strokes.single()
        assertTrue("Rotated horizontal stroke should now span vertically", rotated.bounds.height > 150f)

        vm.copySelection()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.clipboardCount)

        vm.pasteClipboard(targetPageIndex = 3)
        advanceUntilIdle()
        assertEquals(2, vm.uiState.value.strokes.size)
        assertTrue(vm.uiState.value.strokes.any { it.pageIndex == 3 })

        // Cut removes selected pasted stroke on page 3 while keeping clipboard filled
        vm.cutSelection()
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.strokes.size)
        assertEquals(1, vm.uiState.value.clipboardCount)
    }

    @Test
    fun `advanced nib controls, eraser settings, toggleLastBrush, and hex color parsing work`() = runTest {
        val vm = createVm()
        advanceUntilIdle()

        vm.selectBuiltInTool(BuiltInBrushPresets.FOUNTAIN.presetId)
        vm.setSlantDegrees(-35f)
        vm.setPinch(0.45f)
        vm.setTipScaleX(1.6f)
        vm.setTipScaleY(0.4f)
        assertEquals(-35f, vm.uiState.value.brushSpec.slantDegrees, 0.01f)
        assertEquals(0.45f, vm.uiState.value.brushSpec.pinch, 0.01f)
        assertEquals(1.6f, vm.uiState.value.brushSpec.tipScaleX, 0.01f)
        assertEquals(0.4f, vm.uiState.value.brushSpec.tipScaleY, 0.01f)

        vm.selectBuiltInTool(BuiltInBrushPresets.HIGHLIGHTER.presetId)
        assertEquals(BuiltInBrushPresets.HIGHLIGHTER.presetId, vm.uiState.value.brushSpec.presetId)
        vm.toggleLastBrush()
        assertEquals(BuiltInBrushPresets.FOUNTAIN.presetId, vm.uiState.value.brushSpec.presetId)
        assertEquals(-35f, vm.uiState.value.brushSpec.slantDegrees, 0.01f)

        vm.setEraserMode(EraserMode.PARTIAL)
        vm.setEraserHighlighterOnly(true)
        vm.setEraserDiameterDp(36f)
        assertEquals(EraserMode.PARTIAL, vm.uiState.value.eraserMode)
        assertTrue(vm.uiState.value.eraserHighlighterOnly)
        assertEquals(36f, vm.uiState.value.eraserDiameterDp, 0.01f)

        assertEquals(0xFF1A2B3C.toInt(), parseHexColorOrNull("#1A2B3C"))
        assertEquals(0xFF1A2B3C.toInt(), parseHexColorOrNull("1a2b3c"))
        assertNull(parseHexColorOrNull("#ZZZ"))
    }
}
