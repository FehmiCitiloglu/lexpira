package com.lexpira.feature.research.matrix

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.export.SynthesisMatrixExporter
import com.lexpira.core.annotation.model.MatrixColumnId
import com.lexpira.core.annotation.model.MatrixColumnType
import com.lexpira.core.annotation.model.MatrixId
import com.lexpira.core.annotation.model.SynthesisMatrix
import com.lexpira.core.annotation.model.SynthesisMatrixDetail
import com.lexpira.core.annotation.repository.SynthesisMatrixRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.LibraryDocument
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class MatrixExportFormat(val extension: String, val mimeType: String) {
    MARKDOWN("md", "text/markdown"),
    CSV("csv", "text/csv"),
    LATEX("tex", "application/x-tex"),
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SynthesisMatrixViewModel @Inject constructor(
    private val matrixRepository: SynthesisMatrixRepository,
    private val documentRepository: DocumentRepository,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    data class UiState(
        val matrices: List<SynthesisMatrix> = emptyList(),
        val selectedMatrixId: MatrixId? = null,
        val activeDetail: SynthesisMatrixDetail? = null,
        val libraryDocuments: List<LibraryDocument> = emptyList(),
        val message: String? = null,
    ) {
        val documentTitles: Map<String, String>
            get() = libraryDocuments.associate { it.id.value to it.title }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val selectedIdFlow = MutableStateFlow<MatrixId?>(null)

    init {
        viewModelScope.launch {
            documentRepository.observeLibrary(LibrarySort.TITLE_ASC).collect { docs ->
                _uiState.update { it.copy(libraryDocuments = docs) }
            }
        }
        viewModelScope.launch {
            matrixRepository.observeMatrices().collect { matrices ->
                val currentId = selectedIdFlow.value
                val nextSelected = when {
                    currentId != null && matrices.any { it.id == currentId } -> currentId
                    else -> matrices.firstOrNull()?.id
                }
                _uiState.update { it.copy(matrices = matrices, selectedMatrixId = nextSelected) }
                if (selectedIdFlow.value != nextSelected) {
                    selectedIdFlow.value = nextSelected
                }
            }
        }
        viewModelScope.launch {
            selectedIdFlow.flatMapLatest { id ->
                if (id == null) flowOf(null) else matrixRepository.observeDetail(id)
            }.collect { detail ->
                _uiState.update { it.copy(activeDetail = detail) }
            }
        }
    }

    fun selectMatrix(matrixId: MatrixId) {
        selectedIdFlow.value = matrixId
        _uiState.update { it.copy(selectedMatrixId = matrixId) }
    }

    fun createMatrix(title: String, description: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            val w2 = preferencesSource.currentStrings().research.workspace2
            val defaultColumns = listOf(
                w2.defaultColResearchQuestion to MatrixColumnType.TEXT,
                w2.defaultColMethodology to MatrixColumnType.TEXT,
                w2.defaultColDataset to MatrixColumnType.TEXT,
                w2.defaultColKeyFindings to MatrixColumnType.TEXT,
                w2.defaultColLimitations to MatrixColumnType.TEXT,
                w2.defaultColMyNotes to MatrixColumnType.TEXT,
            )
            when (
                val res = matrixRepository.createMatrix(
                    title = title.ifBlank { w2.defaultMatrixTitle },
                    description = description,
                    collectionId = null,
                    initialColumns = defaultColumns,
                    createdAt = timeProvider.nowMillis(),
                )
            ) {
                is AppResult.Ok -> {
                    selectedIdFlow.value = res.value.matrix.id
                    _uiState.update { it.copy(selectedMatrixId = res.value.matrix.id) }
                }
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.formatAppError(res.error, strings.research.couldNotSaveNote)) }
                }
            }
        }
    }

    fun deleteMatrix(matrixId: MatrixId) {
        viewModelScope.launch(Dispatchers.IO) {
            matrixRepository.deleteMatrix(matrixId)
        }
    }

    fun addColumn(title: String, type: MatrixColumnType) {
        val matrixId = _uiState.value.selectedMatrixId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = matrixRepository.addColumn(matrixId, title, type, timeProvider.nowMillis())) {
                is AppResult.Ok -> Unit
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.formatAppError(res.error, strings.research.couldNotSaveNote)) }
                }
            }
        }
    }

    fun updateColumn(columnId: MatrixColumnId, title: String, type: MatrixColumnType) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = matrixRepository.updateColumn(columnId, title, type)) {
                is AppResult.Ok -> Unit
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.formatAppError(res.error, strings.research.couldNotSaveNote)) }
                }
            }
        }
    }

    fun moveColumn(columnId: MatrixColumnId, delta: Int) {
        val detail = _uiState.value.activeDetail ?: return
        val ordered = detail.columns.sortedBy { it.sortOrder }.map { it.id }.toMutableList()
        val idx = ordered.indexOf(columnId)
        val target = idx + delta
        if (idx < 0 || target !in ordered.indices) return
        val item = ordered.removeAt(idx)
        ordered.add(target, item)
        viewModelScope.launch(Dispatchers.IO) {
            matrixRepository.reorderColumns(detail.matrix.id, ordered, timeProvider.nowMillis())
        }
    }

    fun deleteColumn(columnId: MatrixColumnId) {
        viewModelScope.launch(Dispatchers.IO) {
            matrixRepository.deleteColumn(columnId)
        }
    }

    fun addPaper(documentId: DocumentId) {
        val matrixId = _uiState.value.selectedMatrixId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            when (val res = matrixRepository.ensureDocumentRow(matrixId, documentId, timeProvider.nowMillis())) {
                is AppResult.Ok -> Unit
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.formatAppError(res.error, strings.research.couldNotSaveNote)) }
                }
            }
        }
    }

    fun removePaper(documentId: DocumentId) {
        val matrixId = _uiState.value.selectedMatrixId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            matrixRepository.removeDocumentRow(matrixId, documentId, timeProvider.nowMillis())
        }
    }

    fun saveCell(
        documentId: DocumentId,
        columnId: MatrixColumnId,
        content: String,
        linkedAnnotationIds: List<String>,
    ) {
        val matrixId = _uiState.value.selectedMatrixId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            when (
                val res = matrixRepository.upsertCell(
                    matrixId = matrixId,
                    documentId = documentId,
                    columnId = columnId,
                    content = content,
                    linkedAnnotationIds = linkedAnnotationIds,
                    updatedAt = timeProvider.nowMillis(),
                )
            ) {
                is AppResult.Ok -> Unit
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.formatAppError(res.error, strings.research.couldNotSaveNote)) }
                }
            }
        }
    }

    fun buildExportText(format: MatrixExportFormat, paperHeader: String): String? {
        val detail = _uiState.value.activeDetail ?: return null
        val titles = _uiState.value.documentTitles
        return when (format) {
            MatrixExportFormat.MARKDOWN -> SynthesisMatrixExporter.toMarkdownTable(detail, titles, paperHeader)
            MatrixExportFormat.CSV -> SynthesisMatrixExporter.toCsv(detail, titles, paperHeader)
            MatrixExportFormat.LATEX -> SynthesisMatrixExporter.toLatexTabular(detail, titles, paperHeader)
        }
    }

    fun exportFileName(format: MatrixExportFormat): String {
        val titleSlug = (_uiState.value.activeDetail?.matrix?.title ?: "synthesis-matrix")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "synthesis-matrix" }
        return "$titleSlug.${format.extension}"
    }

    fun writeExportToUri(uri: Uri, format: MatrixExportFormat, paperHeader: String) {
        val text = buildExportText(format, paperHeader) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            val outcome = runCatching {
                val stream = appContext.contentResolver.openOutputStream(uri)
                    ?: error(strings.research.couldNotOpenDestination)
                stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
            _uiState.update {
                it.copy(
                    message = outcome.fold(
                        onSuccess = { strings.research.writtenFile(exportFileName(format)) },
                        onFailure = { e -> strings.research.exportFailedMsg(e.message ?: strings.research.writeFailed) },
                    ),
                )
            }
        }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }
}
