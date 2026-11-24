package com.lexpira.feature.research

import android.net.Uri
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationRelation
import com.lexpira.core.annotation.model.CategoryId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.FigureExcerptRepository
import com.lexpira.core.annotation.repository.ResearchBackupRestoreRepository
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.annotation.repository.ResearchSearchEngine
import com.lexpira.core.annotation.repository.TagRepository
import java.io.File
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.annotation.export.CitationStyleId
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.bibliography.BibTexRisCodec
import com.lexpira.core.document.bibliography.BibliographyRepository
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.learning.ai.AiCardSuggestionPreview
import com.lexpira.core.learning.ai.ProposedCardItem
import com.lexpira.core.ai.domain.rag.RelatedNoteSuggestion
import com.lexpira.core.ai.domain.rag.RelatedNotesEngine
import com.lexpira.core.ai.domain.research.ConceptWithOccurrences
import com.lexpira.core.ai.domain.research.DocumentComparisonEngine
import com.lexpira.core.ai.domain.research.DocumentComparisonReport
import com.lexpira.core.ai.domain.research.ResearchConceptService
import com.lexpira.core.learning.bridge.LearningCaptureBridge
import com.lexpira.core.learning.bridge.QuickCardRequest
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.pdf.rag.PdfFullTextSearchHit
import com.lexpira.core.pdf.rag.PdfFullTextSearchService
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/** Search scope toggle in the Research Notebook list pane. */
enum class ResearchSearchTab {
    NOTES,
    PDF_CONTENT,
}

/** Date range presets used by the notebook filter sheet. */
enum class DateRangePreset {
    ANYTIME,
    LAST_7_DAYS,
    LAST_30_DAYS,
    LAST_YEAR,
}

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
    private val figureExcerptRepository: FigureExcerptRepository,
    private val backupRestoreRepository: ResearchBackupRestoreRepository,
    private val documentRepository: DocumentRepository,
    private val bibliographyRepository: BibliographyRepository,
    private val exportApi: ResearchExportApi,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
    private val learningCaptureBridge: LearningCaptureBridge,
    private val pdfFullTextSearchService: PdfFullTextSearchService,
    private val relatedNotesEngine: RelatedNotesEngine,
    private val conceptService: ResearchConceptService,
    private val comparisonEngine: DocumentComparisonEngine,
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

    /** Incoming reference from another note (backlink). */
    data class BacklinkItem(
        val relationId: String,
        val sourceAnnotationId: AnnotationId,
        val sourceTitle: String,
        val sourceDocumentTitle: String,
        val relation: RelationType,
        val snippet: String,
    )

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
        val relations: List<AnnotationRelation> = emptyList(),
        val relationTargetTitles: Map<String, String> = emptyMap(),
        val backlinks: List<BacklinkItem> = emptyList(),
        val excerptsById: Map<String, FigureExcerpt> = emptyMap(),
        val hasAnchorWarning: Boolean = false,
        val sourceReference: SourceReference? = null,
        val relatedNotes: List<RelatedNoteSuggestion> = emptyList(),
    )

    data class ComparisonUiState(
        val selectedDocumentIds: Set<String> = emptySet(),
        val loading: Boolean = false,
        val report: DocumentComparisonReport? = null,
        val error: String? = null,
    )

    data class UiState(
        val query: String = "",
        val searchTab: ResearchSearchTab = ResearchSearchTab.NOTES,
        val pdfHits: List<PdfFullTextSearchHit> = emptyList(),
        val pdfSearching: Boolean = false,
        val filter: ResearchFilter = ResearchFilter(),
        val dateRangePreset: DateRangePreset = DateRangePreset.ANYTIME,
        val sort: ResearchSortOrder = ResearchSortOrder.BY_DATE_DESC,
        val grouping: NotebookGrouping = NotebookGrouping.BY_DOCUMENT,
        val selectedCitationStyle: CitationStyleId = CitationStyleId.APA7,
        val results: ResultsState = ResultsState.Loading,
        val questions: List<NotebookRow> = emptyList(),
        val selection: SelectionState = SelectionState.None,
        val allDocuments: List<BundleDocument> = emptyList(),
        val allTags: List<Tag> = emptyList(),
        val allCollections: List<Collection> = emptyList(),
        val allCategories: List<NoteCategory> = emptyList(),
        val exportState: ExportState = ExportState.Idle,
        val restoreReport: RestoreReport? = null,
        val pendingUndo: Annotation? = null,
        val message: String? = null,
        val learningDecks: List<LearningDeck> = emptyList(),
        val quickCardAi: QuickCardAiUiState = QuickCardAiUiState(),
        val concepts: List<ConceptWithOccurrences> = emptyList(),
        val extractingConcepts: Boolean = false,
        val comparison: ComparisonUiState = ComparisonUiState(),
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
            learningCaptureBridge.observeDecks().collect { decks ->
                _uiState.update { it.copy(learningDecks = decks.filterNot { d -> d.archived }) }
            }
        }
        viewModelScope.launch {
            runCatching { learningCaptureBridge.availableDecks() }
        }
        viewModelScope.launch {
            documentRepository.observeLibrary(LibrarySort.TITLE_ASC).collect { docs ->
                docs.forEach { documentTitles[it.id.value] = it.title }
                _uiState.update { state ->
                    state.copy(
                        allDocuments = docs.map { BundleDocument(it.id, it.title) },
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(queryFlow, filterFlow, sortFlow) { query, filter, sort ->
                Triple(query, filter.copy(query = query), sort)
            }
                .debounce(SEARCH_DEBOUNCE_MS)
                .collect { (query, filter, sort) ->
                    refresh(query, filter, sort)
                    if (_uiState.value.searchTab == ResearchSearchTab.PDF_CONTENT) {
                        runPdfContentSearch(query)
                    }
                }
        }
    }

    // ---- search / filter / sort ----------------------------------------------

    fun setSearchTab(tab: ResearchSearchTab) {
        _uiState.update { it.copy(searchTab = tab) }
        if (tab == ResearchSearchTab.PDF_CONTENT) {
            viewModelScope.launch { runPdfContentSearch(_uiState.value.query) }
        }
    }

    private suspend fun runPdfContentSearch(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _uiState.update { it.copy(pdfHits = emptyList(), pdfSearching = false) }
            return
        }
        _uiState.update { it.copy(pdfSearching = true) }
        val docFilter = _uiState.value.filter.documentId?.value
        val hits = runCatching {
            pdfFullTextSearchService.searchPdfContent(rawQuery = clean, documentId = docFilter, limit = 50)
        }.getOrDefault(emptyList())
        _uiState.update { it.copy(pdfHits = hits, pdfSearching = false) }
    }

    /** Debounced query text; blank browses the notebook instead of searching. */
    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
        queryFlow.value = query
    }

    /** Replaces the non-query filters and re-runs the search. */
    fun setFilter(filter: ResearchFilter) {
        _uiState.update { state ->
            state.copy(
                filter = filter,
                dateRangePreset = if (filter.createdAfter == null && filter.createdBefore == null) {
                    DateRangePreset.ANYTIME
                } else {
                    state.dateRangePreset
                },
            )
        }
        filterFlow.value = filter
    }

    /** Applies a stable date-range preset so the filter chip highlight stays accurate. */
    fun setDateRangePreset(preset: DateRangePreset) {
        val now = timeProvider.nowMillis()
        val dayMs = 24L * 60 * 60 * 1000
        val createdAfter = when (preset) {
            DateRangePreset.ANYTIME -> null
            DateRangePreset.LAST_7_DAYS -> now - 7L * dayMs
            DateRangePreset.LAST_30_DAYS -> now - 30L * dayMs
            DateRangePreset.LAST_YEAR -> now - 365L * dayMs
        }
        val nextFilter = _uiState.value.filter.copy(createdAfter = createdAfter, createdBefore = null)
        _uiState.update { it.copy(dateRangePreset = preset, filter = nextFilter) }
        filterFlow.value = nextFilter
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
            val annDocId = annotation.documentId
            val document = annDocId?.let { documentRepository.get(it).getOrNull() }
            val documentTitle = when {
                annotation.isStandaloneSynthesis -> strings.research.workspace2.synthesisNotesGroupTitle
                document != null -> document.title
                annDocId != null -> resolveDocumentTitle(annDocId)
                else -> strings.research.workspace2.synthesisNotesGroupTitle
            }
            val hasAnchorWarning = if (annotation.isStandaloneSynthesis) {
                false
            } else {
                anchor == null ||
                    document == null ||
                    document.accessRevoked ||
                    (document.pageCount > 0 && anchor.startPageIndex >= document.pageCount) ||
                    anchor.pageGeometry.isEmpty()
            }
            val relations = linkRepository.relationsFor(RefType.ANNOTATION, annotationId.value)
            val targetTitles = mutableMapOf<String, String>()
            val backlinks = mutableListOf<BacklinkItem>()
            for (rel in relations) {
                val isOutgoing = rel.fromType == RefType.ANNOTATION && rel.fromId == annotationId.value
                val otherType = if (isOutgoing) rel.toType else rel.fromType
                val otherId = if (isOutgoing) rel.toId else rel.fromId
                val otherNote = if (otherType == RefType.ANNOTATION) {
                    annotationRepository.get(AnnotationId(otherId)).getOrNull()
                } else {
                    null
                }
                if (otherId !in targetTitles) {
                    targetTitles[otherId] = when (otherType) {
                        RefType.ANNOTATION -> {
                            otherNote?.title?.takeIf { it.isNotBlank() }
                                ?: otherNote?.content?.take(60)?.takeIf { it.isNotBlank() }
                                ?: otherNote?.anchors?.firstOrNull()?.selectedText?.take(60)?.takeIf { it.isNotBlank() }
                                ?: otherId
                        }
                        RefType.DOCUMENT -> resolveDocumentTitle(DocumentId(otherId))
                        RefType.INK_STROKE -> otherId
                        RefType.LEARNING_NOTE -> otherId
                    }
                }
                if (!isOutgoing && rel.fromType == RefType.ANNOTATION && otherNote != null && !otherNote.isDeleted) {
                    val srcDocTitle = otherNote.documentId?.let { resolveDocumentTitle(it) }
                        ?: strings.research.workspace2.synthesisNoteBadge
                    backlinks += BacklinkItem(
                        relationId = rel.id,
                        sourceAnnotationId = otherNote.id,
                        sourceTitle = targetTitles[otherId] ?: otherId,
                        sourceDocumentTitle = srcDocTitle,
                        relation = rel.relation,
                        snippet = otherNote.content.orEmpty().replace('\n', ' ').trim().take(120),
                    )
                }
            }
            val tags = tagRepository.tagsFor(annotationId)
            val bibliography = annDocId?.let { bibliographyRepository.getMetadata(it) }
            val reference = annDocId?.let { docId ->
                SourceReference(
                    documentId = docId,
                    documentTitle = bibliography?.effectiveTitle(documentTitle) ?: documentTitle,
                    originalFileName = null,
                    pageIndex = anchor?.startPageIndex ?: 0,
                    quote = anchor?.selectedText.orEmpty(),
                    documentRevision = annotation.documentRevision,
                    anchorId = anchor?.id,
                    sourceAuthor = bibliography?.authors?.firstOrNull()?.displayFull(),
                    sourceMetadataUncertain = bibliography == null,
                    bibliography = bibliography,
                    tags = tags.map { it.name },
                )
            }
            val style = _uiState.value.selectedCitationStyle
            val citation = if (reference != null) {
                exportApi.formatCitation(reference, annotation.content, style)
            } else {
                listOfNotNull(
                    annotation.title?.takeIf { it.isNotBlank() },
                    annotation.content?.take(200)?.takeIf { it.isNotBlank() },
                ).joinToString(" — ")
            }
            val shortCitation = if (reference != null) {
                exportApi.formatShort(reference, style)
            } else {
                strings.research.workspace2.synthesisNoteBadge
            }
            val excerptsById = figureExcerptRepository.all().associateBy { it.id.value }
            val relatedNotes = runCatching {
                relatedNotesEngine.findRelatedNotes(annotationId.value, limit = 5)
            }.getOrDefault(emptyList())
            val detail = NoteDetail(
                annotation = annotation,
                documentTitle = documentTitle,
                tags = tags,
                collections = collectionRepository.collectionsFor(annotationId),
                citation = citation,
                shortCitation = shortCitation,
                pageIndex = anchor?.startPageIndex ?: 0,
                relations = relations,
                relationTargetTitles = targetTitles,
                backlinks = backlinks,
                excerptsById = excerptsById,
                hasAnchorWarning = hasAnchorWarning,
                sourceReference = reference,
                relatedNotes = relatedNotes,
            )
            _uiState.update { it.copy(selection = SelectionState.Detail(detail)) }
        }
    }

    fun resolveExcerptFile(excerpt: FigureExcerpt): File? =
        figureExcerptRepository.resolveImageFile(excerpt)

    /** Resolves a clicked `[[target]]` wiki-link to either an existing note or a library document. */
    fun openWikiLinkTarget(target: String, onNavigateToDocument: (String, Int) -> Unit) {
        val clean = target.trim()
        if (clean.isEmpty()) return
        val loadedRows = (_uiState.value.results as? ResultsState.Loaded)?.rows.orEmpty()
        val matchingRow = loadedRows.firstOrNull {
            it.annotationId.value == clean || it.title?.trim().equals(clean, ignoreCase = true)
        }
        if (matchingRow != null) {
            selectRow(matchingRow.annotationId)
            return
        }
        val matchingDoc = _uiState.value.allDocuments.firstOrNull {
            it.documentId.value == clean || it.title.trim().equals(clean, ignoreCase = true)
        }
        if (matchingDoc != null) {
            onNavigateToDocument(matchingDoc.documentId.value, 0)
        }
    }

    fun setCitationStyle(styleId: CitationStyleId) {
        _uiState.update { state ->
            val currentDetail = (state.selection as? SelectionState.Detail)?.detail
            val updatedSelection = if (currentDetail != null && currentDetail.sourceReference != null) {
                SelectionState.Detail(
                    currentDetail.copy(
                        citation = exportApi.formatCitation(currentDetail.sourceReference, currentDetail.annotation.content, styleId),
                        shortCitation = exportApi.formatShort(currentDetail.sourceReference, styleId),
                    ),
                )
            } else {
                state.selection
            }
            state.copy(selectedCitationStyle = styleId, selection = updatedSelection)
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

    // ---- note categories & relations ------------------------------------------

    fun createCategory(name: String, colorArgb: Long? = null) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val nextOrder = (_uiState.value.allCategories.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val category = NoteCategory(
                id = CategoryId("cat-${UUID.randomUUID()}"),
                name = trimmed,
                colorArgb = colorArgb,
                sortOrder = nextOrder,
            )
            when (notebookRepository.upsertCategory(category)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotCreateCategory) }
                }
            }
        }
    }

    fun deleteCategory(categoryId: CategoryId) {
        viewModelScope.launch(Dispatchers.IO) {
            when (notebookRepository.deleteCategory(categoryId)) {
                is AppResult.Ok -> loadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotDeleteCategory) }
                }
            }
        }
    }

    fun addRelation(targetAnnotationId: AnnotationId, relation: RelationType) {
        val detail = (_uiState.value.selection as? SelectionState.Detail)?.detail ?: return
        val fromId = detail.annotation.id
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            when (
                val result = linkRepository.link(
                    fromType = RefType.ANNOTATION,
                    fromId = fromId.value,
                    relation = relation,
                    toType = RefType.ANNOTATION,
                    toId = targetAnnotationId.value,
                    createdAt = timeProvider.nowMillis(),
                )
            ) {
                is AppResult.Ok -> {
                    _uiState.update { it.copy(message = strings.research.relationAdded) }
                    selectRow(fromId)
                }
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(message = result.error.toUserMessage(strings, strings.research.relationAddFailed))
                    }
                }
            }
        }
    }

    fun removeRelation(relationId: String) {
        val detail = (_uiState.value.selection as? SelectionState.Detail)?.detail ?: return
        val fromId = detail.annotation.id
        viewModelScope.launch(Dispatchers.IO) {
            when (linkRepository.unlink(relationId)) {
                is AppResult.Ok -> selectRow(fromId)
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.deleteFailed) }
                }
            }
        }
    }

    // ---- export / import ------------------------------------------------------

    /** Assembles the export bundle and renders it in [format]. */
    fun prepareExport(
        format: ExportFormat,
        includeHighlights: Boolean = false,
        citationStyleId: CitationStyleId = _uiState.value.selectedCitationStyle,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(exportState = ExportState.Assembling) }
            runCatching {
                val text = assembleBundleText(format, includeHighlights, citationStyleId)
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
    fun writeToUri(
        uri: Uri,
        format: ExportFormat,
        includeHighlights: Boolean = false,
        citationStyleId: CitationStyleId = _uiState.value.selectedCitationStyle,
    ) {
        val ready = _uiState.value.exportState as? ExportState.Ready
        viewModelScope.launch(Dispatchers.IO) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(exportState = ExportState.Writing) }
            val text = ready?.takeIf { it.format == format }?.text ?: run {
                assembleBundleText(format, includeHighlights, citationStyleId)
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
        val synthesisGroupTitle = preferencesSource.currentStrings().research.workspace2.synthesisNotesGroupTitle
        val rows = withContext(Dispatchers.IO) {
            try {
                if (query.isBlank()) {
                    notebookRepository.query(filter, sort).map { annotation ->
                        val docTitle = annotation.documentId?.let { resolveDocumentTitle(it) } ?: synthesisGroupTitle
                        NotebookReducer.toRow(
                            annotation = annotation,
                            documentTitle = docTitle,
                            tags = tagRepository.tagsFor(annotation.id),
                        )
                    }
                } else {
                    searchEngine.search(filter, SEARCH_LIMIT).map { result ->
                        NotebookReducer.toRow(
                            result = result,
                            tags = tagRepository.tagsFor(result.annotationId),
                            standaloneTitleFallback = synthesisGroupTitle,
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

    private suspend fun assembleBundleText(
        format: ExportFormat,
        includeHighlights: Boolean = false,
        citationStyleId: CitationStyleId = _uiState.value.selectedCitationStyle,
    ): String {
        val bundle = assembleBundle(includeHighlights)
        val bibByDoc = bibliographyRepository.observeAllMetadata().first()
        return when (format) {
            ExportFormat.MARKDOWN -> exportApi.exportMarkdownWithStyle(bundle, bibByDoc, citationStyleId)
            ExportFormat.OBSIDIAN -> exportApi.exportMarkdownWithStyle(bundle, bibByDoc, CitationStyleId.OBSIDIAN)
            ExportFormat.BIBTEX -> {
                val docs = bundle.documents.mapNotNull { documentRepository.get(it.documentId).getOrNull() }
                BibTexRisCodec.exportBibTex(docs.map { it to bibByDoc[it.id.value] })
            }
            ExportFormat.RIS -> {
                val docs = bundle.documents.mapNotNull { documentRepository.get(it.documentId).getOrNull() }
                BibTexRisCodec.exportRis(docs.map { it to bibByDoc[it.id.value] })
            }
            ExportFormat.JSON -> exportApi.toJson(bundle)
        }
    }

    /** Gathers repository data and assembles a deterministic export bundle. */
    private suspend fun assembleBundle(includeHighlights: Boolean = false): ResearchExportBundle =
        withContext(Dispatchers.IO) {
            val noteAnnotations = notebookRepository.query(ResearchFilter(), ResearchSortOrder.BY_DATE_DESC)
            val annotations = if (!includeHighlights) {
                noteAnnotations
            } else {
                val libraryDocs = documentRepository.observeLibrary(LibrarySort.TITLE_ASC).first()
                val docIds = (libraryDocs.map { it.id } + noteAnnotations.mapNotNull { it.documentId })
                    .distinctBy { it.value }
                val textMarks = docIds.flatMap { docId ->
                    annotationRepository.forDocument(docId, includeDeleted = false)
                        .filter { it.type.isTextMark && !it.isDeleted }
                }
                (noteAnnotations + textMarks).distinctBy { it.id.value }
            }
            val documentIds = annotations.mapNotNull { it.documentId }.distinctBy { it.value }
            val threads = documentIds.flatMap { commentThreadRepository.threadsForDocument(it) }
                .distinctBy { it.id.value }
            val relations = mutableListOf<AnnotationRelation>()
            for (annotation in annotations) {
                relations += linkRepository.relationsFor(RefType.ANNOTATION, annotation.id.value)
            }
            val maxRevByDoc = annotations.mapNotNull { ann -> ann.documentId?.let { it.value to ann.documentRevision } }
                .groupBy({ it.first }, { it.second })
                .mapValues { (_, list) -> list.maxOrNull() ?: 0 }
            val documents = documentIds.map { id ->
                BundleDocument(
                    documentId = id,
                    title = documentRepository.get(id).getOrNull()?.title ?: id.value,
                    documentRevision = maxRevByDoc[id.value] ?: 0,
                )
            }
            ResearchExportAssembler.assemble(
                annotations = annotations,
                commentThreads = threads,
                tags = tagRepository.all(),
                collections = collectionRepository.all(),
                relations = relations.distinctBy { it.id },
                documents = documents,
                exportedAt = timeProvider.nowMillis(),
                tagAssignments = annotations.flatMap { annotation ->
                    tagRepository.tagsFor(annotation.id).map { TagAssignment(annotation.id.value, it.id.value) }
                },
                collectionMemberships = annotations.flatMap { annotation ->
                    collectionRepository.collectionsFor(annotation.id)
                        .map { CollectionMembership(it.id.value, annotation.id.value) }
                },
                categories = notebookRepository.categories(),
            )
        }

    /**
     * Parses, validates, and atomically restores a JSON backup preserving original
     * IDs, tag assignments, collection memberships, comment threads/comments,
     * categories, relations, and FTS indexing.
     */
    internal suspend fun restoreFromJson(text: String, strings: AppStrings): RestoreReport =
        withContext(Dispatchers.IO) {
            when (val parsed = exportApi.parseBackup(text)) {
                is AppResult.Err -> RestoreReport(
                    0,
                    0,
                    listOf(parsed.error.toUserMessage(strings, strings.research.invalidBackupFile)),
                )
                is AppResult.Ok -> when (val converted = exportApi.toBundle(parsed.value)) {
                    is AppResult.Err -> RestoreReport(
                        0,
                        0,
                        listOf(converted.error.toUserMessage(strings, strings.research.invalidBackupContent)),
                    )
                    is AppResult.Ok -> {
                        val outcome = backupRestoreRepository.restore(converted.value.toCore())
                        RestoreReport(
                            importedCount = outcome.importedCount,
                            skippedCount = outcome.skippedCount,
                            errors = outcome.errors,
                        )
                    }
                }
            }
        }

    // ---- Phase 6.2: One-Click FSRS Card & Incremental Reading Bridge ---------

    fun createQuickFsrsCard(request: QuickCardRequest) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            when (val res = learningCaptureBridge.createQuickCard(request)) {
                is AppResult.Ok -> {
                    _uiState.update {
                        it.copy(
                            message = strings.learning.ecosystem.fsrsCardCreatedToast(res.value.cards.size),
                            quickCardAi = QuickCardAiUiState(),
                        )
                    }
                    // Refresh note detail so new DERIVED_FROM / LEARNING_NOTE link appears if open.
                    val sel = (_uiState.value.selection as? SelectionState.Detail)?.detail?.annotation?.id
                    if (sel != null) selectRow(sel)
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(message = res.error.toUserMessage(strings, strings.learning.common.msgNoteSaveFailed))
                }
            }
        }
    }

    fun previewAiCardProposals(sourceText: String, title: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(quickCardAi = QuickCardAiUiState(loading = true)) }
            val preview = learningCaptureBridge.previewAiProposals(
                sourceText = sourceText,
                title = title,
            )
            _uiState.update { it.copy(quickCardAi = QuickCardAiUiState(loading = false, preview = preview)) }
        }
    }

    fun confirmAiCardProposals(preview: AiCardSuggestionPreview, documentId: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(quickCardAi = it.quickCardAi.copy(loading = true, error = null)) }
            when (val res = learningCaptureBridge.requestAiProposals(preview, documentId, explicitConsent = true)) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(quickCardAi = QuickCardAiUiState(loading = false, result = res.value))
                }
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update {
                        it.copy(
                            quickCardAi = QuickCardAiUiState(
                                loading = false,
                                error = res.error.toUserMessage(strings, strings.annotate.operationFailed),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun dismissQuickCardAi() {
        _uiState.update { it.copy(quickCardAi = QuickCardAiUiState()) }
    }

    fun createCardsFromAiProposals(
        proposals: List<ProposedCardItem>,
        deckId: String?,
        seed: QuickFsrsCardSeed,
        provenance: LexicalProvenance.AiGenerated,
    ) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            when (
                val res = learningCaptureBridge.createCardsFromAiProposals(
                    proposals = proposals,
                    deckId = deckId,
                    documentId = seed.documentId,
                    documentTitle = seed.documentTitle,
                    pageIndex = seed.pageIndex,
                    sourceAnnotationId = seed.sourceAnnotationId,
                    sourceLanguage = "en",
                    targetLanguage = "en",
                    provenance = provenance,
                )
            ) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(
                        message = strings.learning.ecosystem.fsrsCardCreatedToast(res.value),
                        quickCardAi = QuickCardAiUiState(),
                    )
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(message = res.error.toUserMessage(strings, strings.learning.common.msgNoteSaveFailed))
                }
            }
        }
    }

    fun addNoteToIncrementalReading(detail: NoteDetail, excerptOverride: String? = null) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val excerpt = excerptOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: buildString {
                    val quote = detail.annotation.anchors.firstOrNull()?.selectedText.orEmpty().trim()
                    val body = detail.annotation.content.orEmpty().trim()
                    if (quote.isNotEmpty()) appendLine(quote)
                    if (body.isNotEmpty() && body != quote) append(body)
                }.trim()
            if (excerpt.isEmpty()) return@launch
            when (
                val res = learningCaptureBridge.addToIncrementalReading(
                    documentId = detail.annotation.documentId?.value,
                    documentTitle = detail.documentTitle,
                    annotationId = detail.annotation.id.value,
                    pageIndex = detail.pageIndex,
                    excerptText = excerpt,
                )
            ) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(message = strings.learning.ecosystem.addedToIncrementalReadingToast)
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(message = res.error.toUserMessage(strings, strings.annotate.operationFailed))
                }
            }
        }
    }

    // ---- Phase 8: Concepts & Multi-Document Comparison -----------------------

    fun refreshConcepts() {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = runCatching { conceptService.allConceptsWithOccurrences() }.getOrDefault(emptyList())
            _uiState.update { it.copy(concepts = loaded) }
        }
    }

    fun extractConceptsForDocument(documentId: String, useAi: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(extractingConcepts = true) }
            // Ensure local index exists before extracting concepts
            pdfFullTextSearchService.indexDocument(documentId)
            val res = conceptService.extractConceptsForDocument(
                documentId = documentId,
                useAiWhenAvailable = useAi,
                explicitConsent = useAi,
            )
            val refreshed = runCatching { conceptService.allConceptsWithOccurrences() }.getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    extractingConcepts = false,
                    concepts = refreshed,
                    message = when (res) {
                        is AppResult.Ok -> "Extracted ${res.value.size} concept(s)."
                        is AppResult.Err -> res.error.toString()
                    },
                )
            }
        }
    }

    fun confirmConcept(conceptId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            conceptService.confirmConcept(conceptId)
            val refreshed = conceptService.allConceptsWithOccurrences()
            _uiState.update { it.copy(concepts = refreshed) }
        }
    }

    fun rejectConcept(conceptId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            conceptService.rejectConcept(conceptId)
            val refreshed = conceptService.allConceptsWithOccurrences()
            _uiState.update { it.copy(concepts = refreshed) }
        }
    }

    fun toggleComparisonDocument(documentId: String) {
        _uiState.update { state ->
            val current = state.comparison.selectedDocumentIds
            val next = if (documentId in current) current - documentId else current + documentId
            state.copy(comparison = state.comparison.copy(selectedDocumentIds = next, error = null))
        }
    }

    fun runDocumentComparison() {
        val selectedIds = _uiState.value.comparison.selectedDocumentIds.toList()
        if (selectedIds.size < 2 || _uiState.value.comparison.loading) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(comparison = it.comparison.copy(loading = true, error = null)) }
            selectedIds.forEach { pdfFullTextSearchService.indexDocument(it) }
            when (val res = comparisonEngine.compareDocuments(selectedIds, explicitConsent = true)) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(comparison = it.comparison.copy(loading = false, report = res.value, error = null))
                }
                is AppResult.Err -> _uiState.update {
                    it.copy(comparison = it.comparison.copy(loading = false, error = res.error.toString()))
                }
            }
        }
    }

    fun clearComparisonReport() {
        _uiState.update { it.copy(comparison = it.comparison.copy(report = null, error = null)) }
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