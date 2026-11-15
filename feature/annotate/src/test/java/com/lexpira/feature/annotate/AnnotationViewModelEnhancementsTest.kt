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
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkSelectionController
import com.lexpira.core.ink.InkStroke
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
class AnnotationViewModelEnhancementsTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakePresetInkRepository : InkRepository {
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
        override fun observeLibrary(sort: com.lexpira.core.common.preferences.LibrarySort) = flowOf(emptyList<LibraryDocument>())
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

    private fun createVm(repo: InkRepository): AnnotationViewModel = AnnotationViewModel(
        savedStateHandle = SavedStateHandle(mapOf("documentId" to "doc-1")),
        inkRepository = repo,
        documentRepository = StubDocRepo(),
        selectionController = InkSelectionController(),
        exportService = AnnotationExportService(RuntimeEnvironment.getApplication()),
        timeProvider = object : TimeProvider {
            override fun nowMillis(): Long = 1000L
        },
    )

    @Test
    fun `per-tool settings are remembered independently across tool switches`() = runTest {
        val repo = FakePresetInkRepository()
        val vm = createVm(repo)
        advanceUntilIdle()

        vm.selectBuiltInTool(BuiltInBrushPresets.GEL.presetId)
        vm.setColor(0xFFDC2626.toInt())
        vm.setThickness(4.2f)
        vm.setOpacity(0.85f)
        vm.setPressureSensitivity(0.9f)

        vm.selectBuiltInTool(BuiltInBrushPresets.HIGHLIGHTER.presetId)
        assertEquals(BuiltInBrushPresets.HIGHLIGHTER.colorArgb, vm.uiState.value.brushSpec.colorArgb)
        assertEquals(BuiltInBrushPresets.HIGHLIGHTER.thickness, vm.uiState.value.brushSpec.thickness, 0.01f)

        vm.selectBuiltInTool(BuiltInBrushPresets.GEL.presetId)
        assertEquals(0xFFDC2626.toInt(), vm.uiState.value.brushSpec.colorArgb)
        assertEquals(4.2f, vm.uiState.value.brushSpec.thickness, 0.01f)
        assertEquals(0.85f, vm.uiState.value.brushSpec.opacity, 0.01f)
        assertEquals(0.9f, vm.uiState.value.brushSpec.pressureSensitivity, 0.01f)
    }

    @Test
    fun `pinCurrentBrushAsFavorite persists to repository and delete removes it`() = runTest {
        val repo = FakePresetInkRepository()
        val vm = createVm(repo)
        advanceUntilIdle()

        vm.selectBuiltInTool(BuiltInBrushPresets.PENCIL.presetId)
        vm.setThickness(3.5f)
        vm.setTiltSensitivity(0.8f)
        vm.pinCurrentBrushAsFavorite("Sketch 2B")
        advanceUntilIdle()

        val saved = vm.uiState.value.favoritePresets
        assertEquals(1, saved.size)
        assertEquals("Sketch 2B", saved.single().name)
        assertEquals(3.5f, saved.single().thickness, 0.01f)
        assertEquals(0.8f, saved.single().tiltSensitivity, 0.01f)

        vm.deleteFavoritePreset(saved.single().presetId)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.favoritePresets.isEmpty())
    }
}
