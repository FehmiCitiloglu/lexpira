package com.lexpira.feature.annotate

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.DefaultEnglishPreferenceSource
import com.lexpira.core.common.preferences.UserPreferenceSource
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
import com.lexpira.core.ink.LassoRegion
import com.lexpira.core.pdf.AnnotationExportService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID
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
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {

    constructor(
        savedStateHandle: SavedStateHandle,
        inkRepository: InkRepository,
        documentRepository: DocumentRepository,
        selectionController: InkSelectionController,
        exportService: AnnotationExportService,
        timeProvider: TimeProvider,
    ) : this(
        savedStateHandle = savedStateHandle,
        inkRepository = inkRepository,
        documentRepository = documentRepository,
        selectionController = selectionController,
        exportService = exportService,
        timeProvider = timeProvider,
        preferencesSource = DefaultEnglishPreferenceSource,
    )

    val documentId: String = checkNotNull(savedStateHandle["documentId"]) {
        "AnnotationViewModel requires a documentId nav argument"
    }

    data class UiState(
        val mode: InkToolStateMachine.InkMode = InkToolStateMachine.InkMode.READ,
        val brushSpec: BrushSpec = BuiltInBrushPresets.BALLPOINT,
        val strokes: List<InkStroke> = emptyList(),
        val selection: Set<String> = emptySet(),
        val lassoRegion: LassoRegion? = null,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val exportState: ExportState = ExportState.Idle,
        val message: String? = null,
        val revision: Long = 0L,
        val toolSpecsById: Map<String, BrushSpec> = BuiltInBrushPresets.ALL.associateBy { it.presetId },
        val favoritePresets: List<BrushSpec> = emptyList(),
        val recentColors: List<Int> = emptyList(),
    )

    sealed interface ExportState {
        data object Idle : ExportState
        data object Running : ExportState
        data class Done(val strokeCount: Int, val mode: String, val uri: Uri) : ExportState
        data class Failed(val message: String) : ExportState
    }

    private val store: InkStrokeStore = InMemoryInkStrokeStore()
    private val history = InkHistoryManager()
    private val syncMutex = Mutex()
    private var hasBackfilled = false
    private val touchedIds = HashSet<String>()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            inkRepository.strokesForDocument(documentId).collect { strokes ->
                // Backfill once from initial persisted snapshot; subsequent Room emissions
                // from local saves/deletes must never resurrect undone or erased strokes.
                if (!hasBackfilled) {
                    hasBackfilled = true
                    var added = false
                    for (stroke in strokes) {
                        if (stroke.id !in touchedIds && store.stroke(stroke.id) == null) {
                            store.add(stroke)
                            added = true
                        }
                    }
                    if (added) publish()
                }
            }
        }
        viewModelScope.launch {
            inkRepository.brushPresets().collect { presets ->
                _uiState.update { it.copy(favoritePresets = presets) }
            }
        }
    }

    // ---- tools -----------------------------------------------------------------

    fun setMode(mode: InkToolStateMachine.InkMode) {
        _uiState.update { state ->
            val keepSelection = mode == InkToolStateMachine.InkMode.LASSO
            state.copy(
                mode = mode,
                selection = if (keepSelection) state.selection else emptySet(),
                lassoRegion = if (keepSelection) state.lassoRegion else null,
            )
        }
    }

    fun setBrush(spec: BrushSpec) {
        updateActiveBrush(spec)
    }

    fun selectBuiltInTool(presetId: String) {
        val target = _uiState.value.toolSpecsById[presetId]
            ?: BuiltInBrushPresets.byId(presetId)
            ?: return
        updateActiveBrush(target)
    }

    fun setThickness(points: Float) {
        val current = _uiState.value.brushSpec
        updateActiveBrush(current.copy(thickness = points.coerceIn(0.5f, 60f)))
    }

    fun setColor(argb: Int) {
        val current = _uiState.value.brushSpec
        val updatedRecent = (listOf(argb) + _uiState.value.recentColors.filter { it != argb }).take(6)
        updateActiveBrush(current.copy(colorArgb = argb), updatedRecent)
    }

    fun setOpacity(opacity: Float) {
        val current = _uiState.value.brushSpec
        updateActiveBrush(current.copy(opacity = opacity.coerceIn(0.08f, 1.0f)))
    }

    fun setPressureSensitivity(sensitivity: Float) {
        val current = _uiState.value.brushSpec
        updateActiveBrush(current.copy(pressureSensitivity = sensitivity.coerceIn(0f, 1.0f)))
    }

    fun setTiltSensitivity(sensitivity: Float) {
        val current = _uiState.value.brushSpec
        updateActiveBrush(current.copy(tiltSensitivity = sensitivity.coerceIn(0f, 1.0f)))
    }

    fun pinCurrentBrushAsFavorite(name: String? = null) {
        val spec = _uiState.value.brushSpec
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val label = name?.takeIf { it.isNotBlank() }
                ?: String.format(strings.locale, "%s %.1f", strings.brushName(spec.presetId, spec.name), spec.thickness)
            val saved = spec.copy(
                presetId = "fav_${spec.kind.name.lowercase(Locale.US)}_${UUID.randomUUID()}",
                name = label,
            )
            inkRepository.saveBrushPreset(saved)
        }
    }

    fun deleteFavoritePreset(presetId: String) {
        viewModelScope.launch {
            inkRepository.deleteBrushPreset(presetId)
        }
    }

    private fun updateActiveBrush(
        spec: BrushSpec,
        recentColorsOverride: List<Int>? = null,
    ) {
        _uiState.update { state ->
            val updatedTools = if (BuiltInBrushPresets.byId(spec.presetId) != null) {
                state.toolSpecsById + (spec.presetId to spec)
            } else {
                state.toolSpecsById
            }
            state.copy(
                brushSpec = spec,
                toolSpecsById = updatedTools,
                recentColors = recentColorsOverride ?: state.recentColors,
            )
        }
    }

    // ---- stroke actions --------------------------------------------------------

    fun onStrokeCommitted(stroke: InkStroke) {
        execute(InkCommand.AddStroke(stroke))
    }

    /**
     * Commits a finished wet-ink cohort atomically: each stroke remains individually undoable
     * on the history stack, while persistence and UI state publication run once for the cohort.
     */
    fun onStrokesCommitted(strokes: List<InkStroke>) {
        if (strokes.isEmpty()) return
        if (strokes.size == 1) {
            onStrokeCommitted(strokes[0])
            return
        }
        val allAffected = LinkedHashSet<String>(strokes.size * 2)
        for (stroke in strokes) {
            allAffected.addAll(history.execute(InkCommand.AddStroke(stroke), store))
        }
        touchedIds.addAll(allAffected)
        sync(allAffected)
        publish()
    }

    fun onStrokesEraseRequested(ids: List<String>) {
        val strokes = ids.mapNotNull { store.stroke(it) }
        if (strokes.isEmpty()) return
        execute(InkCommand.DeleteSelection(strokes))
    }

    fun onLassoSelection(lassoPoints: List<InkPagePoint>, strokeIds: List<String>) {
        onLassoCompleted(
            region = LassoRegion.fromPoints(pageIndex = 0, points = lassoPoints),
            strokeIds = strokeIds,
        )
    }

    fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
        _uiState.update {
            it.copy(
                selection = strokeIds.toSet(),
                lassoRegion = region,
            )
        }
    }

    fun clearSelection() = _uiState.update { it.copy(selection = emptySet(), lassoRegion = null) }

    fun moveSelection(dx: Float, dy: Float) {
        val selection = selectedStrokes()
        selectionController.moveCommand(selection, dx, dy, timeProvider.nowMillis())?.let { execute(it) }
        _uiState.update { state ->
            val region = state.lassoRegion?.takeIf { area ->
                selection.any { it.pageIndex == area.pageIndex }
            }?.translated(dx, dy) ?: state.lassoRegion
            state.copy(lassoRegion = region)
        }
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
        val cmd = selectionController.duplicateCommand(
            selectedStrokes(),
            dx = 12f,
            dy = 12f,
            updatedAt = timeProvider.nowMillis(),
            newId = { java.util.UUID.randomUUID().toString() },
        ) ?: return
        execute(cmd)
        _uiState.update { state ->
            state.copy(
                selection = cmd.copies.mapTo(HashSet(cmd.copies.size)) { it.id },
                lassoRegion = state.lassoRegion?.translated(12f, 12f),
            )
        }
    }

    fun changeSelectionStyle(colorArgb: Int? = null, thickness: Float? = null) {
        selectionController.recolorCommand(
            selection = selectedStrokes(),
            colorArgb = colorArgb,
            thickness = thickness,
            updatedAt = timeProvider.nowMillis(),
        )?.let { execute(it) }
    }

    // ---- history ---------------------------------------------------------------

    fun undo() {
        val affected = history.undo(store) ?: return
        touchedIds.addAll(affected)
        sync(affected)
        publish()
    }

    fun redo() {
        val affected = history.redo(store) ?: return
        touchedIds.addAll(affected)
        sync(affected)
        publish()
    }

    // ---- export ----------------------------------------------------------------

    fun export(outputUri: Uri, mode: AnnotationExportService.Mode, password: String? = null) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(exportState = ExportState.Running) }
            val source = when (val resolved = documentRepository.resolveSource(DocumentId(documentId))) {
                is AppResult.Ok -> resolved.value
                is AppResult.Err -> {
                    _uiState.update { it.copy(exportState = ExportState.Failed(strings.annotate.sourceDocumentUnavailable)) }
                    return@launch
                }
            }
            val sourceUri: Uri = when (source) {
                is DocumentSource.ReferencedUri -> Uri.parse(source.uri)
                is DocumentSource.LocalCopy -> Uri.parse("file://${source.absolutePath}")
            }
            val byPage = store.allStrokes().groupBy { it.pageIndex }
            when (val result = exportService.export(sourceUri, byPage, outputUri, mode, password = password)) {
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
                    it.copy(exportState = ExportState.Failed(result.error.toUserMessage(strings)))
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
        touchedIds.addAll(affected)
        sync(affected)
        publish()
    }

    /** Persists only the strokes touched by the last command in causal order. */
    private fun sync(affectedIds: Set<String>) {
        if (affectedIds.isEmpty()) return
        val toSave = affectedIds.mapNotNull { store.stroke(it) }
        val presentIds = toSave.mapTo(HashSet(toSave.size)) { it.id }
        val toDelete = (affectedIds - presentIds).toList()
        viewModelScope.launch {
            syncMutex.withLock {
                if (toSave.isNotEmpty()) inkRepository.saveStrokes(toSave)
                if (toDelete.isNotEmpty()) inkRepository.deleteStrokes(documentId, toDelete)
            }
        }
    }

    private fun publish() {
        val liveStrokes = store.allStrokes()
        val liveIds = liveStrokes.mapTo(HashSet(liveStrokes.size)) { it.id }
        _uiState.update {
            it.copy(
                strokes = liveStrokes,
                selection = if (it.selection.isEmpty()) {
                    it.selection
                } else {
                    it.selection.filterTo(HashSet()) { id -> id in liveIds }
                },
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                revision = it.revision + 1L,
            )
        }
    }

    private fun com.lexpira.core.common.AppError.toUserMessage(strings: AppStrings): String = when (this) {
        is com.lexpira.core.common.AppError.Storage -> message
        is com.lexpira.core.common.AppError.PermissionRevoked -> message
        is com.lexpira.core.common.AppError.DocumentProtected -> message
        is com.lexpira.core.common.AppError.DocumentCorrupted -> message
        is com.lexpira.core.common.AppError.FeatureUnavailable -> message
        else -> strings.annotate.exportFailed
    }
}