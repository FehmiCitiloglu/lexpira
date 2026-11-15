package com.lexpira.feature.research

import android.net.Uri
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.annotation.repository.ResearchSearchEngine
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Cross-document research notebook: debounced full-text search, filter/sort/group
 * reduction, note detail, soft-delete with undo and offline export/import.
 *
 * Search is debounced 300ms and always runs against [ResearchSearchEngine] with a
 * [ResearchFilter]; a blank query browses via [ResearchNotebookRepository.query].
 * Page indexes in state are 0-based — render with [displayPage].
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class ResearchNotebookViewModel @Inject constructor(
    private val notebookRepository: ResearchNotebookRepository,
    private val searchEngine: ResearchSearchEngine,
    private val annotationRepository: AnnotationRepository,
    private val commentThreadRepository: CommentThreadRepository,
    private val tagRepository: TagRepository,
    private val collectionRepository: CollectionRepository,
    private val linkRepository: ResearchLinkRepository,
    private val documentRepository: DocumentRepository,
    private val exportApi: ResearchExportApi,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
    @ApplicationContext private val appContext: Context,
) : ViewModel() {

    /** Result list state; [Loaded] carries flat rows plus grouped sections. */
    sealed interface ResultsState {
        data object Loading : ResultsState
        data object Empty : ResultsState
        data class Loaded(
            val rows: List<NotebookRow>,
            val sections: List<NotebookSection>,
        ) : ResultsState

        data class Failed(val message: String) : ResultsState
    }

    /** Detail-pane state for the tapped note. */
    sealed interface SelectionState {
        data object None : SelectionState
        data object Loading : SelectionState
        data class Detail(val detail: NoteDetail) : SelectionState
    }

    /** Export/import pipeline state. */
    sealed interface ExportState {
        data object Idle : ExportState
        data object Assembling : ExportState
        data class Ready(val format: ExportFormat, val fileName: String, val text: String) : ExportState
        data object Writing : ExportState
        data class Written(val fileName: String) : ExportState
        data class Failed(val message: String) : ExportState
    }

    /**
     * Full note detail shown in the detail card. The quote is immutable source
     * text taken from the anchor.
     */
    data class NoteDetail(
        val annotation: Annotation,
        val documentTitle: String,
        val tags: List<Tag>,
        val collections: List<Collection>,
        val citation: String,
        val shortCitation: String,
        val pageIndex: Int,
    )

    data class UiState(
        val query: String = "",
        val filter: ResearchFilter = ResearchFilter(),
        val sort: ResearchSortOrder = ResearchSortOrder.BY_DATE_DESC,
        val grouping: NotebookGrouping = NotebookGrouping.BY_DOCUMENT,
        val results: ResultsState = ResultsState.Loading,
        val questions: List<NotebookRow> = emptyList(),
        val selection: SelectionState = SelectionState.None,
        val allTags: List<Tag> = emptyList(),
        val allCollections: List<Collection> = emptyList(),
        val allCategories: List<NoteCategory> = emptyList(),
        val exportState: ExportState = ExportState.Idle,
        val restoreReport: RestoreReport? = null,
        val pendingUndo: Annotation? = null,
        val message: String? = null,
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val queryFlow = MutableStateFlow("")
    private val filterFlow = MutableStateFlow(ResearchFilter())
    private val sortFlow = MutableStateFlow(ResearchSortOrder.BY_DATE_DESC)
    private val documentTitles = mutableMapOf<String, String>()
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch { loadTaxonomy() }
        viewModelScope.launch {
            combine(queryFlow, filterFlow, sortFlow) { query, filter, sort ->
                Triple(query, filter.copy(query = query), sort)
            }
                .debounce(SEARCH_DEBOUNCE_MS)
                .collect { (query, filter, sort) -> refresh(query, filter, sort) }
        }
    }

    // ---- search / filter / sort ----------------------------------------------

    /** Debounced query text; blank browses the notebook instead of searching. */
    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
        queryFlow.value = query
    }

    /** Replaces the non-query filters and re-runs the search. */
    fun setFilter(filter: ResearchFilter) {
        _uiState.update { it.copy(filter = filter) }
        filterFlow.value = filter
    }

    /** Convenience mutator for a single filter field. */
    fun updateFilter(transform: (ResearchFilter) -> ResearchFilter) {
        setFilter(transform(_uiState.value.filter))
    }

    fun setSort(sort: ResearchSortOrder) {
        _uiState.update { it.copy(sort = sort) }
        sortFlow.value = sort
    }

    fun setGrouping(grouping: NotebookGrouping) {
        _uiState.update { state ->
            val loaded = state.results as? ResultsState.Loaded
            state.copy(
                grouping = grouping,
                results = if (loaded != null) {
                    ResultsState.Loaded(loaded.rows, NotebookReducer.groupRows(loaded.rows, grouping))
                } else {
                    state.results
                },
            )
        }
    }

    /** Immediately re-runs the current query (e.g. after returning from an edit). */
    fun refresh() {
        val state = _uiState.value
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            refresh(state.query, state.filter.copy(query = state.query), state.sort)
        }
    }

    // ---- selection / detail ---------------------------------------------------

    fun selectRow(annotationId: AnnotationId) {
        _uiState.update { it.copy(selection = SelectionState.Loading) }
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            val annotation = when (val result = annotationRepository.get(annotationId)) {
                is AppResult.Ok -> result.value
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(
                            selection = SelectionState.None,
                            message = result.error.toUserMessage(strings, strings.research.noteNotFound),
                        )
                    }
                    return@launch
                }
            }
            if (annotation == null) {
                _uiState.update {
                    it.copy(selection = SelectionState.None, message = strings.research.noteNotFound)
                }
                return@launch
            }
            val anchor = annotation.anchors.firstOrNull()
            val documentTitle = resolveDocumentTitle(annotation.documentId)
            val reference = SourceReference(
                documentId = annotation.documentId,
                documentTitle = documentTitle,
                originalFileName = null,
                pageIndex = anchor?.startPageIndex ?: 0,
                quote = anchor?.selectedText.orEmpty(),
                documentRevision = annotation.documentRevision,
                anchorId = anchor?.id,
                sourceAuthor = null,
                sourceMetadataUncertain = true,
            )
            val detail = NoteDetail(
                annotation = annotation,
                documentTitle = documentTitle,
                tags = tagRepository.tagsFor(annotationId),
                collections = collectionRepository.collectionsFor(annotationId),
                citation = exportApi.formatCitation(reference, annotation.content),
                shortCitation = exportApi.formatShort(reference),
                pageIndex = anchor?.startPageIndex ?: 0,
            )
            _uiState.update { it.copy(selection = SelectionState.Detail(detail)) }
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selection = SelectionState.None) }
    }

    // ---- delete with undo -----------------------------------------------------

    /**
     * Soft-deletes the note via [AnnotationRepository.softDelete]; the deleted
     * annotation is kept in state so [undoDelete] can restore it.
     */
    fun deleteNote(annotationId: AnnotationId) {
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            val existing = annotationRepository.get(annotationId).getOrNull()
                ?: run {
                    _uiState.update { it.copy(message = strings.research.noteNotFound) }
                    return@launch
                }
            when (val result = annotationRepository.softDelete(annotationId)) {
                is AppResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            pendingUndo = existing,
                            selection = SelectionState.None,
                            message = strings.research.noteDeleted,
                        )
                    }
                    refreshNow()
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(message = result.error.toUserMessage(strings, strings.research.deleteFailed))
                }
            }
        }
    }

    /** Restores the last soft-deleted note (undo affordance). */
    fun undoDelete() {
        val deleted = _uiState.value.pendingUndo ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            when (annotationRepository.upsert(deleted.copy(deletedAt = null))) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(pendingUndo = null, message = strings.research.noteRestored)
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(pendingUndo = null, message = strings.research.couldNotRestoreNote)
                }
            }
            refreshNow()
        }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }

    // ---- tags & collections ---------------------------------------------------

    fun createTag(name: String, colorArgb: Long?) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val result = tagRepository.create(name, colorArgb, timeProvider.nowMillis())) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update {
                        it.copy(message = result.error.toUserMessage(strings, strings.research.couldNotCreateTag))
                    }
                }
            }
        }
    }

    fun renameTag(tagId: TagId, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            when (tagRepository.rename(tagId, newName)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotRenameTag) }
                }
            }
        }
    }

    fun recolorTag(tagId: TagId, colorArgb: Long?) {
        viewModelScope.launch(Dispatchers.IO) {
            when (tagRepository.setColor(tagId, colorArgb)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotRecolorTag) }
                }
            }
        }
    }

    fun deleteTag(tagId: TagId) {
        viewModelScope.launch(Dispatchers.IO) {
            when (tagRepository.delete(tagId)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotDeleteTag) }
                }
            }
        }
    }

    /** Attaches/detaches a tag on the currently selected note. */
    fun toggleTagOnSelection(tagId: TagId) {
        val detail = (_uiState.value.selection as? SelectionState.Detail)?.detail ?: return
        val annotationId = detail.annotation.id
        viewModelScope.launch(Dispatchers.IO) {
            val attached = detail.tags.any { it.id == tagId }
            val result = if (attached) {
                tagRepository.detach(annotationId, tagId)
            } else {
                tagRepository.attach(annotationId, tagId)
            }
            when (result) {
                is AppResult.Ok -> selectRow(annotationId)
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotUpdateTags) }
                }
            }
        }
    }

    fun createCollection(name: String, description: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            when (collectionRepository.create(name, description, timeProvider.nowMillis())) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotCreateCollection) }
                }
            }
        }
    }

    fun renameCollection(collectionId: CollectionId, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            when (collectionRepository.rename(collectionId, newName)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotRenameCollection) }
                }
            }
        }
    }

    fun deleteCollection(collectionId: CollectionId) {
        viewModelScope.launch(Dispatchers.IO) {
            when (collectionRepository.delete(collectionId)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotDeleteCollection) }
                }
            }
        }
    }

    /** Adds/removes the selected note to/from a collection. */
    fun toggleCollectionOnSelection(collectionId: CollectionId) {
        val detail = (_uiState.value.selection as? SelectionState.Detail)?.detail ?: return
        val annotationId = detail.annotation.id
        viewModelScope.launch(Dispatchers.IO) {
            val member = detail.collections.any { it.id == collectionId }
            val result = if (member) {
                collectionRepository.removeNote(collectionId, annotationId)
            } else {
                collectionRepository.addNote(collectionId, annotationId)
            }
            when (result) {
                is AppResult.Ok -> selectRow(annotationId)
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotUpdateCollection) }
                }
            }
        }
    }

    /** Applies a collection as the notebook filter ("list members"). */
    fun filterByCollection(collectionId: CollectionId?) {
        updateFilter { it.copy(collectionId = collectionId) }
    }

    // ---- export / import ------------------------------------------------------

    /** Assembles the export bundle and renders it in [format]. */
    fun prepareExport(format: ExportFormat) {
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(exportState = ExportState.Assembling) }
            runCatching {
                val bundle = assembleBundle()
                val text = when (format) {
                    ExportFormat.MARKDOWN -> exportApi.exportMarkdown(bundle)
                    ExportFormat.JSON -> exportApi.toJson(bundle)
                }
                _uiState.update {
                    it.copy(exportState = ExportState.Ready(format, exportFileName(format), text))
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(exportState = ExportState.Failed(error.message ?: strings.research.exportFailed))
                }
            }
        }
    }

    /**
     * Writes the prepared export text to [uri] as UTF-8. [uri] comes from
     * `ACTION_CREATE_DOCUMENT` — the user explicitly chose (and therefore
     * approved overwriting) that single destination; nothing else is ever
     * written. Offline only: no network, no credentials.
     */
    fun writeToUri(uri: Uri, format: ExportFormat) {
        val ready = _uiState.value.exportState as? ExportState.Ready
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(exportState = ExportState.Writing) }
            val text = ready?.takeIf { it.format == format }?.text ?: run {
                assembleBundleText(format)
            }
            val outcome = runCatching {
                val stream = appContext.contentResolver.openOutputStream(uri)
                    ?: error(strings.research.couldNotOpenDestination)
                stream.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            }
            _uiState.update {
                it.copy(
                    exportState = outcome.fold(
                        onSuccess = { ExportState.Written(ready?.fileName ?: exportFileName(format)) },
                        onFailure = { e -> ExportState.Failed(e.message ?: strings.research.writeFailed) },
                    )
                )
            }
        }
    }

    /**
     * Restores a JSON backup picked with `ACTION_OPEN_DOCUMENT`: reads UTF-8 text
     * from [uri], parses + validates it and re-imports every entity via the
     * repositories. Errors are collected into a [RestoreReport] for the dialog.
     */
    fun importFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            val text = runCatching {
                appContext.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
            }.getOrNull()
            if (text == null) {
                _uiState.update {
                    it.copy(restoreReport = RestoreReport(0, 0, listOf(strings.research.couldNotReadFile)))
                }
                return@launch
            }
            val report = restoreFromJson(text, strings)
            _uiState.update {
                it.copy(
                    restoreReport = report,
                    message = if (report.errors.isEmpty()) {
                        strings.research.restoredItems(report.importedCount)
                    } else {
                        strings.research.restoreFinishedWithErrors(report.errors.size)
                    },
                )
            }
            refreshNow()
            loadTaxonomy()
        }
    }

    fun clearRestoreReport() = _uiState.update { it.copy(restoreReport = null) }

    fun dismissExportState() = _uiState.update { it.copy(exportState = ExportState.Idle) }

    // ---- internals -------------------------------------------------------------

    private suspend fun refreshNow() {
        val state = _uiState.value
        refresh(state.query, state.filter.copy(query = state.query), state.sort)
    }

    private suspend fun refresh(query: String, filter: ResearchFilter, sort: ResearchSortOrder) {
        val rows = withContext(Dispatchers.IO) {
            try {
                if (query.isBlank()) {
                    notebookRepository.query(filter, sort).map { annotation ->
                        NotebookReducer.toRow(
                            annotation = annotation,
                            documentTitle = resolveDocumentTitle(annotation.documentId),
                            tags = tagRepository.tagsFor(annotation.id),
                        )
                    }
                } else {
                    searchEngine.search(filter, SEARCH_LIMIT).map { result ->
                        NotebookReducer.toRow(
                            result = result,
                            tags = tagRepository.tagsFor(result.annotationId),
                        )
                    }
                }
            } catch (e: Exception) {
                return@withContext null
            }
        }
        if (rows == null) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(results = ResultsState.Failed(strings.research.searchFailed)) }
            return
        }
        val sorted = NotebookReducer.sortRows(rows, sort)
        val sections = NotebookReducer.groupRows(sorted, _uiState.value.grouping)
        _uiState.update {
            it.copy(
                results = if (sorted.isEmpty()) ResultsState.Empty else ResultsState.Loaded(sorted, sections),
                questions = NotebookReducer.unansweredQuestions(sorted),
            )
        }
    }

    private suspend fun loadTaxonomy() {
        val tags = withContext(Dispatchers.IO) { tagRepository.all() }
        val collections = withContext(Dispatchers.IO) { collectionRepository.all() }
        val categories = withContext(Dispatchers.IO) { notebookRepository.categories() }
        _uiState.update {
            it.copy(allTags = tags, allCollections = collections, allCategories = categories)
        }
    }

    private suspend fun resolveDocumentTitle(documentId: DocumentId): String =
        withContext(Dispatchers.IO) {
            documentTitles.getOrPut(documentId.value) {
                documentRepository.get(documentId).getOrNull()?.title
                    ?: documentId.value
            }
        }

    private suspend fun assembleBundleText(format: ExportFormat): String {
        val bundle = assembleBundle()
        return when (format) {
            ExportFormat.MARKDOWN -> exportApi.exportMarkdown(bundle)
            ExportFormat.JSON -> exportApi.toJson(bundle)
        }
    }

    /** Gathers repository data and assembles a deterministic export bundle. */
    private suspend fun assembleBundle(): ResearchExportBundle = withContext(Dispatchers.IO) {
        val annotations = notebookRepository.query(ResearchFilter(), ResearchSortOrder.BY_DATE_DESC)
        val documentIds = annotations.map { it.documentId }.distinctBy { it.value }
        val threads = documentIds.flatMap { commentThreadRepository.threadsForDocument(it) }
        val relations = mutableListOf<AnnotationRelation>()
        for (annotation in annotations) {
            relations += linkRepository.relationsFor(RefType.ANNOTATION, annotation.id.value)
        }
        val documents = documentIds.map { id ->
            BundleDocument(
                documentId = id,
                title = documentRepository.get(id).getOrNull()?.title ?: id.value,
            )
        }
        ResearchExportAssembler.assemble(
            annotations = annotations,
            commentThreads = threads,
            tags = tagRepository.all(),
            collections = collectionRepository.all(),
            relations = relations,
            documents = documents,
            exportedAt = timeProvider.nowMillis(),
            tagAssignments = annotations.flatMap { annotation ->
                tagRepository.tagsFor(annotation.id).map { TagAssignment(annotation.id.value, it.id.value) }
            },
            collectionMemberships = annotations.flatMap { annotation ->
                collectionRepository.collectionsFor(annotation.id)
                    .map { CollectionMembership(it.id.value, annotation.id.value) }
            },
        )
    }

    /** Parses + restores a JSON backup, collecting per-entity errors. */
    private suspend fun restoreFromJson(text: String, strings: AppStrings): RestoreReport = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        var imported = 0
        var skipped = 0
        when (val parsed = exportApi.parseBackup(text)) {
            is AppResult.Err -> RestoreReport(
                0,
                0,
                listOf(parsed.error.toUserMessage(strings, strings.research.invalidBackupFile)),
            )
            is AppResult.Ok -> when (val converted = exportApi.toBundle(parsed.value)) {
                is AppResult.Err -> RestoreReport(
                    0, 0,
                    converted.error.toUserMessage(strings, strings.research.invalidBackupContent).let(::listOf),
                )
                is AppResult.Ok -> {
                    val bundle = converted.value
                    for (tag in bundle.tags) {
                        when (tagRepository.create(tag.name, tag.colorArgb, tag.createdAt)) {
                            is AppResult.Ok -> imported++
                            is AppResult.Err -> skipped++ // dedup: normalized name already exists
                        }
                    }
                    for (collection in bundle.collections) {
                        when (collectionRepository.create(collection.name, collection.description, collection.createdAt)) {
                            is AppResult.Ok -> imported++
                            is AppResult.Err -> {
                                skipped++
                                errors.add(strings.research.collectionNotImported(collection.name))
                            }
                        }
                    }
                    for (annotation in bundle.annotations) {
                        when (annotationRepository.upsert(annotation)) {
                            is AppResult.Ok -> imported++
                            is AppResult.Err -> {
                                skipped++
                                errors.add(strings.research.noteNotImported(annotation.title ?: annotation.id.value))
                            }
                        }
                    }
                    for (relation in bundle.relations) {
                        val result = linkRepository.link(
                            fromType = relation.fromType,
                            fromId = relation.fromId,
                            relation = relation.relation,
                            toType = relation.toType,
                            toId = relation.toId,
                            createdAt = relation.createdAt,
                        )
                        when (result) {
                            is AppResult.Ok -> imported++
                            is AppResult.Err -> skipped++
                        }
                    }
                    RestoreReport(imported, skipped, errors)
                }
            }
        }
    }

    private fun exportFileName(format: ExportFormat): String {
        val stamp = java.time.Instant.ofEpochMilli(timeProvider.nowMillis())
            .toString()
            .replace(":", "")
            .replace(".", "")
        return "tomevo-research-$stamp.${format.fileExtension}"
    }

    private fun AppError.toUserMessage(strings: AppStrings, fallback: String): String =
        strings.formatAppError(this, fallback)

    companion object {
        /** Debounce applied before every search/browse query. */
        const val SEARCH_DEBOUNCE_MS: Long = 300L

        /** Maximum rows fetched per query. */
        const val SEARCH_LIMIT: Int = 100
    }
}