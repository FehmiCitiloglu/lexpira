package com.lexpira.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.api.TaskRoutingRequest
import com.lexpira.core.ai.domain.rag.EmbeddingEngine
import com.lexpira.core.ai.domain.rag.RetrievalScope
import com.lexpira.core.ai.domain.research.AcademicCitationEngine
import com.lexpira.core.ai.domain.research.AnswerGroundingMode
import com.lexpira.core.ai.domain.research.CitationNavigationResolution
import com.lexpira.core.ai.domain.research.ConversationTurn
import com.lexpira.core.ai.domain.research.DocumentComparisonEngine
import com.lexpira.core.ai.domain.research.GroundedAnswer
import com.lexpira.core.ai.domain.research.GroundedStreamEvent
import com.lexpira.core.ai.domain.research.HierarchicalSummaryResult
import com.lexpira.core.ai.domain.research.SourceCitation
import com.lexpira.core.ai.domain.research.SummaryOutputStyle
import com.lexpira.core.ai.domain.RequestHasher
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.repository.AnnotationRepository
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiTaskType
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.PdfIndexStatusEntity
import com.lexpira.core.document.DocumentId
import com.lexpira.core.pdf.rag.PdfFullTextSearchService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

enum class AskScopeMode {
    CURRENT_PAGE,
    SELECTED_PASSAGE,
    CURRENT_DOCUMENT,
    ALL_DOCUMENTS,
    RESEARCH_NOTES,
}

data class AskConversationItem(
    val id: String = UUID.randomUUID().toString(),
    val question: String,
    val streamingText: String = "",
    val answer: GroundedAnswer? = null,
    val error: String? = null,
    val isStreaming: Boolean = false,
    val savedAsNote: Boolean = false,
)

data class PendingAskConsent(
    val question: String,
    val providerName: String,
    val modelId: String?,
    val scopeDescription: String,
)

data class PendingNoteSavePreview(
    val messageId: String,
    val title: String,
    val body: String,
    val quote: String,
    val documentId: String?,
    val pageIndex: Int,
    val provenance: String,
)

data class AskPdfUiState(
    val documentId: String = "",
    val documentTitle: String = "",
    val currentPageIndex: Int = 0,
    val selectedPassage: String? = null,
    val scopeMode: AskScopeMode = AskScopeMode.CURRENT_DOCUMENT,
    val groundingMode: AnswerGroundingMode = AnswerGroundingMode.SOURCE_GROUNDED,
    val questionInput: String = "",
    val messages: List<AskConversationItem> = emptyList(),
    val isStreaming: Boolean = false,
    val activeProviderLabel: String = "",
    val isProviderDisabled: Boolean = true,
    val isLocalProvider: Boolean = false,
    val pendingConsent: PendingAskConsent? = null,
    val indexStatus: PdfIndexStatusEntity? = null,
    val isIndexing: Boolean = false,
    val isEmbedding: Boolean = false,
    val embeddingProgress: Pair<Int, Int>? = null,
    val showRemoteEmbeddingConsent: Boolean = false,
    val hierarchicalSummaryLoading: Boolean = false,
    val hierarchicalSummary: HierarchicalSummaryResult? = null,
    val pendingSummaryConsent: Boolean = false,
    val pendingSavePreview: PendingNoteSavePreview? = null,
    val unavailableCitationWarning: CitationNavigationResolution.PageDeletedOrUnavailable? = null,
    val snackbarMessage: String? = null,
)

/**
 * ViewModel backing the non-occluding tablet "Ask PDF" Research Assistant side pane
 * (Implementation Plan §8.4, Master Prompt §13, §21, §22, §28).
 */
@HiltViewModel
class AskPdfViewModel @Inject constructor(
    private val citationEngine: AcademicCitationEngine,
    private val comparisonEngine: DocumentComparisonEngine,
    private val embeddingEngine: EmbeddingEngine,
    private val pdfSearchService: PdfFullTextSearchService,
    private val taskRouter: TaskRouter,
    private val providerRegistry: AIProviderRegistry,
    private val annotationRepository: AnnotationRepository,
    private val database: LexpiraDatabase,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AskPdfUiState())
    val uiState: StateFlow<AskPdfUiState> = _uiState.asStateFlow()

    private var askJob: Job? = null
    private var indexJob: Job? = null
    private var embedJob: Job? = null
    private var summaryJob: Job? = null
    private var statusObserveJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesStore.preferences.collect { prefs ->
                val ai = prefs.ai
                val routed = taskRouter.resolveCandidates(
                    TaskRoutingRequest(AiTaskType.DOCUMENT_QA, AICapability.TEXT_GENERATION),
                )
                val primary = (routed as? AppResult.Ok)?.value?.firstOrNull()
                val providerLabel = if (primary != null) {
                    val m = primary.modelId?.takeIf { it.isNotBlank() }
                    if (m != null) "${primary.provider.displayName} · $m" else primary.provider.displayName
                } else {
                    if (ai.providerId == AiPreferences.PROVIDER_DISABLED) "Disabled" else ai.providerId
                }
                _uiState.update {
                    it.copy(
                        activeProviderLabel = providerLabel,
                        isProviderDisabled = primary == null,
                        isLocalProvider = primary?.provider?.isLocalProvider == true,
                    )
                }
            }
        }
    }

    fun bindContext(documentId: String, currentPageIndex: Int, selectedPassage: String? = null) {
        val prevDoc = _uiState.value.documentId
        _uiState.update { state ->
            state.copy(
                documentId = documentId,
                currentPageIndex = currentPageIndex.coerceAtLeast(0),
                selectedPassage = selectedPassage?.takeIf { it.isNotBlank() } ?: state.selectedPassage,
                scopeMode = if (!selectedPassage.isNullOrBlank()) AskScopeMode.SELECTED_PASSAGE else state.scopeMode,
            )
        }
        if (prevDoc != documentId && documentId.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) {
                val title = database.documentDao().getById(documentId)?.title ?: documentId
                _uiState.update { it.copy(documentTitle = title) }
            }
            statusObserveJob?.cancel()
            statusObserveJob = viewModelScope.launch {
                pdfSearchService.observeIndexStatuses().collect { list ->
                    val status = list.firstOrNull { it.documentId == documentId }
                    _uiState.update { it.copy(indexStatus = status) }
                }
            }
        }
    }

    fun onQuestionInputChange(text: String) {
        _uiState.update { it.copy(questionInput = text) }
    }

    fun selectScopeMode(mode: AskScopeMode) {
        _uiState.update { it.copy(scopeMode = mode) }
    }

    fun selectGroundingMode(mode: AnswerGroundingMode) {
        _uiState.update { it.copy(groundingMode = mode) }
    }

    fun clearSelectedPassage() {
        _uiState.update { state ->
            state.copy(
                selectedPassage = null,
                scopeMode = if (state.scopeMode == AskScopeMode.SELECTED_PASSAGE) AskScopeMode.CURRENT_DOCUMENT else state.scopeMode,
            )
        }
    }

    fun submitQuestion(overrideQuestion: String? = null) {
        val state = _uiState.value
        val q = (overrideQuestion ?: state.questionInput).trim()
        if (q.isEmpty() || state.isStreaming) return
        val clearInput = overrideQuestion == null

        viewModelScope.launch {
            val prefs = preferencesStore.preferences.first().ai
            val routed = taskRouter.resolveCandidates(
                TaskRoutingRequest(AiTaskType.DOCUMENT_QA, AICapability.TEXT_GENERATION),
            )
            val candidate = when (routed) {
                is AppResult.Err -> {
                    val msg = formatUiError(routed.error)
                    _uiState.update { it.copy(snackbarMessage = msg) }
                    return@launch
                }
                is AppResult.Ok -> routed.value.first()
            }
            if (!candidate.provider.isLocalProvider && !prefs.rememberConsent) {
                _uiState.update {
                    it.copy(
                        pendingConsent = PendingAskConsent(
                            question = q,
                            providerName = candidate.provider.displayName,
                            modelId = candidate.modelId,
                            scopeDescription = describeScope(state),
                        ),
                    )
                }
            } else {
                executeQuestion(q, explicitConsent = true, clearInput = clearInput)
            }
        }
    }

    fun retryMessage(item: AskConversationItem) {
        if (_uiState.value.isStreaming) return
        _uiState.update { s -> s.copy(messages = s.messages.filterNot { it.id == item.id }) }
        submitQuestion(overrideQuestion = item.question)
    }

    fun confirmPendingAskConsent() {
        val pending = _uiState.value.pendingConsent ?: return
        _uiState.update { it.copy(pendingConsent = null) }
        executeQuestion(pending.question, explicitConsent = true, clearInput = true)
    }

    fun dismissPendingAskConsent() {
        _uiState.update { it.copy(pendingConsent = null) }
    }

    fun cancelStreaming() {
        askJob?.cancel()
        askJob = null
        viewModelScope.launch {
            val isTr = preferencesStore.preferences.first().appLanguage == AppLanguage.TURKISH
            val label = if (isTr) "İptal edildi." else "Cancelled."
            _uiState.update { state ->
                state.copy(
                    isStreaming = false,
                    messages = state.messages.map { m ->
                        if (m.isStreaming) m.copy(isStreaming = false, error = m.error ?: label) else m
                    },
                )
            }
        }
    }

    private fun executeQuestion(
        question: String,
        explicitConsent: Boolean,
        clearInput: Boolean = true,
    ) {
        askJob?.cancel()
        val state = _uiState.value
        val msgId = UUID.randomUUID().toString()
        val history = state.messages.mapNotNull { item ->
            val ans = item.answer?.answerText ?: return@mapNotNull null
            listOf(
                ConversationTurn("user", item.question),
                ConversationTurn("assistant", ans),
            )
        }.flatten()

        _uiState.update {
            it.copy(
                questionInput = if (clearInput) "" else it.questionInput,
                isStreaming = true,
                messages = it.messages + AskConversationItem(
                    id = msgId,
                    question = question,
                    isStreaming = true,
                ),
            )
        }

        val scope = buildRetrievalScope(state)
        val snippet = when (state.scopeMode) {
            AskScopeMode.SELECTED_PASSAGE -> state.selectedPassage
            else -> null
        }

        askJob = viewModelScope.launch {
            // Auto-index the active document locally (offline) if not yet indexed and scope targets PDFs.
            if (state.documentId.isNotBlank() &&
                state.indexStatus == null &&
                (state.scopeMode == AskScopeMode.CURRENT_DOCUMENT || state.scopeMode == AskScopeMode.CURRENT_PAGE)
            ) {
                pdfSearchService.indexDocument(state.documentId)
            }

            citationEngine.askStream(
                question = question,
                scope = scope,
                mode = state.groundingMode,
                history = history,
                selectedContextSnippet = snippet,
                selectedDocumentId = state.documentId.takeIf { it.isNotBlank() },
                selectedPageIndex = state.currentPageIndex,
                topK = 6,
                explicitConsent = explicitConsent,
            ).collect { ev ->
                when (ev) {
                    is GroundedStreamEvent.Retrieved -> Unit
                    is GroundedStreamEvent.Delta -> {
                        _uiState.update { s ->
                            s.copy(
                                messages = s.messages.map { m ->
                                    if (m.id == msgId) m.copy(streamingText = m.streamingText + ev.text) else m
                                },
                            )
                        }
                    }
                    is GroundedStreamEvent.Completed -> {
                        _uiState.update { s ->
                            s.copy(
                                isStreaming = false,
                                messages = s.messages.map { m ->
                                    if (m.id == msgId) {
                                        m.copy(
                                            streamingText = ev.answer.answerText,
                                            answer = ev.answer,
                                            isStreaming = false,
                                        )
                                    } else {
                                        m
                                    }
                                },
                            )
                        }
                    }
                    is GroundedStreamEvent.Failed -> {
                        val friendlyError = formatUiError(ev.error)
                        _uiState.update { s ->
                            s.copy(
                                isStreaming = false,
                                messages = s.messages.map { m ->
                                    if (m.id == msgId) {
                                        m.copy(isStreaming = false, error = friendlyError)
                                    } else {
                                        m
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    fun indexCurrentDocumentLocally() {
        val docId = _uiState.value.documentId
        if (docId.isBlank() || _uiState.value.isIndexing) return
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            _uiState.update { it.copy(isIndexing = true) }
            val res = pdfSearchService.indexDocument(docId)
            val msg = when (res) {
                is AppResult.Ok -> "Indexed ${res.value.indexedPages} pages (${res.value.chunkCount} chunks)."
                is AppResult.Err -> formatUiError(res.error)
            }
            _uiState.update {
                it.copy(
                    isIndexing = false,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun requestBuildEmbeddings() {
        val docId = _uiState.value.documentId
        if (docId.isBlank() || _uiState.value.isEmbedding) return
        viewModelScope.launch {
            val prefs = preferencesStore.preferences.first().ai
            var routed = taskRouter.resolveCandidates(
                TaskRoutingRequest(AiTaskType.EMBEDDING, AICapability.EMBEDDING),
            )
            if (routed is AppResult.Err) {
                // On cold start, provider model catalogs may not be cached yet; refresh once before giving up.
                val targetProviderId = prefs.routeFor(AiTaskType.EMBEDDING)?.providerId ?: prefs.providerId
                val provider = providerRegistry.provider(targetProviderId)
                if (provider != null && provider.modelDiscovery.descriptors().isEmpty()) {
                    provider.modelDiscovery.refresh()
                    routed = taskRouter.resolveCandidates(
                        TaskRoutingRequest(AiTaskType.EMBEDDING, AICapability.EMBEDDING),
                    )
                }
            }
            val route = (routed as? AppResult.Ok)?.value?.firstOrNull()
            if (route == null) {
                val isTr = preferencesStore.preferences.first().appLanguage == AppLanguage.TURKISH
                _uiState.update {
                    it.copy(
                        snackbarMessage = if (isTr) {
                            "Vektör (embedding) sağlayıcısı yapılandırılmadı. Çevrimdışı metin araması etkin."
                        } else {
                            "No embedding provider configured. Offline lexical search remains active."
                        },
                    )
                }
                return@launch
            }
            if (!route.provider.isLocalProvider && !prefs.allowRemoteBulkEmbedding) {
                _uiState.update { it.copy(showRemoteEmbeddingConsent = true) }
            } else {
                runBuildEmbeddings(explicitRemoteApproval = true)
            }
        }
    }

    fun confirmRemoteEmbeddingConsent() {
        _uiState.update { it.copy(showRemoteEmbeddingConsent = false) }
        runBuildEmbeddings(explicitRemoteApproval = true)
    }

    fun dismissRemoteEmbeddingConsent() {
        _uiState.update { it.copy(showRemoteEmbeddingConsent = false) }
    }

    private fun runBuildEmbeddings(explicitRemoteApproval: Boolean) {
        val docId = _uiState.value.documentId
        if (docId.isBlank()) return
        embedJob?.cancel()
        embedJob = viewModelScope.launch {
            _uiState.update { it.copy(isEmbedding = true, embeddingProgress = 0 to 1) }
            if (_uiState.value.indexStatus == null) {
                pdfSearchService.indexDocument(docId)
            }
            val res = embeddingEngine.indexDocumentChunks(
                documentId = docId,
                explicitRemoteApproval = explicitRemoteApproval,
            ) { done, total ->
                _uiState.update { it.copy(embeddingProgress = done to total) }
            }
            val msg = when (res) {
                is AppResult.Ok -> "Embedded ${res.value.newlyEmbedded}/${res.value.totalChunks} chunks (${res.value.profile.modelId})."
                is AppResult.Err -> formatUiError(res.error)
            }
            _uiState.update {
                it.copy(
                    isEmbedding = false,
                    embeddingProgress = null,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun requestHierarchicalSummary(style: SummaryOutputStyle = SummaryOutputStyle.ACADEMIC) {
        val docId = _uiState.value.documentId
        if (docId.isBlank() || _uiState.value.hierarchicalSummaryLoading) return
        viewModelScope.launch {
            val prefs = preferencesStore.preferences.first().ai
            if (!_uiState.value.isLocalProvider && !prefs.rememberConsent) {
                _uiState.update { it.copy(pendingSummaryConsent = true) }
            } else {
                runHierarchicalSummary(style, explicitConsent = true)
            }
        }
    }

    fun confirmHierarchicalSummaryConsent(style: SummaryOutputStyle = SummaryOutputStyle.ACADEMIC) {
        _uiState.update { it.copy(pendingSummaryConsent = false) }
        runHierarchicalSummary(style, explicitConsent = true)
    }

    fun dismissHierarchicalSummaryConsent() {
        _uiState.update { it.copy(pendingSummaryConsent = false) }
    }

    private fun runHierarchicalSummary(style: SummaryOutputStyle, explicitConsent: Boolean) {
        val docId = _uiState.value.documentId
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            _uiState.update { it.copy(hierarchicalSummaryLoading = true) }
            if (_uiState.value.indexStatus == null) {
                pdfSearchService.indexDocument(docId)
            }
            when (val res = comparisonEngine.summarizeDocumentHierarchically(docId, style, explicitConsent)) {
                is AppResult.Ok -> _uiState.update {
                    it.copy(hierarchicalSummaryLoading = false, hierarchicalSummary = res.value)
                }
                is AppResult.Err -> {
                    val msg = formatUiError(res.error)
                    _uiState.update {
                        it.copy(hierarchicalSummaryLoading = false, snackbarMessage = msg)
                    }
                }
            }
        }
    }

    fun clearHierarchicalSummary() {
        _uiState.update { it.copy(hierarchicalSummary = null) }
    }

    /**
     * Resolves a tapped citation against Phase 7 revision & stable-page metadata.
     * Invokes [onNavigate] only when the page is valid; otherwise shows preserved-quote warning.
     */
    fun onCitationClicked(
        citation: SourceCitation,
        onNavigate: (documentId: String, pageIndex: Int) -> Unit,
    ) {
        viewModelScope.launch {
            when (val resolved = citationEngine.resolveCitationNavigation(citation)) {
                is CitationNavigationResolution.Exact -> {
                    onNavigate(resolved.documentId, resolved.livePageIndex)
                }
                is CitationNavigationResolution.RevisionChanged -> {
                    onNavigate(resolved.documentId, resolved.livePageIndex)
                    _uiState.update { it.copy(snackbarMessage = resolved.warning) }
                }
                is CitationNavigationResolution.PageDeletedOrUnavailable -> {
                    _uiState.update { it.copy(unavailableCitationWarning = resolved) }
                }
            }
        }
    }

    fun dismissUnavailableCitationWarning() {
        _uiState.update { it.copy(unavailableCitationWarning = null) }
    }

    /** Opens a preview dialog before persisting any AI answer as a separate AI-attributed Research Note. */
    fun requestSaveAnswerAsNote(item: AskConversationItem) {
        val ans = item.answer ?: return
        val firstCite = ans.citations.firstOrNull()
        val formattedBody = buildString {
            appendLine("**Q:** ${item.question}")
            appendLine()
            appendLine(ans.answerText)
            if (ans.citations.isNotEmpty()) {
                appendLine()
                appendLine("---")
                ans.citations.forEach { c ->
                    appendLine("- [${c.citationId}] ${c.documentTitle} (p. ${c.pageIndex + 1}): \"${c.quotedText.take(180)}\"")
                }
            }
        }
        _uiState.update {
            it.copy(
                pendingSavePreview = PendingNoteSavePreview(
                    messageId = item.id,
                    title = "AI Q&A: ${item.question.take(64)}",
                    body = formattedBody,
                    quote = firstCite?.quotedText?.take(240) ?: item.question,
                    documentId = firstCite?.documentId ?: it.documentId.takeIf { d -> d.isNotBlank() },
                    pageIndex = firstCite?.pageIndex ?: it.currentPageIndex,
                    provenance = "${ans.providerId}/${ans.modelId}",
                ),
            )
        }
    }

    fun confirmSaveNotePreview(editedTitle: String, editedBody: String) {
        val preview = _uiState.value.pendingSavePreview ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val now = timeProvider.nowMillis()
            val annId = AnnotationId(UUID.randomUUID().toString())
            val targetDocId = preview.documentId?.let { DocumentId(it) }
            val anchors = if (targetDocId != null) {
                listOf(
                    DocumentTextAnchor(
                        id = AnchorId(UUID.randomUUID().toString()),
                        documentId = targetDocId,
                        documentRevision = 0,
                        startPageIndex = preview.pageIndex.coerceAtLeast(0),
                        endPageIndex = preview.pageIndex.coerceAtLeast(0),
                        selectedText = preview.quote,
                        exactTextHash = RequestHasher.hash(preview.quote),
                        prefixText = "",
                        suffixText = "",
                        startTextOffset = 0,
                        endTextOffset = preview.quote.length,
                        pageGeometry = emptyList(),
                        extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
                        extractionVersion = 1,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            } else {
                emptyList()
            }
            val annotation = Annotation(
                id = annId,
                documentId = targetDocId,
                documentRevision = 0,
                type = if (targetDocId != null) AnnotationType.RESEARCH_REFERENCE else AnnotationType.SYNTHESIS_NOTE,
                anchors = anchors,
                authorLocalId = "local",
                colorArgb = 0xFF3F51B5L,
                opacity = 1f,
                title = editedTitle.trim().ifBlank { preview.title },
                content = editedBody.trim(),
                payload = AnnotationPayload.ResearchNote(
                    noteType = NoteType.SUMMARY,
                    isAiGenerated = true,
                    aiProvenance = preview.provenance,
                ),
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
            )
            when (val res = annotationRepository.upsert(annotation)) {
                is AppResult.Ok -> _uiState.update { s ->
                    s.copy(
                        pendingSavePreview = null,
                        messages = s.messages.map { m ->
                            if (m.id == preview.messageId) m.copy(savedAsNote = true) else m
                        },
                        snackbarMessage = "Saved as AI-attributed Research Note.",
                    )
                }
                is AppResult.Err -> {
                    val msg = formatUiError(res.error)
                    _uiState.update {
                        it.copy(pendingSavePreview = null, snackbarMessage = msg)
                    }
                }
            }
        }
    }

    private suspend fun formatUiError(error: AppError): String {
        val prefs = preferencesStore.preferences.first()
        val strings = AppStrings.forLanguage(prefs.appLanguage)
        val providerName = _uiState.value.activeProviderLabel
            .substringBefore(" · ")
            .ifBlank { prefs.ai.providerId }
        return when (error) {
            is AppError.Authentication,
            is AppError.TermsNotAccepted,
            is AppError.RateLimited,
            is AppError.QuotaExceeded,
            is AppError.Timeout,
            is AppError.Network,
            is AppError.Http,
            -> strings.formatAiError(error, providerName)
            else -> strings.formatAppError(error, strings.aiSettings.errOperationFailed)
        }
    }

    fun dismissSaveNotePreview() {
        _uiState.update { it.copy(pendingSavePreview = null) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun buildRetrievalScope(state: AskPdfUiState): RetrievalScope = when (state.scopeMode) {
        AskScopeMode.CURRENT_PAGE -> RetrievalScope(
            documentIds = state.documentId.takeIf { it.isNotBlank() }?.let { setOf(it) },
            pageRange = state.currentPageIndex..state.currentPageIndex,
            includePdfText = true,
            includeNotes = true,
        )
        AskScopeMode.SELECTED_PASSAGE -> RetrievalScope(
            documentIds = state.documentId.takeIf { it.isNotBlank() }?.let { setOf(it) },
            pageRange = state.currentPageIndex..state.currentPageIndex,
            includePdfText = true,
            includeNotes = false,
        )
        AskScopeMode.CURRENT_DOCUMENT -> RetrievalScope(
            documentIds = state.documentId.takeIf { it.isNotBlank() }?.let { setOf(it) },
            includePdfText = true,
            includeNotes = true,
        )
        AskScopeMode.ALL_DOCUMENTS -> RetrievalScope(
            documentIds = null,
            includePdfText = true,
            includeNotes = true,
        )
        AskScopeMode.RESEARCH_NOTES -> RetrievalScope(
            documentIds = null,
            includePdfText = false,
            includeNotes = true,
        )
    }

    private fun describeScope(state: AskPdfUiState): String = when (state.scopeMode) {
        AskScopeMode.CURRENT_PAGE -> "Current page (p. ${state.currentPageIndex + 1}) of ${state.documentTitle.ifBlank { state.documentId }}"
        AskScopeMode.SELECTED_PASSAGE -> "Selected passage (${state.selectedPassage?.length ?: 0} chars)"
        AskScopeMode.CURRENT_DOCUMENT -> "Retrieved passages from '${state.documentTitle.ifBlank { state.documentId }}'"
        AskScopeMode.ALL_DOCUMENTS -> "Retrieved passages across indexed library PDFs"
        AskScopeMode.RESEARCH_NOTES -> "Retrieved passages from Research Notes only"
    }
}
