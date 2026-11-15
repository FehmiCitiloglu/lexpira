package com.lexpira.feature.research

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Collection
import com.lexpira.core.annotation.model.CollectionId
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteCategory
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CollectionRepository
import com.lexpira.core.annotation.repository.ResearchNotebookRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.currentStrings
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * Editor session for one research note (new or existing).
 *
 * Creation rules (frozen):
 * - Annotation type is [AnnotationType.RESEARCH_REFERENCE], or
 *   [AnnotationType.PARAGRAPH_COMMENT] when the editor was opened from a source
 *   quote (a non-blank `initialQuote`) — i.e. the note comments on a quoted
 *   passage rather than standing alone.
 * - Payload is [AnnotationPayload.ResearchNote] with `isAiGenerated = false`.
 * - Exactly one [DocumentTextAnchor] is built from the page index and quote:
 *   offsets `0..quote.length`, no page geometry (quads), `USER_SELECTED_REGION`
 *   extraction, and `exactTextHash` = the lowercase hex SHA-256 of the quote's
 *   UTF-8 bytes (see [AnchorHashing]) — not a placeholder.
 * - `content` is the editor text; `title` is derived by [NoteTitles.deriveTitle]
 *   (first line, trimmed to 80 chars).
 *
 * Editing an existing note never touches its anchors — only content/title/payload
 * change. Autosave debounces 1s and persists through
 * [AnnotationRepository.upsert]; the generated draft id is kept in
 * [SavedStateHandle] so process death never forks a duplicate note.
 */
@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val annotationRepository: AnnotationRepository,
    private val tagRepository: TagRepository,
    private val collectionRepository: CollectionRepository,
    private val notebookRepository: ResearchNotebookRepository,
    private val documentRepository: DocumentRepository,
    private val exportApi: ResearchExportApi,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {

    /** Load state of the edited note. */
    sealed interface LoadState {
        data object Loading : LoadState
        data object Ready : LoadState
        data class Failed(val message: String) : LoadState
    }

    /** Save-completion state surfaced next to the Save button. */
    sealed interface SaveState {
        data object Idle : SaveState
        data object Saving : SaveState
        data class Saved(val savedAt: Long) : SaveState
        data class Failed(val message: String) : SaveState
    }

    data class UiState(
        val loadState: LoadState = LoadState.Loading,
        val saveState: SaveState = SaveState.Idle,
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
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val shortCitation: String = "",
        val message: String? = null,
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val history = EditHistory()
    private var initialized = false
    private var existingAnnotation: Annotation? = null
    private var autosaveJob: Job? = null

    /**
     * Loads (or starts) the editor session. Idempotent; called from the screen
     * with its nav arguments. `annotationId == null` starts a new note anchored to
     * `initialQuote` on `pageIndex` (0-based).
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
            val documentTitle = withContext(Dispatchers.IO) {
                documentRepository.get(DocumentId(documentId)).getOrNull()?.title
                    ?: documentId
            }
            val storedDraftId: String? = savedStateHandle[KEY_DRAFT_ANNOTATION_ID]
            val effectiveId = annotationId ?: storedDraftId
            val categories = withContext(Dispatchers.IO) { notebookRepository.categories() }
            val availableTags = withContext(Dispatchers.IO) { tagRepository.all() }
            val collections = withContext(Dispatchers.IO) { collectionRepository.all() }

            if (effectiveId == null) {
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
                        quote = initialQuote,
                        pageIndex = pageIndex,
                        documentTitle = documentTitle,
                        documentId = documentId,
                        categories = categories,
                        availableTags = availableTags,
                        collections = collections,
                        shortCitation = exportApi.formatShort(reference),
                    )
                }
                return@launch
            }

            when (val result = withContext(Dispatchers.IO) {
                annotationRepository.get(AnnotationId(effectiveId))
            }) {
                is AppResult.Err -> {
                    val strings = preferencesSource.currentStrings()
                    _uiState.update {
                        it.copy(loadState = LoadState.Failed(strings.research.couldNotLoadNote))
                    }
                }
                is AppResult.Ok -> {
                    val annotation = result.value
                    if (annotation == null) {
                        val strings = preferencesSource.currentStrings()
                        _uiState.update {
                            it.copy(loadState = LoadState.Failed(strings.research.noteNotFound))
                        }
                        return@launch
                    }
                    existingAnnotation = annotation
                    savedStateHandle[KEY_DRAFT_ANNOTATION_ID] = annotation.id.value
                    val anchor = annotation.anchors.firstOrNull()
                    val payload = annotation.payload as? AnnotationPayload.ResearchNote
                    val resolvedDocumentId = documentId.ifBlank { annotation.documentId.value }
                    val resolvedDocumentTitle = if (documentId.isNotBlank()) {
                        documentTitle
                    } else {
                        withContext(Dispatchers.IO) {
                            documentRepository.get(annotation.documentId).getOrNull()?.title
                                ?: annotation.documentId.value
                        }
                    }
                    val tags = withContext(Dispatchers.IO) { tagRepository.tagsFor(annotation.id) }
                    val memberships = withContext(Dispatchers.IO) {
                        collectionRepository.collectionsFor(annotation.id).map { it.id }.toSet()
                    }
                    val reference = SourceReference(
                        documentId = annotation.documentId,
                        documentTitle = resolvedDocumentTitle,
                        originalFileName = null,
                        pageIndex = anchor?.startPageIndex ?: 0,
                        quote = anchor?.selectedText.orEmpty(),
                        documentRevision = annotation.documentRevision,
                        anchorId = anchor?.id,
                        sourceAuthor = null,
                        sourceMetadataUncertain = true,
                    )
                    _uiState.update {
                        it.copy(
                            loadState = LoadState.Ready,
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
                            shortCitation = exportApi.formatShort(reference),
                        )
                    }
                }
            }
        }
    }

    // ---- text editing ---------------------------------------------------------

    /** Records the edit for undo/redo and schedules the 1s-debounced autosave. */
    fun onTextChange(newText: String) {
        val oldText = _uiState.value.text
        if (newText == oldText) return
        history.recordEdit(oldText)
        _uiState.update { it.copy(text = newText, canUndo = history.canUndo, canRedo = history.canRedo) }
        scheduleAutosave()
    }

    /** Local undo (toolbar button or Ctrl+Z). */
    fun undo() {
        val restored = history.undo(_uiState.value.text) ?: return
        _uiState.update {
            it.copy(text = restored, canUndo = history.canUndo, canRedo = history.canRedo)
        }
        scheduleAutosave()
    }

    /** Local redo (toolbar button or Ctrl+Shift+Z / Ctrl+Y). */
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
                    // Repository dedups normalized names; attach the existing twin.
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

    /** Explicit Save button: persist immediately. */
    fun saveNow() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch { persist() }
    }

    /** Clears the transient toast/snackbar message. */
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
        // A brand-new empty note (no body, no quote) is not persisted yet.
        if (existingAnnotation == null && state.text.isBlank() && state.quote.isBlank()) {
            _uiState.update { it.copy(saveState = SaveState.Idle) }
            return
        }
        _uiState.update { it.copy(saveState = SaveState.Saving) }
        val annotation = buildAnnotation(state)
        when (val result = withContext(Dispatchers.IO) { annotationRepository.upsert(annotation) }) {
            is AppResult.Ok -> {
                existingAnnotation = result.value
                savedStateHandle[KEY_DRAFT_ANNOTATION_ID] = result.value.id.value
                _uiState.update {
                    it.copy(
                        saveState = SaveState.Saved(timeProvider.nowMillis()),
                        createdAt = result.value.createdAt,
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

    /**
     * Builds the annotation to persist. Existing notes keep their id, type,
     * anchors and createdAt — editing content never touches anchoring. New notes
     * follow the creation rules documented on this class.
     */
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
        val draftId = savedStateHandle.get<String>(KEY_DRAFT_ANNOTATION_ID)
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
                // Persist a draft now so membership changes have a target.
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
        /** Autosave debounce; also the "quiet period" before a save runs. */
        const val AUTOSAVE_DEBOUNCE_MS: Long = 1_000L

        /** SavedStateHandle key protecting the draft note id across process death. */
        const val KEY_DRAFT_ANNOTATION_ID: String = "draftAnnotationId"

        private const val LOCAL_AUTHOR_ID: String = "local"

        /** Neutral note color (the annotate module's dark slate swatch). */
        const val DEFAULT_NOTE_COLOR_ARGB: Long = 0xFF1B2A4A
    }
}