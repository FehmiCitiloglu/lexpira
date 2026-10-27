package com.lexpira.feature.annotate

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.ink.BuiltInBrushPresets
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.InkCommand
import com.lexpira.core.ink.InkHistoryManager
import com.lexpira.core.ink.InkPagePoint
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkSelectionController
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.ink.InkStrokeStore
import com.lexpira.core.ink.InkStrokeStyle
import com.lexpira.core.ink.InkToolStateMachine
import com.lexpira.core.ink.InMemoryInkStrokeStore
import com.lexpira.core.pdf.AnnotationExportService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Annotation session for one document: tool/brush state, stroke store + command
 * history (undo/redo), lasso selection operations and export. Persistence is
 * synchronized per affected stroke after each command — batched, never per event.
 */
@HiltViewModel
class AnnotationViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val inkRepository: InkRepository,
    private val documentRepository: DocumentRepository,
    private val selectionController: InkSelectionController,
    private val exportService: AnnotationExportService,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    val documentId: String = checkNotNull(savedStateHandle["documentId"]) {
        "AnnotationViewModel requires a documentId nav argument"
    }

    data class UiState(
        val mode: InkToolStateMachine.InkMode = InkToolStateMachine.InkMode.READ,
        val brushSpec: BrushSpec = BuiltInBrushPresets.BALLPOINT,
        val strokes: List<InkStroke> = emptyList(),
        val selection: Set<String> = emptySet(),
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val exportState: ExportState = ExportState.Idle,
        val message: String? = null,
    )

    sealed interface ExportState {
        data object Idle : ExportState
        data object Running : ExportState
        data class Done(val strokeCount: Int, val mode: String, val uri: Uri) : ExportState
        data class Failed(val message: String) : ExportState
    }

    private val store: InkStrokeStore = InMemoryInkStrokeStore()
    private val history = InkHistoryManager()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            inkRepository.strokesForDocument(documentId).collect { strokes ->
                // Backfill the in-memory store with persisted strokes (session start).
                if (_uiState.value.strokes.isEmpty() && strokes.isNotEmpty()) {
                    strokes.forEach { store.add(it) }
                }
                publish()
            }
        }
    }

    // ---- tools -----------------------------------------------------------------

    fun setMode(mode: InkToolStateMachine.InkMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun setBrush(spec: BrushSpec) {
        _uiState.update { it.copy(brushSpec = spec) }
    }

    fun setThickness(points: Float) {
        _uiState.update { it.copy(brushSpec = it.brushSpec.copy(thickness = points.coerceIn(0.5f, 60f))) }
    }

    fun setColor(argb: Int) {
        _uiState.update { it.copy(brushSpec = it.brushSpec.copy(colorArgb = argb)) }
    }

    // ---- stroke actions --------------------------------------------------------

    fun onStrokeCommitted(stroke: InkStroke) {
        execute(InkCommand.AddStroke(stroke))
    }

    fun onStrokesEraseRequested(ids: List<String>) {
        val strokes = ids.mapNotNull { store.stroke(it) }
        if (strokes.isEmpty()) return
        execute(InkCommand.DeleteSelection(strokes))
    }

    fun onLassoSelection(lassoPoints: List<InkPagePoint>, strokeIds: List<String>) {
        _uiState.update { it.copy(selection = strokeIds.toSet()) }
    }

    fun clearSelection() = _uiState.update { it.copy(selection = emptySet()) }

    fun moveSelection(dx: Float, dy: Float) {
        val selection = selectedStrokes()
        selectionController.moveCommand(selection, dx, dy, timeProvider.nowMillis())?.let { execute(it) }
    }

    fun resizeSelection(scale: Float) {
        val selection = selectedStrokes()
        if (selection.isEmpty()) return
        val center = selection.flatMap { listOf(it.bounds.left, it.bounds.right) }.average().toFloat()
        val centerY = selection.flatMap { listOf(it.bounds.top, it.bounds.bottom) }.average().toFloat()
        selectionController.transformCommand(selection, scale, center, centerY, timeProvider.nowMillis())
            ?.let { execute(it) }
    }

    fun deleteSelection() {
        selectionController.deleteCommand(selectedStrokes())?.let { execute(it) }
        clearSelection()
    }

    fun duplicateSelection() {
        selectionController.duplicateCommand(
            selectedStrokes(),
            dx = 12f,
            dy = 12f,
            updatedAt = timeProvider.nowMillis(),
            newId = { java.util.UUID.randomUUID().toString() },
        )?.let { execute(it) }
    }

    fun changeSelectionStyle(colorArgb: Int? = null, thickness: Float? = null) {
        val selection = selectedStrokes()
        if (selection.isEmpty()) return
        val template = selection.first().style
        val style = InkStrokeStyle(
            colorArgb = colorArgb ?: template.colorArgb,
            baseThickness = thickness ?: template.baseThickness,
            opacity = template.opacity,
            pressureSensitivity = template.pressureSensitivity,
        )
        selectionController.styleCommand(selection, style, timeProvider.nowMillis())?.let { execute(it) }
    }

    // ---- history ---------------------------------------------------------------

    fun undo() {
        val affected = history.undo(store) ?: return
        sync(affected)
        publish()
    }

    fun redo() {
        val affected = history.redo(store) ?: return
        sync(affected)
        publish()
    }

    // ---- export ----------------------------------------------------------------

    fun export(outputUri: Uri, mode: AnnotationExportService.Mode) {
        viewModelScope.launch {
            _uiState.update { it.copy(exportState = ExportState.Running) }
            val source = when (val resolved = documentRepository.resolveSource(DocumentId(documentId))) {
                is AppResult.Ok -> resolved.value
                is AppResult.Err -> {
                    _uiState.update { it.copy(exportState = ExportState.Failed("Source document unavailable")) }
                    return@launch
                }
            }
            val sourceUri: Uri = when (source) {
                is DocumentSource.ReferencedUri -> Uri.parse(source.uri)
                is DocumentSource.LocalCopy -> Uri.parse("file://${source.absolutePath}")
            }
            val byPage = store.allStrokes().groupBy { it.pageIndex }
            when (val result = exportService.export(sourceUri, byPage, outputUri, mode)) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(
                        exportState = ExportState.Done(
                            strokeCount = result.value.strokeCount,
                            mode = result.value.mode.name,
                            uri = result.value.outputUri,
                        )
                    )
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(exportState = ExportState.Failed(result.error.toUserMessage()))
                }
            }
        }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }

    // ---- internals -------------------------------------------------------------

    private fun selectedStrokes(): List<InkStroke> =
        _uiState.value.selection.mapNotNull { store.stroke(it) }

    private fun execute(command: InkCommand) {
        val affected = history.execute(command, store)
        sync(affected)
        publish()
    }

    /** Persists only the strokes touched by the last command. */
    private fun sync(affectedIds: Set<String>) {
        viewModelScope.launch {
            val existing = affectedIds.mapNotNull { store.stroke(it) }
            if (existing.isNotEmpty()) inkRepository.saveStrokes(existing)
            val removed = affectedIds - existing.map { it.id }.toSet()
            if (removed.isNotEmpty()) inkRepository.deleteStrokes(documentId, removed.toList())
        }
    }

    private fun publish() {
        _uiState.update {
            it.copy(
                strokes = store.allStrokes(),
                canUndo = history.canUndo,
                canRedo = history.canRedo,
            )
        }
    }

    private fun com.lexpira.core.common.AppError.toUserMessage(): String = when (this) {
        is com.lexpira.core.common.AppError.Storage -> message
        is com.lexpira.core.common.AppError.PermissionRevoked -> message
        is com.lexpira.core.common.AppError.DocumentProtected -> message
        is com.lexpira.core.common.AppError.DocumentCorrupted -> message
        is com.lexpira.core.common.AppError.FeatureUnavailable -> message
        else -> "Export failed"
    }
}