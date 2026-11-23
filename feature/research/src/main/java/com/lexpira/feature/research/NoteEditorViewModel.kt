package com.lexpira.feature.research

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.graph.WikiLinkCandidate
import com.lexpira.core.annotation.graph.WikiLinkSync
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.FigureExcerpt
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.ResearchSortOrder
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.FigureExcerptRepository
import com.lexpira.core.annotation.repository.ResearchLinkRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * Editor session for one research note (document-anchored or standalone cross-document
 * [AnnotationType.SYNTHESIS_NOTE]).
 *
 * Supports rich academic Markdown + offline LaTeX math, academic note templates, local
 * figure excerpt embeds (`excerpt://<id>`), `[[wiki-link]]` autocomplete, and automatic
 * outgoing [RelationType.REFERENCES] synchronization on save.
 */
@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val annotationRepository: AnnotationRepository,
    private val tagRepository: TagRepository,
    private val collectionRepository: CollectionRepository,
    private val notebookRepository: ResearchNotebookRepository,
    private val linkRepository: ResearchLinkRepository,
    private val figureExcerptRepository: FigureExcerptRepository,
    private val documentRepository: DocumentRepository,
    private val exportApi: ResearchExportApi,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {

    sealed interface LoadState {
        data object Loading : LoadState
        data object Ready : LoadState
        data class Failed(val message: String) : LoadState
    }

    sealed interface SaveState {
        data object Idle : SaveState
        data object Saving : SaveState
        data class Saved(val savedAt: Long) : SaveState
        data class Failed(val message: String) : SaveState
    }

    data class UiState(
        val loadState: LoadState = LoadState.Loading,
        val saveState: SaveState = SaveState.Idle,
        val isStandaloneSynthesis: Boolean = false,
        val annotationId: String? = null,
        val text: String = "",
        val quote: String = "",
        val pageIndex: Int = 0,
        val documentTitle: String = "",
        val documentId: String = "",
        val createdAt: Long? = null,
        val noteType: NoteType = NoteType.GENERAL,
        val categoryId: String? = null,
        val tags: List<Tag> = emptyList(),
        val availableTags: List<Tag> = emptyList(),
        val collections: List<Collection> = emptyList(),
        val memberCollectionIds: Set<CollectionId> = emptySet(),
        val categories: List<NoteCategory> = emptyList(),
        val wikiLinkCandidates: List<WikiLinkCandidate> = emptyList(),
        val availableExcerpts: List<FigureExcerpt> = emptyList(),
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val shortCitation: String = "",
        val message: String? = null,
    ) {
        val excerptsById: Map<String, FigureExcerpt>
            get() = availableExcerpts.associateBy { it.id.value }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val history = EditHistory()
    private var initialized = false
    private var existingAnnotation: Annotation? = null
    private var autosaveJob: Job? = null

    /**
     * Loads (or starts) the editor session.
     * - When `annotationId == null` and `documentId.isBlank()`, starts a new standalone
     *   cross-document [AnnotationType.SYNTHESIS_NOTE] (`documentId = null`, anchorless).
     * - When `annotationId == null` and `documentId.isNotBlank()`, starts a new document-anchored note.
     */
    fun initialize(
        annotationId: String?,
        documentId: String,
        pageIndex: Int,
        initialQuote: String,
    ) {
        if (initialized) return
        initialized = true
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val storedDraftId: String? = savedStateHandle[KEY_DRAFT_ANNOTATION_ID]
            val effectiveId = annotationId?.takeIf { it.isNotBlank() } ?: storedDraftId
            val categories = withContext(Dispatchers.IO) { notebookRepository.categories() }
            val availableTags = withContext(Dispatchers.IO) { tagRepository.all() }
            val collections = withContext(Dispatchers.IO) { collectionRepository.all() }
            val excerpts = withContext(Dispatchers.IO) { figureExcerptRepository.all() }
            val candidates = loadWikiLinkCandidates(strings.research.workspace2.synthesisNoteBadge)

            if (effectiveId == null) {
                val isSynthesis = documentId.isBlank()
                if (isSynthesis) {
                    _uiState.update {
                        it.copy(
                            loadState = LoadState.Ready,
                            isStandaloneSynthesis = true,
                            documentTitle = strings.research.workspace2.standaloneSynthesisHeader,
                            documentId = "",
                            pageIndex = 0,
                            quote = "",
                            noteType = NoteType.SUMMARY,
                            categories = categories,
                            availableTags = availableTags,
                            collections = collections,
                            wikiLinkCandidates = candidates,
                            availableExcerpts = excerpts,
                            shortCitation = "",
                        )
                    }
                    return@launch
                }

                val documentTitle = withContext(Dispatchers.IO) {
                    documentRepository.get(DocumentId(documentId)).getOrNull()?.title ?: documentId
                }
                val reference = SourceReference(
                    documentId = DocumentId(documentId),
                    documentTitle = documentTitle,
                    originalFileName = null,
                    pageIndex = pageIndex,
                    quote = initialQuote,
                    documentRevision = 0,
                    anchorId = null,
                    sourceAuthor = null,
                    sourceMetadataUncertain = true,
                )
                _uiState.update {
                    it.copy(
                        loadState = LoadState.Ready,
                        isStandaloneSynthesis = false,
                        quote = initialQuote,
                        pageIndex = pageIndex,
                        documentTitle = documentTitle,
                        documentId = documentId,
                        categories = categories,
                        availableTags = availableTags,
                        collections = collections,
                        wikiLinkCandidates = candidates,
                        availableExcerpts = excerpts,
                        shortCitation = exportApi.formatShort(reference),
                    )
                }
                return@launch
            }

            when (val result = withContext(Dispatchers.IO) {
                annotationRepository.get(AnnotationId(effectiveId))
            }) {
                is AppResult.Err -> {
                    _uiState.update {
                        it.copy(loadState = LoadState.Failed(strings.research.couldNotLoadNote))
                    }
                }
                is AppResult.Ok -> {
                    val annotation = result.value
                    if (annotation == null) {
                        _uiState.update {
                            it.copy(loadState = LoadState.Failed(strings.research.noteNotFound))
                        }
                        return@launch
                    }
                    existingAnnotation = annotation
                    savedStateHandle[KEY_DRAFT_ANNOTATION_ID] = annotation.id.value
                    val anchor = annotation.anchors.firstOrNull()
                    val payload = annotation.payload as? AnnotationPayload.ResearchNote
                    val isStandalone = annotation.isStandaloneSynthesis
                    val annDocId = annotation.documentId
                    val resolvedDocumentId = if (isStandalone) "" else documentId.ifBlank { annDocId?.value.orEmpty() }
                    val resolvedDocumentTitle = when {
                        isStandalone -> strings.research.workspace2.standaloneSynthesisHeader
                        resolvedDocumentId.isNotBlank() -> withContext(Dispatchers.IO) {
                            documentRepository.get(DocumentId(resolvedDocumentId)).getOrNull()?.title
                                ?: resolvedDocumentId
                        }
                        else -> strings.research.workspace2.standaloneSynthesisHeader
                    }
                    val tags = withContext(Dispatchers.IO) { tagRepository.tagsFor(annotation.id) }
                    val memberships = withContext(Dispatchers.IO) {
                        collectionRepository.collectionsFor(annotation.id).map { it.id }.toSet()
                    }
                    val shortCitation = if (!isStandalone && annDocId != null) {
                        val reference = SourceReference(
                            documentId = annDocId,
                            documentTitle = resolvedDocumentTitle,
                            originalFileName = null,
                            pageIndex = anchor?.startPageIndex ?: 0,
                            quote = anchor?.selectedText.orEmpty(),
                            documentRevision = annotation.documentRevision,
                            anchorId = anchor?.id,
                            sourceAuthor = null,
                            sourceMetadataUncertain = true,
                        )
                        exportApi.formatShort(reference)
                    } else {
                        ""
                    }
                    _uiState.update {
                        it.copy(
                            loadState = LoadState.Ready,
                            isStandaloneSynthesis = isStandalone,
                            annotationId = annotation.id.value,
                            text = annotation.content.orEmpty(),
                            quote = anchor?.selectedText.orEmpty(),
                            pageIndex = anchor?.startPageIndex ?: pageIndex,
                            documentTitle = resolvedDocumentTitle,
                            documentId = resolvedDocumentId,
                            createdAt = annotation.createdAt,
                            noteType = payload?.noteType ?: NoteType.GENERAL,
                            categoryId = payload?.categoryId,
                            tags = tags,
                            categories = categories,
                            availableTags = availableTags,
                            collections = collections,
                            memberCollectionIds = memberships,
                            wikiLinkCandidates = candidates,
                            availableExcerpts = excerpts,
                            shortCitation = shortCitation,
                        )
                    }
                }
            }
        }
    }

    // ---- text editing ---------------------------------------------------------

    fun onTextChange(newText: String) {
        val oldText = _uiState.value.text
        if (newText == oldText) return
        history.recordEdit(oldText)
        _uiState.update { it.copy(text = newText, canUndo = history.canUndo, canRedo = history.canRedo) }
        scheduleAutosave()
    }

    fun toggleTaskAtLine(lineIndex: Int) {
        val toggled = RichAcademicMarkdownParser.toggleTaskAtLine(_uiState.value.text, lineIndex)
        onTextChange(toggled)
    }

    fun insertTemplate(template: AcademicNoteTemplate) {
        val current = _uiState.value.text
        val next = if (current.isBlank()) {
            template.markdownBody
        } else {
            "${current.trimEnd()}\n\n${template.markdownBody}"
        }
        onTextChange(next)
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(message = strings.research.workspace2.templateInserted(template.name)) }
        }
    }

    fun appendQuotedSnippet(snippet: String) {
        val trimmed = snippet.trim()
        if (trimmed.isEmpty()) return
        val current = _uiState.value.text
        val next = if (current.isBlank()) {
            trimmed
        } else {
            "${current.trimEnd()}\n\n$trimmed"
        }
        onTextChange(next)
    }

    fun resolveExcerptFile(excerpt: FigureExcerpt): File? =
        figureExcerptRepository.resolveImageFile(excerpt)

    fun refreshExcerpts() {
        viewModelScope.launch(Dispatchers.IO) {
            val excerpts = figureExcerptRepository.all()
            _uiState.update { it.copy(availableExcerpts = excerpts) }
        }
    }

    fun undo() {
        val restored = history.undo(_uiState.value.text) ?: return
        _uiState.update {
            it.copy(text = restored, canUndo = history.canUndo, canRedo = history.canRedo)
        }
        scheduleAutosave()
    }

    fun redo() {
        val restored = history.redo(_uiState.value.text) ?: return
        _uiState.update {
            it.copy(text = restored, canUndo = history.canUndo, canRedo = history.canRedo)
        }
        scheduleAutosave()
    }

    // ---- metadata -------------------------------------------------------------

    fun setNoteType(noteType: NoteType) {
        _uiState.update { it.copy(noteType = noteType) }
        saveNow()
    }

    fun setCategory(categoryId: String?) {
        _uiState.update { it.copy(categoryId = categoryId) }
        saveNow()
    }

    fun createTag(name: String, colorArgb: Long?) {
        viewModelScope.launch(Dispatchers.IO) {
            when (val created = tagRepository.create(name, colorArgb, timeProvider.nowMillis())) {
                is AppResult.Ok -> {
                    attachTagInternal(created.value.id)
                    reloadTaxonomy()
                }
                is AppResult.Err -> {
                    val twin = tagRepository.searchByName(name.trim()).firstOrNull()
                    if (twin != null) {
                        attachTagInternal(twin.id)
                    } else {
                        val strings = preferencesSource.currentStrings()
                        _uiState.update { it.copy(message = strings.research.couldNotCreateTag) }
                    }
                }
            }
        }
    }

    fun toggleTag(tagId: TagId) {
        viewModelScope.launch(Dispatchers.IO) {
            val attached = _uiState.value.tags.any { it.id == tagId }
            if (attached) {
                val id = currentAnnotationId() ?: return@launch
                when (tagRepository.detach(id, tagId)) {
                    is AppResult.Ok -> reloadMembership()
                    is AppResult.Err -> {
                        val strings = preferencesSource.currentStrings()
                        _uiState.update { it.copy(message = strings.research.couldNotRemoveTag) }
                    }
                }
            } else {
                attachTagInternal(tagId)
            }
        }
    }

    fun renameTag(tagId: TagId, newName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            when (tagRepository.rename(tagId, newName)) {
                is AppResult.Ok -> reloadTaxonomy()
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
                is AppResult.Ok -> reloadTaxonomy()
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
                is AppResult.Ok -> reloadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotDeleteTag) }
                }
            }
        }
    }

    fun createCollection(name: String, description: String?) {
        viewModelScope.launch(Dispatchers.IO) {
            when (collectionRepository.create(name, description, timeProvider.nowMillis())) {
                is AppResult.Ok -> reloadTaxonomy()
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
                is AppResult.Ok -> reloadTaxonomy()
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
                is AppResult.Ok -> reloadTaxonomy()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotDeleteCollection) }
                }
            }
        }
    }

    fun toggleCollection(collectionId: CollectionId) {
        viewModelScope.launch(Dispatchers.IO) {
            val id = currentAnnotationId()
            if (id == null) {
                val strings = preferencesSource.currentStrings()
                _uiState.update { it.copy(message = strings.research.writeBeforeCollection) }
                return@launch
            }
            val member = _uiState.value.memberCollectionIds.contains(collectionId)
            val result = if (member) {
                collectionRepository.removeNote(collectionId, id)
            } else {
                collectionRepository.addNote(collectionId, id)
            }
            when (result) {
                is AppResult.Ok -> reloadMembership()
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update { it.copy(message = strings.research.couldNotUpdateCollection) }
                }
            }
        }
    }

    // ---- persistence ----------------------------------------------------------

    fun saveNow() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch { persist() }
    }

    fun clearMessage() = _uiState.update { it.copy(message = null) }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(AUTOSAVE_DEBOUNCE_MS)
            persist()
        }
    }

    private suspend fun persist() {
        val state = _uiState.value
        if (existingAnnotation == null && state.text.isBlank() && state.quote.isBlank()) {
            _uiState.update { it.copy(saveState = SaveState.Idle) }
            return
        }
        _uiState.update { it.copy(saveState = SaveState.Saving) }
        val annotation = buildAnnotation(state)
        when (val result = withContext(Dispatchers.IO) { annotationRepository.upsert(annotation) }) {
            is AppResult.Ok -> {
                val saved = result.value
                existingAnnotation = saved
                savedStateHandle[KEY_DRAFT_ANNOTATION_ID] = saved.id.value
                withContext(Dispatchers.IO) {
                    syncOutgoingWikiLinks(saved.id.value, state.text, state.wikiLinkCandidates)
                }
                _uiState.update {
                    it.copy(
                        annotationId = saved.id.value,
                        saveState = SaveState.Saved(timeProvider.nowMillis()),
                        createdAt = saved.createdAt,
                    )
                }
            }
            is AppResult.Err -> {
                val strings = preferencesSource.currentStrings()
                _uiState.update {
                    it.copy(saveState = SaveState.Failed(strings.research.couldNotSaveNote))
                }
            }
        }
    }

    private suspend fun syncOutgoingWikiLinks(
        sourceAnnotationId: String,
        markdown: String,
        candidates: List<WikiLinkCandidate>,
    ) {
        val rawTargets = WikiLinkSync.extractTargets(markdown)
        val resolved = WikiLinkSync.resolveTargets(
            rawTargets = rawTargets,
            candidates = candidates,
            excludeAnnotationId = sourceAnnotationId,
        )
        val existing = linkRepository.relationsFor(RefType.ANNOTATION, sourceAnnotationId)
        val diff = WikiLinkSync.computeSyncDiff(sourceAnnotationId, resolved, existing)
        val now = timeProvider.nowMillis()
        for ((toType, toId) in diff.toAdd) {
            linkRepository.link(
                fromType = RefType.ANNOTATION,
                fromId = sourceAnnotationId,
                relation = RelationType.REFERENCES,
                toType = toType,
                toId = toId,
                createdAt = now,
            )
        }
        for (relId in diff.toRemoveRelationIds) {
            linkRepository.unlink(relId)
        }
    }

    private suspend fun loadWikiLinkCandidates(synthesisBadge: String): List<WikiLinkCandidate> =
        withContext(Dispatchers.IO) {
            val docs = documentRepository.observeLibrary(LibrarySort.TITLE_ASC).first()
            val docTitleById = docs.associate { it.id.value to it.title }
            val notes = notebookRepository.query(ResearchFilter(), ResearchSortOrder.BY_DATE_DESC)
            buildList {
                for (note in notes) {
                    val label = note.title?.takeIf { it.isNotBlank() }
                        ?: note.content?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(60)
                        ?: continue
                    val subtitle = note.documentId?.let { docTitleById[it.value] ?: it.value } ?: synthesisBadge
                    add(WikiLinkCandidate(RefType.ANNOTATION, note.id.value, label, subtitle))
                }
                for (doc in docs) {
                    add(WikiLinkCandidate(RefType.DOCUMENT, doc.id.value, doc.title, "PDF"))
                }
            }
        }

    private fun buildAnnotation(state: UiState): Annotation {
        val now = timeProvider.nowMillis()
        val existing = existingAnnotation
        if (existing != null) {
            val existingPayload = existing.payload as? AnnotationPayload.ResearchNote
            return existing.copy(
                title = NoteTitles.deriveTitle(state.text),
                content = state.text,
                payload = AnnotationPayload.ResearchNote(
                    noteType = state.noteType,
                    categoryId = state.categoryId,
                    isAiGenerated = existingPayload?.isAiGenerated ?: false,
                    aiProvenance = existingPayload?.aiProvenance,
                ),
                updatedAt = now,
            )
        }
        val draftId = savedStateHandle.get<String>(KEY_DRAFT_ANNOTATION_ID)
        if (state.isStandaloneSynthesis || state.documentId.isBlank()) {
            return Annotation(
                id = AnnotationId(draftId ?: UUID.randomUUID().toString()),
                documentId = null,
                documentRevision = 0,
                type = AnnotationType.SYNTHESIS_NOTE,
                anchors = emptyList(),
                authorLocalId = LOCAL_AUTHOR_ID,
                colorArgb = DEFAULT_NOTE_COLOR_ARGB,
                opacity = 1f,
                title = NoteTitles.deriveTitle(state.text),
                content = state.text,
                payload = AnnotationPayload.ResearchNote(
                    noteType = state.noteType,
                    categoryId = state.categoryId,
                    isAiGenerated = false,
                ),
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
            )
        }

        val documentId = DocumentId(state.documentId)
        val quote = state.quote
        val anchor = DocumentTextAnchor(
            id = AnchorId(UUID.randomUUID().toString()),
            documentId = documentId,
            documentRevision = 0,
            startPageIndex = state.pageIndex,
            endPageIndex = state.pageIndex,
            selectedText = quote,
            exactTextHash = AnchorHashing.sha256Hex(quote),
            prefixText = "",
            suffixText = "",
            startTextOffset = 0,
            endTextOffset = quote.length,
            pageGeometry = emptyList(),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
            extractionVersion = 1,
            createdAt = now,
            updatedAt = now,
        )
        val type = if (quote.isNotBlank()) {
            AnnotationType.PARAGRAPH_COMMENT
        } else {
            AnnotationType.RESEARCH_REFERENCE
        }
        return Annotation(
            id = AnnotationId(draftId ?: UUID.randomUUID().toString()),
            documentId = documentId,
            documentRevision = 0,
            type = type,
            anchors = listOf(anchor),
            authorLocalId = LOCAL_AUTHOR_ID,
            colorArgb = DEFAULT_NOTE_COLOR_ARGB,
            opacity = 1f,
            title = NoteTitles.deriveTitle(state.text),
            content = state.text,
            payload = AnnotationPayload.ResearchNote(
                noteType = state.noteType,
                categoryId = state.categoryId,
                isAiGenerated = false,
            ),
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
    }

    private suspend fun currentAnnotationId(): AnnotationId? =
        existingAnnotation?.id
            ?: savedStateHandle.get<String>(KEY_DRAFT_ANNOTATION_ID)?.let { AnnotationId(it) }
            ?: run {
                persist()
                existingAnnotation?.id
            }

    private suspend fun attachTagInternal(tagId: TagId) {
        val id = currentAnnotationId()
        if (id == null) {
            val strings = preferencesSource.currentStrings()
            _uiState.update { it.copy(message = strings.research.writeBeforeTag) }
            return
        }
        when (tagRepository.attach(id, tagId)) {
            is AppResult.Ok -> reloadMembership()
            is AppResult.Err -> {
                val strings = preferencesSource.currentStrings()
                _uiState.update { it.copy(message = strings.research.couldNotAttachTag) }
            }
        }
    }

    private suspend fun reloadTaxonomy() {
        val tags = withContext(Dispatchers.IO) { tagRepository.all() }
        val collections = withContext(Dispatchers.IO) { collectionRepository.all() }
        _uiState.update { it.copy(availableTags = tags, collections = collections) }
        reloadMembership()
    }

    private suspend fun reloadMembership() {
        val id = existingAnnotation?.id ?: return
        val tags = withContext(Dispatchers.IO) { tagRepository.tagsFor(id) }
        val memberships = withContext(Dispatchers.IO) {
            collectionRepository.collectionsFor(id).map { it.id }.toSet()
        }
        _uiState.update { it.copy(tags = tags, memberCollectionIds = memberships) }
    }

    companion object {
        const val AUTOSAVE_DEBOUNCE_MS: Long = 1_000L
        const val KEY_DRAFT_ANNOTATION_ID: String = "draftAnnotationId"
        private const val LOCAL_AUTHOR_ID: String = "local"
        const val DEFAULT_NOTE_COLOR_ARGB: Long = 0xFF1B2A4A
    }
}
