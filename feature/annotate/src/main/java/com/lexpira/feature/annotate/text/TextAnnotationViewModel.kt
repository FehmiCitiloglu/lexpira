package com.lexpira.feature.annotate.text

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.AnchorResolver
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.history.AnnotationCommand
import com.lexpira.core.annotation.history.AnnotationHistoryManager
import com.lexpira.core.annotation.history.AttachTagCommand
import com.lexpira.core.annotation.history.ChangeHighlightColorCommand
import com.lexpira.core.annotation.history.CompositeAnnotationCommand
import com.lexpira.core.annotation.history.CreateAnnotationCommand
import com.lexpira.core.annotation.history.CreateCommentCommand
import com.lexpira.core.annotation.history.DeleteAnnotationCommand
import com.lexpira.core.annotation.history.DeleteCommentCommand
import com.lexpira.core.annotation.history.DetachTagCommand
import com.lexpira.core.annotation.history.EditCommentCommand
import com.lexpira.core.annotation.history.MoveOrReanchorNoteCommand
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.AnchorStatus
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.CommentThread
import com.lexpira.core.annotation.model.DocumentFingerprint
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.HighlightSemantic
import com.lexpira.core.annotation.model.PageTextSnapshot
import com.lexpira.core.annotation.model.Tag
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.annotation.repository.CommentThreadRepository
import com.lexpira.core.annotation.repository.TagRepository
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AnnotateStrings
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.DefaultEnglishPreferenceSource
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.text.PdfTextCleaner
import com.lexpira.core.document.DocumentId
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/**
 * Text-annotation controller for the reader: captures engine text selections,
 * builds semantic anchors, creates highlights / comments / margin notes through the
 * reversible command history, and exposes the per-page annotation state that the
 * highlight overlay, comment indicators and margin panel render.
 *
 * Input ownership: this ViewModel NEVER handles ink — it only reacts to text
 * selections reported by the PDF engine, so the S Pen state machine keeps full
 * authority over drawing/erasing/lasso.
 */
@HiltViewModel
class TextAnnotationViewModel @Inject constructor(
    private val annotationRepository: AnnotationRepository,
    private val commentThreadRepository: CommentThreadRepository,
    private val tagRepository: TagRepository,
    private val timeProvider: TimeProvider,
    private val preferencesSource: UserPreferenceSource,
) : ViewModel() {

    constructor(
        annotationRepository: AnnotationRepository,
        commentThreadRepository: CommentThreadRepository,
        tagRepository: TagRepository,
        timeProvider: TimeProvider,
    ) : this(
        annotationRepository = annotationRepository,
        commentThreadRepository = commentThreadRepository,
        tagRepository = tagRepository,
        timeProvider = timeProvider,
        preferencesSource = DefaultEnglishPreferenceSource,
    )

    /** A text selection captured from the PDF engine, with page-space geometry. */
    data class SelectionSnapshot(
        val text: String,
        /** (pageIndex, quads in PDF page points) per selected region. */
        val regions: List<SelectionRegion>,
        val anchor: DocumentTextAnchor?,
    )

    data class SelectionRegion(
        val pageIndex: Int,
        val quads: List<TextQuad>,
    )

    data class UiState(
        val annotations: List<Annotation> = emptyList(),
        val threads: List<CommentThread> = emptyList(),
        val tags: List<Tag> = emptyList(),
        val tagsByAnnotationId: Map<String, Set<String>> = emptyMap(),
        val anchorStatuses: Map<String, AnchorStatus> = emptyMap(),
        val selection: SelectionSnapshot? = null,
        val isExpandingSelection: Boolean = false,
        val activeThreadId: String? = null,
        val message: String? = null,
        val messageActionIsNotebook: Boolean = false,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
    ) {
        fun marksForPage(pageIndex: Int): List<Annotation> = annotations.filter { annotation ->
            annotation.hasVisibleTextMark() && annotation.anchors.any {
                it.startPageIndex <= pageIndex && it.endPageIndex >= pageIndex
            }
        }

        fun marginNotesForPage(pageIndex: Int): List<Annotation> = annotations.filter { annotation ->
            annotation.type == AnnotationType.MARGIN_NOTE &&
                annotation.anchors.any { it.startPageIndex <= pageIndex && it.endPageIndex >= pageIndex }
        }

        fun commentIndicatorsForPage(pageIndex: Int): List<Annotation> = annotations.filter { annotation ->
            (annotation.type == AnnotationType.PARAGRAPH_COMMENT ||
                annotation.type == AnnotationType.TEXT_COMMENT ||
                annotation.type == AnnotationType.MARGIN_NOTE ||
                annotation.type == AnnotationType.RESEARCH_REFERENCE) &&
                annotation.anchors.any { it.startPageIndex <= pageIndex && it.endPageIndex >= pageIndex }
        }
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    @Volatile
    private var cachedStrings: AppStrings = AppStrings.en

    init {
        viewModelScope.launch {
            preferencesSource.preferences.collect { prefs ->
                cachedStrings = AppStrings.forLanguage(prefs.appLanguage)
            }
        }
    }

    private val history = AnnotationHistoryManager()
    private val anchorResolver = AnchorResolver()
    private val anchorBuilder = AnchorBuilder(
        idFactory = { "anchor-${UUID.randomUUID()}" },
        timeProvider = { timeProvider.nowMillis() },
    )

    private var documentId: String? = null
    private var documentRevision: Int = 0
    private var observeJob: Job? = null
    private var verifyAnchorsJob: Job? = null
    private var captureJob: Job? = null
    private var expandJob: Job? = null
    private var rangeDragJob: Job? = null
    @Volatile
    private var latestRangeDragRequest: Pair<suspend () -> Pair<String, List<SelectionRegion>>?, suspend (Int) -> String?>? = null
    private var selectionGeneration: Long = 0L

    fun onDocumentOpened(documentId: String, documentRevision: Int = 0) {
        if (this.documentId == documentId) return
        this.documentId = documentId
        this.documentRevision = documentRevision
        history.clear()
        captureJob?.cancel()
        expandJob?.cancel()
        rangeDragJob?.cancel()
        latestRangeDragRequest = null
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            val id = DocumentId(documentId)
            launch {
                annotationRepository.observeDocument(id).collect { annotations ->
                    val tagMap = annotations.associate { ann ->
                        ann.id.value to tagRepository.tagsFor(ann.id).map { it.id.value }.toSet()
                    }
                    _uiState.update { it.copy(annotations = annotations, tagsByAnnotationId = tagMap) }
                }
            }
            launch {
                commentThreadRepository.observeDocument(id).collect { threads ->
                    _uiState.update { it.copy(threads = threads) }
                }
            }
            launch {
                tagRepository.observeAll().collect { tags ->
                    _uiState.update { it.copy(tags = tags) }
                }
            }
        }
    }

    // ---- selection -------------------------------------------------------------

    /**
     * Builds a semantic anchor for the current engine selection. Called with the
     * engine's selected text + per-region page rects and the page-text lookups the
     * reader already owns; returns null when the engine gave no usable geometry.
     */
    fun captureSelection(
        text: String,
        regions: List<SelectionRegion>,
        pageTextProvider: suspend (Int) -> String?,
    ) {
        val trimmed = PdfTextCleaner.cleanExtractedText(text, preserveParagraphBreaks = true)
        val sortedRegions = regions.sortedBy { it.pageIndex }
        if (trimmed.isEmpty() || sortedRegions.isEmpty()) {
            clearSelection()
            return
        }
        val token = ++selectionGeneration
        captureJob?.cancel()
        captureJob = viewModelScope.launch {
            val snapshot = buildSelectionSnapshot(trimmed, sortedRegions, pageTextProvider)
            if (token != selectionGeneration) return@launch
            _uiState.update { it.copy(selection = snapshot, isExpandingSelection = false) }
        }
    }

    /**
     * Coalesced latest-wins selection range update for live teardrop-handle or
     * stylus range dragging so 120Hz input never queues stale IPC selection requests.
     */
    fun updateSelectionRangeCoalesced(
        resolver: suspend () -> Pair<String, List<SelectionRegion>>?,
        pageTextProvider: suspend (Int) -> String?,
    ) {
        val token = selectionGeneration
        latestRangeDragRequest = resolver to pageTextProvider
        if (rangeDragJob?.isActive == true) return
        rangeDragJob = viewModelScope.launch {
            while (token == selectionGeneration) {
                val req = latestRangeDragRequest ?: break
                latestRangeDragRequest = null
                val resolved = req.first.invoke()
                if (token != selectionGeneration) break
                if (resolved != null) {
                    val trimmed = PdfTextCleaner.cleanExtractedText(
                        raw = resolved.first,
                        preserveParagraphBreaks = true,
                    )
                    val sorted = resolved.second.sortedBy { it.pageIndex }
                    if (trimmed.isNotEmpty() && sorted.isNotEmpty()) {
                        val snapshot = buildSelectionSnapshot(trimmed, sorted, req.second)
                        if (token == selectionGeneration) {
                            _uiState.update { it.copy(selection = snapshot) }
                        }
                    }
                }
            }
        }
    }

    /**
     * Expands the current selection asynchronously (next word / sentence / paragraph)
     * without losing existing geometry if expansion cannot resolve.
     */
    fun expandSelection(
        expandBlock: suspend (SelectionSnapshot) -> Pair<String, List<SelectionRegion>>?,
        pageTextProvider: suspend (Int) -> String?,
    ) {
        val current = _uiState.value.selection ?: return
        val token = ++selectionGeneration
        captureJob?.cancel()
        expandJob?.cancel()
        _uiState.update { it.copy(isExpandingSelection = true) }
        expandJob = viewModelScope.launch {
            try {
                val expanded = expandBlock(current)
                if (token != selectionGeneration || expanded == null) return@launch
                val trimmed = PdfTextCleaner.cleanExtractedText(
                    raw = expanded.first,
                    preserveParagraphBreaks = true,
                )
                val sorted = expanded.second.sortedBy { it.pageIndex }
                if (trimmed.isEmpty() || sorted.isEmpty()) return@launch
                val snapshot = buildSelectionSnapshot(trimmed, sorted, pageTextProvider)
                if (token != selectionGeneration) return@launch
                _uiState.update { it.copy(selection = snapshot) }
            } finally {
                if (token == selectionGeneration) {
                    _uiState.update { it.copy(isExpandingSelection = false) }
                }
            }
        }
    }

    private suspend fun buildSelectionSnapshot(
        trimmed: String,
        regions: List<SelectionRegion>,
        pageTextProvider: suspend (Int) -> String?,
    ): SelectionSnapshot {
        val segments = withContext(Dispatchers.Default) {
            regions.map { region ->
                val rawPageText = pageTextProvider(region.pageIndex)
                val pageText = rawPageText?.let {
                    PdfTextCleaner.cleanExtractedText(it, preserveParagraphBreaks = true)
                } ?: trimmed
                val matchRange = PdfTextCleaner.locateMatchRange(pageText, trimmed)
                if (matchRange != null) {
                    val start = matchRange.first
                    val end = matchRange.last + 1
                    SelectedPageSegment(
                        pageIndex = region.pageIndex,
                        pageText = pageText,
                        startOffset = start,
                        endOffset = end,
                        quads = region.quads,
                        prefixText = pageText.substring(
                            (start - DocumentTextAnchor.CONTEXT_CHARS).coerceAtLeast(0),
                            start,
                        ),
                        suffixText = pageText.substring(
                            end,
                            (end + DocumentTextAnchor.CONTEXT_CHARS)
                                .coerceAtMost(pageText.length),
                        ),
                    )
                } else {
                    // Offsets unknown (engine tokenization differs): anchor on the
                    // selection text itself; resolution re-binds it by quote.
                    SelectedPageSegment(
                        pageIndex = region.pageIndex,
                        pageText = trimmed,
                        startOffset = 0,
                        endOffset = trimmed.length,
                        quads = region.quads,
                        prefixText = "",
                        suffixText = "",
                    )
                }
            }
        }
        val anchor = runCatching {
            anchorBuilder.build(
                documentId = DocumentId(documentId ?: return@runCatching null),
                documentRevision = documentRevision,
                segments = segments,
                extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
            )
        }.getOrNull()
        return SelectionSnapshot(trimmed, regions, anchor)
    }

    fun clearSelection() {
        ++selectionGeneration
        captureJob?.cancel()
        expandJob?.cancel()
        rangeDragJob?.cancel()
        latestRangeDragRequest = null
        _uiState.update { it.copy(selection = null, isExpandingSelection = false) }
    }

    // ---- create operations -----------------------------------------------------

    /** Highlights the current selection (TEXT_HIGHLIGHT with semantic color). */
    fun highlightSelection(semantic: HighlightSemantic, colorArgb: Long? = null) {
        createFromSelection(
            type = AnnotationType.TEXT_HIGHLIGHT,
            content = null,
            payload = AnnotationPayload.TextMark(semantic = semantic, colorArgbOverride = colorArgb),
            colorArgb = colorArgb ?: semantic.defaultArgb,
            labelSelector = { it.labelHighlight },
        )
    }

    fun underlineSelection(colorArgb: Long = 0xFF333333) {
        val custom = colorArgb != 0xFF333333L
        createFromSelection(
            type = AnnotationType.TEXT_UNDERLINE,
            content = null,
            payload = AnnotationPayload.TextMark(
                semantic = HighlightSemantic.CUSTOM,
                colorArgbOverride = if (custom) colorArgb else null,
            ),
            colorArgb = colorArgb,
            labelSelector = { it.underline },
        )
    }

    fun strikeThroughSelection(colorArgb: Long = 0xFF333333) {
        val custom = colorArgb != 0xFF333333L
        createFromSelection(
            type = AnnotationType.TEXT_STRIKETHROUGH,
            content = null,
            payload = AnnotationPayload.TextMark(
                semantic = HighlightSemantic.CUSTOM,
                colorArgbOverride = if (custom) colorArgb else null,
            ),
            colorArgb = colorArgb,
            labelSelector = { it.strikethrough },
        )
    }

    /** Creates a paragraph comment on the current selection (content filled later). */
    fun commentSelection(body: String, onDone: (AnnotationId) -> Unit = {}) {
        val selection = _uiState.value.selection ?: return
        val annotationId = AnnotationId("ann-${UUID.randomUUID()}")
        val docId = documentId ?: return
        val anchor = selection.anchor?.reboundTo(docId) ?: return
        val now = timeProvider.nowMillis()
        val annotation = Annotation(
            id = annotationId,
            documentId = DocumentId(docId),
            documentRevision = documentRevision,
            type = AnnotationType.PARAGRAPH_COMMENT,
            anchors = listOf(anchor),
            authorLocalId = LOCAL_AUTHOR,
            colorArgb = 0xFF66B2FF,
            opacity = 1f,
            title = null,
            content = body,
            payload = AnnotationPayload.ResearchNote(),
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        viewModelScope.launch {
            perform(CreateAnnotationCommand(annotationRepository, annotation)) {
                perform(
                    CreateCommentCommand(
                        threadRepository = commentThreadRepository,
                        annotationId = annotationId,
                        draft = CommentDraft(body = body, createdAt = now),
                        deletedAt = now,
                        onCreated = { threadId -> _uiState.update { it.copy(activeThreadId = threadId) } },
                    )
                )
                onDone(annotationId)
            }
        }
    }

    /** Creates a margin note beside the selected passage. */
    fun marginNoteSelection(body: String, category: String? = null, colorArgb: Long = 0xFFFFA45C) {
        createFromSelection(
            type = AnnotationType.MARGIN_NOTE,
            content = body,
            payload = AnnotationPayload.MarginNote(),
            colorArgb = colorArgb,
            labelSelector = { it.labelMarginNote },
        )
    }

    /** Creates a research note attached to the selection (also used by toolbar capture). */
    fun researchNoteSelection(
        body: String,
        title: String?,
        isAiGenerated: Boolean = false,
        aiProvenance: String? = null,
        onDone: (AnnotationId) -> Unit = {},
    ) {
        createFromSelection(
            type = AnnotationType.RESEARCH_REFERENCE,
            content = body,
            payload = AnnotationPayload.ResearchNote(isAiGenerated = isAiGenerated, aiProvenance = aiProvenance),
            colorArgb = RESEARCH_NOTE_COLOR_ARGB,
            labelSelector = { it.labelResearchNote },
            title = title,
            onDone = onDone,
        )
    }

    /**
     * Persists a research note using an explicitly captured [anchor], falling back
     * to the active selection anchor or a quote-only anchor on [fallbackPageIndex]
     * when the selection was dismissed before saving (e.g. EVREN explanation or hover).
     */
    fun saveResearchNote(
        body: String,
        title: String?,
        anchor: DocumentTextAnchor? = null,
        fallbackQuote: String? = null,
        fallbackPageIndex: Int = 0,
        isAiGenerated: Boolean = false,
        aiProvenance: String? = null,
        clearActiveSelection: Boolean = false,
        onResult: (Boolean) -> Unit = {},
    ) {
        val docId = documentId
        if (docId == null) {
            _uiState.update {
                it.copy(
                    message = cachedStrings.annotate.cannotSaveNoteUnloaded,
                    messageActionIsNotebook = false,
                )
            }
            onResult(false)
            return
        }
        val resolvedAnchor = resolveResearchAnchor(
            docId = docId,
            explicitAnchor = anchor,
            selectionAnchor = _uiState.value.selection?.anchor,
            fallbackQuote = fallbackQuote,
            fallbackPageIndex = fallbackPageIndex,
        )
        val now = timeProvider.nowMillis()
        val annotation = Annotation(
            id = AnnotationId("ann-${UUID.randomUUID()}"),
            documentId = DocumentId(docId),
            documentRevision = documentRevision,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOfNotNull(resolvedAnchor),
            authorLocalId = LOCAL_AUTHOR,
            colorArgb = RESEARCH_NOTE_COLOR_ARGB,
            opacity = 1f,
            title = title,
            content = body,
            payload = AnnotationPayload.ResearchNote(
                isAiGenerated = isAiGenerated,
                aiProvenance = aiProvenance,
            ),
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        viewModelScope.launch {
            val savedMsg = preferencesSource.currentStrings().annotate.researchNoteSaved
            val saved = perform(CreateAnnotationCommand(annotationRepository, annotation)) {
                _uiState.update { state ->
                    state.copy(
                        selection = if (clearActiveSelection) null else state.selection,
                        message = savedMsg,
                        messageActionIsNotebook = true,
                    )
                }
            }
            onResult(saved)
        }
    }

    private fun resolveResearchAnchor(
        docId: String,
        explicitAnchor: DocumentTextAnchor?,
        selectionAnchor: DocumentTextAnchor?,
        fallbackQuote: String?,
        fallbackPageIndex: Int,
    ): DocumentTextAnchor? {
        val existing = explicitAnchor ?: selectionAnchor
        if (existing != null) {
            return existing.reboundTo(docId)
        }
        val quote = fallbackQuote?.trim().orEmpty()
        if (quote.isEmpty()) return null
        return anchorBuilder.build(
            documentId = DocumentId(docId),
            documentRevision = documentRevision,
            segments = listOf(
                SelectedPageSegment(
                    pageIndex = fallbackPageIndex.coerceAtLeast(0),
                    pageText = quote,
                    startOffset = 0,
                    endOffset = quote.length,
                    quads = emptyList(),
                    prefixText = "",
                    suffixText = "",
                ),
            ),
            extractionMethod = ExtractionMethod.USER_SELECTED_REGION,
        )
    }

    // Assign a fresh AnchorId so reusing a captured selection anchor never overwrites rows in text_anchors.
    private fun DocumentTextAnchor.reboundTo(docId: String): DocumentTextAnchor = copy(
        id = AnchorId("anchor-${UUID.randomUUID()}"),
        documentId = DocumentId(docId),
    )

    private fun createFromSelection(
        type: AnnotationType,
        content: String?,
        payload: AnnotationPayload,
        colorArgb: Long,
        labelSelector: (AnnotateStrings) -> String = { it.labelCreateAnnotation },
        title: String? = null,
        onDone: (AnnotationId) -> Unit = {},
    ) {
        val selection = _uiState.value.selection ?: return
        val docId = documentId ?: return
        val anchor = selection.anchor?.reboundTo(docId) ?: return
        val now = timeProvider.nowMillis()
        val annotation = Annotation(
            id = AnnotationId("ann-${UUID.randomUUID()}"),
            documentId = DocumentId(docId),
            documentRevision = documentRevision,
            type = type,
            anchors = listOf(anchor),
            authorLocalId = LOCAL_AUTHOR,
            colorArgb = colorArgb,
            opacity = 1f,
            title = title,
            content = content,
            payload = payload,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings().annotate
            perform(CreateAnnotationCommand(annotationRepository, annotation)) {
                _uiState.update {
                    it.copy(
                        selection = null,
                        message = strings.savedLabel(labelSelector(strings)),
                        messageActionIsNotebook = type == AnnotationType.RESEARCH_REFERENCE,
                    )
                }
                onDone(annotation.id)
            }
        }
    }

    // ---- comment threads -------------------------------------------------------

    fun openThread(annotationId: String) {
        viewModelScope.launch {
            val thread = commentThreadRepository.threadFor(AnnotationId(annotationId))
            _uiState.update { it.copy(activeThreadId = thread?.id?.value) }
        }
    }

    fun closeThread() {
        _uiState.update { it.copy(activeThreadId = null) }
    }

    fun replyToActiveThread(body: String) {
        val threadId = _uiState.value.activeThreadId ?: return
        val thread = _uiState.value.threads.firstOrNull { it.id.value == threadId } ?: return
        val parent = thread.comments.lastOrNull { it.status == CommentStatus.ACTIVE } ?: thread.comments.first()
        viewModelScope.launch {
            val replyLabel = preferencesSource.currentStrings().annotate.labelReply
            perform(
                object : AnnotationCommand {
                    override val label = replyLabel
                    override suspend fun execute(): AppResult<Unit> =
                        when (val result = commentThreadRepository.reply(thread.id.value, parent.id, body, timeProvider.nowMillis())) {
                            is AppResult.Ok -> AppResult.Ok(Unit)
                            is AppResult.Err -> result
                        }

                    override suspend fun undo(): AppResult<Unit> {
                        // Undo of a reply removes the newest reply (soft).
                        val current = commentThreadRepository.threadFor(AnnotationId(thread.annotationId.value))
                        val newest = current?.comments?.lastOrNull { it.body == body }
                        return if (newest != null) {
                            commentThreadRepository.delete(newest.id, timeProvider.nowMillis())
                        } else {
                            AppResult.Ok(Unit)
                        }
                    }
                }
            )
        }
    }

    fun editComment(commentId: String, beforeBody: String, afterBody: String) {
        viewModelScope.launch {
            perform(
                EditCommentCommand(
                    threadRepository = commentThreadRepository,
                    commentId = CommentId(commentId),
                    beforeBody = beforeBody,
                    afterBody = afterBody,
                    updatedAt = timeProvider.nowMillis(),
                )
            )
        }
    }

    fun deleteComment(commentId: String, bodyBefore: String) {
        viewModelScope.launch {
            perform(
                DeleteCommentCommand(
                    threadRepository = commentThreadRepository,
                    commentId = CommentId(commentId),
                    bodyBefore = bodyBefore,
                    deletedAt = timeProvider.nowMillis(),
                )
            )
        }
    }

    // ---- tags ------------------------------------------------------------------

    fun attachTag(annotationId: String, tagId: String) {
        viewModelScope.launch {
            perform(AttachTagCommand(tagRepository, AnnotationId(annotationId), TagId(tagId))) {
                refreshTagsFor(annotationId)
            }
        }
    }

    fun detachTag(annotationId: String, tagId: String) {
        viewModelScope.launch {
            perform(DetachTagCommand(tagRepository, AnnotationId(annotationId), TagId(tagId))) {
                refreshTagsFor(annotationId)
            }
        }
    }

    /**
     * Attaches or detaches [tagId] for the active selection. If an annotation already
     * overlaps the selection, modifies that annotation's tags; otherwise creates a
     * lightweight highlight mark on the selection and attaches the tag to it.
     */
    fun toggleTagOnSelection(tagId: String, attach: Boolean) {
        val state = _uiState.value
        val selection = state.selection ?: return
        val existing = findMarksOverlappingSelection(state.annotations, selection).firstOrNull()
        if (existing != null) {
            if (attach) attachTag(existing.id.value, tagId) else detachTag(existing.id.value, tagId)
            return
        }
        if (!attach) return
        val docId = documentId ?: return
        val anchor = selection.anchor?.reboundTo(docId) ?: return
        val now = timeProvider.nowMillis()
        val annotation = Annotation(
            id = AnnotationId("ann-${UUID.randomUUID()}"),
            documentId = DocumentId(docId),
            documentRevision = documentRevision,
            type = AnnotationType.TEXT_HIGHLIGHT,
            anchors = listOf(anchor),
            authorLocalId = LOCAL_AUTHOR,
            colorArgb = HighlightSemantic.IMPORTANT.defaultArgb,
            opacity = 1f,
            title = null,
            content = null,
            payload = AnnotationPayload.TextMark(semantic = HighlightSemantic.IMPORTANT),
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        viewModelScope.launch {
            perform(CreateAnnotationCommand(annotationRepository, annotation)) {
                perform(AttachTagCommand(tagRepository, annotation.id, TagId(tagId))) {
                    refreshTagsFor(annotation.id.value)
                }
            }
        }
    }

    fun createTag(name: String, onDone: (Tag) -> Unit = {}) {
        viewModelScope.launch {
            when (val result = tagRepository.create(name, null, timeProvider.nowMillis())) {
                is AppResult.Ok -> onDone(result.value)
                is AppResult.Err -> {
                    val msg = preferencesSource.currentStrings().annotate.couldNotCreateTag
                    _uiState.update { it.copy(message = msg, messageActionIsNotebook = false) }
                }
            }
        }
    }

    private suspend fun refreshTagsFor(annotationId: String) {
        val updated = tagRepository.tagsFor(AnnotationId(annotationId)).map { it.id.value }.toSet()
        _uiState.update { state ->
            state.copy(tagsByAnnotationId = state.tagsByAnnotationId + (annotationId to updated))
        }
    }

    // ---- delete / re-anchor ----------------------------------------------------

    fun deleteAnnotation(annotation: Annotation) {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings().annotate
            val msg = if (annotation.type.isTextMark) strings.highlightRemoved else strings.noteDeleted
            perform(DeleteAnnotationCommand(annotationRepository, annotation)) {
                _uiState.update { it.copy(message = msg, messageActionIsNotebook = false) }
            }
        }
    }

    /** Changes the semantic purpose and color of an existing text mark. */
    fun changeHighlightSemantic(
        annotation: Annotation,
        semantic: HighlightSemantic,
        colorArgb: Long? = null,
    ) {
        val now = timeProvider.nowMillis()
        val resolvedColor = colorArgb ?: semantic.defaultArgb
        val updated = annotation.copy(
            type = AnnotationType.TEXT_HIGHLIGHT,
            colorArgb = resolvedColor,
            opacity = 1f,
            payload = AnnotationPayload.TextMark(semantic = semantic, colorArgbOverride = colorArgb),
            updatedAt = now,
        )
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            val semanticLabel = strings.highlightSemanticLabel(semantic.name, semantic.defaultLabel)
            perform(ChangeHighlightColorCommand(annotationRepository, annotation, updated)) {
                _uiState.update {
                    it.copy(
                        message = strings.annotate.highlightUpdated(semanticLabel),
                        messageActionIsNotebook = false,
                    )
                }
            }
        }
    }

    /**
     * Removes visual marks: deletes standard text marks ([AnnotationType.isTextMark])
     * and strips only the highlight tint on Research Notes (`colorArgb = 0`, `opacity = 0`)
     * so the saved Research Note remains in the notebook.
     */
    fun removeMarks(
        marks: List<Annotation>,
        clearActiveSelection: Boolean = false,
    ) {
        val removable = marks.filter { it.hasVisibleTextMark() }
        if (removable.isEmpty()) return
        val now = timeProvider.nowMillis()
        val commands = removable.map { mark ->
            if (mark.type == AnnotationType.RESEARCH_REFERENCE) {
                val cleared = mark.copy(colorArgb = 0L, opacity = 0f, updatedAt = now)
                ChangeHighlightColorCommand(annotationRepository, mark, cleared)
            } else {
                DeleteAnnotationCommand(annotationRepository, mark)
            }
        }
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings().annotate
            val command: AnnotationCommand = if (commands.size == 1) {
                commands.single()
            } else {
                CompositeAnnotationCommand(strings.removeHighlightsCmd, commands)
            }
            val feedback = if (removable.all { it.type == AnnotationType.RESEARCH_REFERENCE }) {
                strings.researchNoteHighlightRemoved
            } else {
                strings.highlightColorRemoved
            }
            perform(command) {
                _uiState.update { state ->
                    state.copy(
                        selection = if (clearActiveSelection) null else state.selection,
                        message = feedback,
                        messageActionIsNotebook = false,
                    )
                }
            }
        }
    }

    /** Changes the color of an existing text mark (highlight, underline, or strikethrough). */
    fun changeMarkColor(annotation: Annotation, colorArgb: Long) {
        val now = timeProvider.nowMillis()
        val existingPayload = annotation.payload as? AnnotationPayload.TextMark
        val updatedPayload = if (annotation.type == AnnotationType.TEXT_HIGHLIGHT) {
            AnnotationPayload.TextMark(semantic = HighlightSemantic.CUSTOM, colorArgbOverride = colorArgb)
        } else {
            (existingPayload ?: AnnotationPayload.TextMark()).copy(colorArgbOverride = colorArgb)
        }
        val updated = annotation.copy(
            colorArgb = colorArgb,
            opacity = 1f,
            payload = updatedPayload,
            updatedAt = now,
        )
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings()
            perform(ChangeHighlightColorCommand(annotationRepository, annotation, updated)) {
                _uiState.update {
                    it.copy(
                        message = strings.annotate.highlightUpdated(strings.annotate.semanticCustom),
                        messageActionIsNotebook = false,
                    )
                }
            }
        }
    }

    /**
     * Runs [AnchorResolver] over the document's annotations against loaded page text
     * snapshots so orphaned or ambiguous anchors are surfaced with repair actions.
     */
    fun verifyAnchors(
        pageCount: Int,
        pageTextProvider: suspend (Int) -> String?,
    ) {
        val docId = documentId ?: return
        verifyAnchorsJob?.cancel()
        verifyAnchorsJob = viewModelScope.launch {
            val annotations = _uiState.value.annotations.filter { it.anchors.isNotEmpty() }
            if (annotations.isEmpty()) {
                _uiState.update { it.copy(anchorStatuses = emptyMap()) }
                return@launch
            }
            val candidatePages = annotations
                .flatMap { it.anchors }
                .flatMap { a -> listOf(a.startPageIndex - 1, a.startPageIndex, a.startPageIndex + 1, a.endPageIndex) }
                .filter { it in 0 until pageCount.coerceAtLeast(1) }
                .distinct()
            val snapshots = withContext(Dispatchers.Default) {
                candidatePages.mapNotNull { pageIdx ->
                    val raw = pageTextProvider(pageIdx) ?: return@mapNotNull null
                    if (raw.isBlank()) return@mapNotNull null
                    val cleaned = PdfTextCleaner.cleanExtractedText(raw, preserveParagraphBreaks = true)
                    PageTextSnapshot(pageIndex = pageIdx, text = cleaned, items = emptyList())
                }
            }
            if (snapshots.isEmpty()) return@launch
            val fingerprint = DocumentFingerprint(
                pageCount = pageCount,
                contentHash = docId,
                revision = documentRevision,
            )
            val statuses = withContext(Dispatchers.Default) {
                val out = LinkedHashMap<String, AnchorStatus>()
                for (ann in annotations) {
                    val primaryAnchor = ann.anchors.firstOrNull() ?: continue
                    val res = anchorResolver.resolve(primaryAnchor, snapshots, fingerprint)
                    out[ann.id.value] = res.status
                }
                out
            }
            _uiState.update { it.copy(anchorStatuses = statuses) }
        }
    }

    /**
     * Re-anchors an annotation to the CURRENT selection (the user-repair route for
     * orphaned anchors). Transactional via the repository; undo restores the old
     * anchor set and the anchor history keeps both.
     */
    fun reanchorToCurrentSelection(annotation: Annotation) {
        val selection = _uiState.value.selection ?: return
        val newAnchor = selection.anchor ?: return
        viewModelScope.launch {
            val msg = preferencesSource.currentStrings().annotate.noteReAnchored
            perform(
                MoveOrReanchorNoteCommand(
                    repository = annotationRepository,
                    annotationId = annotation.id,
                    beforeAnchors = annotation.anchors,
                    afterAnchors = listOf(newAnchor),
                )
            ) {
                _uiState.update { state ->
                    state.copy(
                        message = msg,
                        messageActionIsNotebook = false,
                        selection = null,
                        anchorStatuses = state.anchorStatuses + (annotation.id.value to AnchorStatus.RESOLVED_EXACT),
                    )
                }
            }
        }
    }

    // ---- history ---------------------------------------------------------------

    fun undo() {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings().annotate
            val done = history.undo()
            _uiState.update {
                it.copy(
                    message = if (done) strings.undone else strings.nothingToUndo,
                    messageActionIsNotebook = false,
                    canUndo = history.canUndo.value,
                    canRedo = history.canRedo.value,
                )
            }
        }
    }

    fun redo() {
        viewModelScope.launch {
            val strings = preferencesSource.currentStrings().annotate
            val done = history.redo()
            _uiState.update {
                it.copy(
                    message = if (done) strings.redone else strings.nothingToRedo,
                    messageActionIsNotebook = false,
                    canUndo = history.canUndo.value,
                    canRedo = history.canRedo.value,
                )
            }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null, messageActionIsNotebook = false) }
    }

    private suspend fun perform(command: AnnotationCommand, onSuccess: suspend () -> Unit = {}): Boolean {
        val result = history.perform(command)
        if (result.isSuccess) {
            onSuccess()
        } else {
            val fallback = preferencesSource.currentStrings().annotate.operationFailed
            _uiState.update {
                it.copy(
                    message = result.exceptionOrNull()?.message ?: fallback,
                    messageActionIsNotebook = false,
                )
            }
        }
        _uiState.update {
            it.copy(canUndo = history.canUndo.value, canRedo = history.canRedo.value)
        }
        return result.isSuccess
    }

    companion object {
        const val LOCAL_AUTHOR = "local-user"
        // Lavender-purple tint reserved for Research Notes, distinct from all 5 highlight colors.
        const val RESEARCH_NOTE_COLOR_ARGB = 0xFFB388FFL
    }
}