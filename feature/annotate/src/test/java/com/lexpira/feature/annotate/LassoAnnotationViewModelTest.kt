package com.lexpira.feature.annotate

import android.graphics.Color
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
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkPageRect
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkSelectionController
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.ink.LassoRegion
import com.lexpira.core.ink.StylusSample
import com.lexpira.core.pdf.AnnotationExportService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LassoAnnotationViewModelTest {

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
        val flow = MutableSharedFlow<List<InkStroke>>(replay = 1)
        override fun strokesForDocument(documentId: String): Flow<List<InkStroke>> = flow
        override suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke> = emptyList()
        override suspend fun saveStrokes(strokes: List<InkStroke>) = Unit
        override suspend fun deleteStrokes(documentId: String, strokeIds: List<String>) = Unit
        override suspend fun strokeCount(documentId: String): Int = 0
        override fun brushPresets(): Flow<List<BrushSpec>> = flowOf(emptyList())
        override suspend fun saveBrushPreset(preset: BrushSpec) = Unit
        override suspend fun deleteBrushPreset(presetId: String) = Unit
    }

    private class StubDocRepo : DocumentRepository {
        override fun observeLibrary(sort: LibrarySort) = flowOf(emptyList<LibraryDocument>())
        override fun search(query: String) = flowOf(emptyList<LibraryDocument>())
        override fun observe(id: DocumentId) = flowOf<LibraryDocument?>(null)
        override suspend fun get(id: DocumentId): AppResult<LibraryDocument> = AppResult.Err(AppError.NotFound("unused"))
        override suspend fun importFromUri(uri: android.net.Uri, copyToStorage: Boolean): AppResult<LibraryDocument> =
            AppResult.Err(AppError.NotFound("unused"))
        override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> =
            AppResult.Err(AppError.NotFound("unused"))
        override suspend fun markOpened(id: DocumentId, timestampMillis: Long) = Unit
        override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) = Unit
        override suspend fun readingPosition(id: DocumentId): ReadingPosition? = null
        override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) = Unit
        override suspend fun delete(id: DocumentId): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private fun createVm(repo: MemoryInkRepo, now: () -> Long = { 500L }) = AnnotationViewModel(
        savedStateHandle = SavedStateHandle(mapOf("documentId" to "doc-lasso")),
        inkRepository = repo,
        documentRepository = StubDocRepo(),
        selectionController = InkSelectionController(),
        exportService = AnnotationExportService(RuntimeEnvironment.getApplication()),
        timeProvider = object : TimeProvider {
            override fun nowMillis(): Long = now()
        },
    )

    private fun stroke(
        id: String,
        presetId: String,
        style: InkStrokeStyle,
    ): InkStroke {
        val samples = listOf(
            StylusSample(10f, 10f, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(40f, 40f, 0.5f, null, null, 12L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc-lasso",
            documentRevision = 0,
            pageIndex = 0,
            brushPresetId = presetId,
            style = style,
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 100L,
            updatedAt = 100L,
        )
    }

    @Test
    fun `area selection without strokes persists in LASSO mode and clears on clear or mode switch`() = runTest {
        val repo = MemoryInkRepo()
        val vm = createVm(repo)
        repo.flow.emit(emptyList())
        advanceUntilIdle()

        vm.setMode(InkToolStateMachine.InkMode.LASSO)
        val region = LassoRegion.fromPoints(
            pageIndex = 2,
            points = listOf(InkPagePoint(10f, 10f), InkPagePoint(90f, 10f), InkPagePoint(90f, 60f)),
        )!!
        vm.onLassoCompleted(region, emptyList())

        assertEquals(region, vm.uiState.value.lassoRegion)
        assertTrue(vm.uiState.value.selection.isEmpty())

        vm.clearSelection()
        assertNull(vm.uiState.value.lassoRegion)

        vm.onLassoCompleted(region, emptyList())
        assertNotNull(vm.uiState.value.lassoRegion)
        vm.setMode(InkToolStateMachine.InkMode.WRITE)
        assertNull(vm.uiState.value.lassoRegion)
    }

    @Test
    fun `mixed ballpoint and highlighter recolor preserves individual thickness opacity and pressure`() = runTest {
        val repo = MemoryInkRepo()
        val vm = createVm(repo)
        val pen = stroke(
            id = "pen-1",
            presetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(colorArgb = Color.BLACK, baseThickness = 2.5f, opacity = 1f, pressureSensitivity = 0.25f),
        )
        val hl = stroke(
            id = "hl-1",
            presetId = BuiltInBrushPresets.HIGHLIGHTER.presetId,
            style = InkStrokeStyle(colorArgb = Color.YELLOW, baseThickness = 18f, opacity = 0.35f, pressureSensitivity = 0f),
        )
        repo.flow.emit(listOf(pen, hl))
        advanceUntilIdle()

        vm.setMode(InkToolStateMachine.InkMode.LASSO)
        vm.onLassoCompleted(null, listOf(pen.id, hl.id))
        vm.changeSelectionStyle(colorArgb = Color.RED)
        advanceUntilIdle()

        val updatedPen = vm.uiState.value.strokes.first { it.id == "pen-1" }
        val updatedHl = vm.uiState.value.strokes.first { it.id == "hl-1" }
        assertEquals(Color.RED, updatedPen.style.colorArgb)
        assertEquals(2.5f, updatedPen.style.baseThickness, 0.001f)
        assertEquals(1f, updatedPen.style.opacity, 0.001f)
        assertEquals(0.25f, updatedPen.style.pressureSensitivity, 0.001f)

        assertEquals(Color.RED, updatedHl.style.colorArgb)
        assertEquals(18f, updatedHl.style.baseThickness, 0.001f)
        assertEquals(0.35f, updatedHl.style.opacity, 0.001f)
        assertEquals(0f, updatedHl.style.pressureSensitivity, 0.001f)

        vm.undo()
        advanceUntilIdle()
        assertEquals(Color.BLACK, vm.uiState.value.strokes.first { it.id == "pen-1" }.style.colorArgb)
        assertEquals(Color.YELLOW, vm.uiState.value.strokes.first { it.id == "hl-1" }.style.colorArgb)
    }

    @Test
    fun `duplicateSelection selects duplicated strokes and translates lassoRegion`() = runTest {
        val repo = MemoryInkRepo()
        val vm = createVm(repo)
        val pen = stroke(
            id = "pen-1",
            presetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(colorArgb = Color.BLACK, baseThickness = 3f, opacity = 1f, pressureSensitivity = 0.25f),
        )
        repo.flow.emit(listOf(pen))
        advanceUntilIdle()

        val region = LassoRegion.fromPoints(
            pageIndex = 0,
            points = listOf(InkPagePoint(0f, 0f), InkPagePoint(50f, 0f), InkPagePoint(50f, 50f)),
        )!!
        vm.setMode(InkToolStateMachine.InkMode.LASSO)
        vm.onLassoCompleted(region, listOf(pen.id))
        vm.duplicateSelection()
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.strokes.size)
        assertEquals(1, vm.uiState.value.selection.size)
        assertTrue(pen.id !in vm.uiState.value.selection)
        assertEquals(12f, vm.uiState.value.lassoRegion!!.bounds.left, 0.01f)
        assertEquals(12f, vm.uiState.value.lassoRegion!!.bounds.top, 0.01f)
    }
}
