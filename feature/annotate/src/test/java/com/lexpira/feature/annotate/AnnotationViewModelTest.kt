package com.lexpira.feature.annotate

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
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
import com.lexpira.core.ink.StylusSample
import com.lexpira.core.pdf.AnnotationExportService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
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
import org.junit.Assert.assertFalse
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
class AnnotationViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeInkRepository : InkRepository {
        val flow = MutableSharedFlow<List<InkStroke>>(replay = 1)
        val operations = mutableListOf<String>()
        var saveDelayMs: Long = 0L

        override fun strokesForDocument(documentId: String): Flow<List<InkStroke>> = flow

        override suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke> = emptyList()

        override suspend fun saveStrokes(strokes: List<InkStroke>) {
            if (saveDelayMs > 0L) delay(saveDelayMs)
            operations += "save:${strokes.joinToString(",") { it.id }}"
        }

        override suspend fun deleteStrokes(documentId: String, strokeIds: List<String>) {
            operations += "delete:${strokeIds.joinToString(",")}"
        }

        override suspend fun strokeCount(documentId: String): Int = 0
        override fun brushPresets(): Flow<List<BrushSpec>> = flowOf(emptyList())
        override suspend fun saveBrushPreset(preset: BrushSpec) = Unit
        override suspend fun deleteBrushPreset(presetId: String) = Unit
    }

    private class StubDocumentRepository : DocumentRepository {
        override fun observeLibrary(sort: com.lexpira.core.common.preferences.LibrarySort) =
            flowOf(emptyList<LibraryDocument>())

        override fun search(query: String) = flowOf(emptyList<LibraryDocument>())
        override fun observe(id: DocumentId) = flowOf<LibraryDocument?>(null)
        override suspend fun get(id: DocumentId): AppResult<LibraryDocument> =
            AppResult.Err(AppError.NotFound("unused"))

        override suspend fun importFromUri(uri: Uri, copyToStorage: Boolean): AppResult<LibraryDocument> =
            AppResult.Err(AppError.NotFound("unused"))

        override suspend fun resolveSource(id: DocumentId): AppResult<DocumentSource> =
            AppResult.Err(AppError.NotFound("unused"))

        override suspend fun markOpened(id: DocumentId, timestampMillis: Long) = Unit
        override suspend fun saveReadingPosition(id: DocumentId, position: ReadingPosition) = Unit
        override suspend fun readingPosition(id: DocumentId): ReadingPosition? = null
        override suspend fun setAppearanceOverride(id: DocumentId, appearanceId: String?) = Unit
        override suspend fun delete(id: DocumentId): AppResult<Unit> = AppResult.Ok(Unit)
    }

    private fun makeStroke(id: String, pageIndex: Int = 1): InkStroke {
        val samples = listOf(
            StylusSample(20f, 30f, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(60f, 70f, 0.7f, null, null, 16L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc-42",
            documentRevision = 0,
            pageIndex = pageIndex,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(0xFF000000.toInt(), 3f, 1f, 0.3f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 100L,
            updatedAt = 100L,
        )
    }

    private fun createViewModel(repo: InkRepository, now: () -> Long = { 200L }): AnnotationViewModel =
        AnnotationViewModel(
            savedStateHandle = SavedStateHandle(mapOf("documentId" to "doc-42")),
            inkRepository = repo,
            documentRepository = StubDocumentRepository(),
            selectionController = InkSelectionController(),
            exportService = AnnotationExportService(RuntimeEnvironment.getApplication()),
            timeProvider = object : TimeProvider {
                override fun nowMillis(): Long = now()
            },
        )

    @Test
    fun `undo does not resurrect stroke from stale Room emissions and serializes save before delete`() = runTest {
        val repo = FakeInkRepository().apply { saveDelayMs = 50L }
        val vm = createViewModel(repo)
        repo.flow.emit(emptyList())
        advanceUntilIdle()

        val s1 = makeStroke("s1", pageIndex = 3)
        vm.onStrokeCommitted(s1)
        assertEquals(listOf("s1"), vm.uiState.value.strokes.map { it.id })
        assertTrue(vm.uiState.value.canUndo)

        // User immediately hits undo before save finishes, and Room also emits stale [s1].
        vm.undo()
        assertTrue(vm.uiState.value.strokes.isEmpty())
        assertFalse(vm.uiState.value.canUndo)
        assertTrue(vm.uiState.value.canRedo)

        repo.flow.emit(listOf(s1))
        advanceUntilIdle()

        // Undone stroke must stay gone and DB writes must execute save -> delete in order.
        assertTrue(vm.uiState.value.strokes.isEmpty())
        assertTrue(vm.uiState.value.canRedo)
        assertEquals(listOf("save:s1", "delete:s1"), repo.operations)

        // Redo brings it back.
        vm.redo()
        advanceUntilIdle()
        assertEquals(listOf("s1"), vm.uiState.value.strokes.map { it.id })
        assertEquals(listOf("save:s1", "delete:s1", "save:s1"), repo.operations)
    }

    @Test
    fun `erasing persisted stroke removes it from selection and undo restores it cleanly`() = runTest {
        val repo = FakeInkRepository()
        val persisted = makeStroke("persisted-1", pageIndex = 1)
        val vm = createViewModel(repo)
        repo.flow.emit(listOf(persisted))
        advanceUntilIdle()

        assertEquals(listOf("persisted-1"), vm.uiState.value.strokes.map { it.id })
        vm.onLassoSelection(emptyList(), listOf("persisted-1"))
        assertEquals(setOf("persisted-1"), vm.uiState.value.selection)

        vm.onStrokesEraseRequested(listOf("persisted-1"))
        repo.flow.emit(listOf(persisted)) // stale snapshot
        advanceUntilIdle()

        assertTrue(vm.uiState.value.strokes.isEmpty())
        assertTrue(vm.uiState.value.selection.isEmpty())
        assertTrue(vm.uiState.value.canUndo)

        vm.undo()
        advanceUntilIdle()
        assertEquals(listOf("persisted-1"), vm.uiState.value.strokes.map { it.id })
    }

    @Test
    fun `moving selected stroke emits new UiState revision even when stroke id is unchanged`() = runTest {
        val repo = FakeInkRepository()
        val vm = createViewModel(repo)
        repo.flow.emit(emptyList())
        advanceUntilIdle()

        val s1 = makeStroke("s1", pageIndex = 0)
        vm.onStrokeCommitted(s1)
        vm.onLassoSelection(emptyList(), listOf("s1"))
        val revBefore = vm.uiState.value.revision

        vm.moveSelection(dx = 15f, dy = -10f)
        val stateAfter = vm.uiState.value
        assertTrue(stateAfter.revision > revBefore)
        assertEquals(35f, stateAfter.strokes.single().samples.first().x, 0.001f)
        assertEquals(20f, stateAfter.strokes.single().samples.first().y, 0.001f)

        vm.undo()
        assertEquals(20f, vm.uiState.value.strokes.single().samples.first().x, 0.001f)
    }

    @Test
    fun `onStrokesCommitted commits cohort atomically in one publish and save while keeping per-stroke undo`() = runTest {
        val repo = FakeInkRepository()
        val vm = createViewModel(repo)
        repo.flow.emit(emptyList())
        advanceUntilIdle()

        val s1 = makeStroke("s1", pageIndex = 0)
        val s2 = makeStroke("s2", pageIndex = 0)
        val revBefore = vm.uiState.value.revision

        vm.onStrokesCommitted(listOf(s1, s2))
        advanceUntilIdle()

        assertEquals(revBefore + 1L, vm.uiState.value.revision)
        assertEquals(listOf("s1", "s2"), vm.uiState.value.strokes.map { it.id })
        assertEquals(listOf("save:s1,s2"), repo.operations)

        // Each stroke in the cohort remains individually undoable.
        vm.undo()
        advanceUntilIdle()
        assertEquals(listOf("s1"), vm.uiState.value.strokes.map { it.id })
        vm.undo()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.strokes.isEmpty())
    }
}
