package com.lexpira.feature.reader

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.pdf.PdfPoint
import com.lexpira.core.ai.domain.ContextualExplanation
import com.lexpira.core.ai.domain.ContextualExplanationRequest
import com.lexpira.core.ai.domain.ExplainWordService
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.pdf.AndroidxPdfSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val repository: DocumentRepository,
    private val engine: DocumentEngine,
    private val explainWordService: ExplainWordService,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    sealed interface UiState {
        data object Loading : UiState
        data class Error(val message: String, val recoverable: Boolean) : UiState
        data class PasswordRequired(val message: String) : UiState
        data class Ready(
            val documentId: String,
            val title: String,
            val pageCount: Int,
            val appearance: ReadingAppearance,
            val initialPageIndex: Int,
            val initialZoom: Float,
        ) : UiState
    }

    sealed interface ExplanationUi {
        data object Hidden : ExplanationUi
        data class ConsentPreview(
            val word: String,
            val payloadPreview: String,
            val pending: ContextualExplanationRequest,
        ) : ExplanationUi

        data object Loading : ExplanationUi
        data class Result(val explanation: ContextualExplanation) : ExplanationUi
        data class Error(val message: String) : ExplanationUi
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _explanation = MutableStateFlow<ExplanationUi>(ExplanationUi.Hidden)
    val explanation: StateFlow<ExplanationUi> = _explanation.asStateFlow()

    private var documentId: String? = null
    private var session: AndroidxPdfSession? = null
    private var pendingSource: DocumentSource? = null
    private var pendingJumpToPage: Int? = null
    private var positionSaveJob: Job? = null

    fun open(documentId: String, jumpToPage: Int? = null) {
        if (this.documentId == documentId && session?.isClosed == false) return
        this.documentId = documentId
        this.pendingJumpToPage = jumpToPage
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            val source = when (val resolved = repository.resolveSource(DocumentId(documentId))) {
                is AppResult.Ok -> resolved.value
                is AppResult.Err -> {
                    _uiState.value = resolved.error.toUiError()
                    return@launch
                }
            }
            pendingSource = source
            openSession(source, password = null)
        }
    }

    fun submitPassword(password: String) {
        val source = pendingSource ?: return
        viewModelScope.launch { openSession(source, password) }
    }

    private suspend fun openSession(source: DocumentSource, password: String?) {
        when (val opened = engine.open(
            com.lexpira.core.document.OpenDocumentRequest(
                source = source,
                appStorageDir = null,
                password = password,
            )
        )) {
            is AppResult.Err -> {
                val error = opened.error
                _uiState.value = if (error is AppError.DocumentProtected) {
                    UiState.PasswordRequired(error.message)
                } else {
                    error.toUiError()
                }
            }
            is AppResult.Ok -> {
                val pdfSession = opened.value as? AndroidxPdfSession
                if (pdfSession == null) {
                    _uiState.value = UiState.Error("Unexpected engine session", recoverable = false)
                    return
                }
                session = pdfSession
                val id = documentId ?: return
                val doc = (repository.get(DocumentId(id)) as? AppResult.Ok)?.value
                val position = repository.readingPosition(DocumentId(id))
                val prefs = preferencesStore.preferences.first()
                val appearanceId = doc?.appearanceOverrideId ?: prefs.globalAppearanceId
                repository.markOpened(DocumentId(id), timeProvider.nowMillis())
                _uiState.value = UiState.Ready(
                    documentId = id,
                    title = doc?.title ?: "Document",
                    pageCount = pdfSession.pageCount,
                    appearance = ReadingAppearance.byId(appearanceId),
                    initialPageIndex = pendingJumpToPage ?: position?.pageIndex ?: 0,
                    initialZoom = position?.zoom ?: 1f,
                )
                pendingJumpToPage = null
            }
        }
    }

    fun setAppearance(appearanceId: String) {
        val id = documentId ?: return
        viewModelScope.launch {
            repository.setAppearanceOverride(DocumentId(id), appearanceId)
            val current = _uiState.value
            if (current is UiState.Ready) {
                _uiState.value = current.copy(appearance = ReadingAppearance.byId(appearanceId))
            }
        }
    }

    /** Called on viewport changes; persists the reading position with debounce. */
    fun onViewportChanged(pageIndex: Int, pageOffsetFraction: Float, zoom: Float) {
        val id = documentId ?: return
        positionSaveJob?.cancel()
        positionSaveJob = viewModelScope.launch {
            delay(POSITION_SAVE_DEBOUNCE_MS)
            repository.saveReadingPosition(
                DocumentId(id),
                ReadingPosition(
                    pageIndex = pageIndex,
                    pageOffsetFraction = pageOffsetFraction,
                    zoom = zoom,
                    updatedAt = timeProvider.nowMillis(),
                )
            )
        }
    }

    // ---- navigation & search ---------------------------------------------------

    /** The live engine session for the ready state (bound to the rendering view). */
    fun sessionFor(state: UiState): AndroidxPdfSession? =
        if (state is UiState.Ready) session else null

    fun nextPage() {
        session?.navigation()?.nextPage()
    }

    fun previousPage() {
        session?.navigation()?.previousPage()
    }

    private val _searchResultCount = MutableStateFlow(0)
    val searchResultCount: StateFlow<Int> = _searchResultCount.asStateFlow()

    fun search(query: String, onFirstHit: (Int) -> Unit) {
        val current = session ?: return
        if (query.isBlank()) {
            _searchResultCount.value = 0
            return
        }
        viewModelScope.launch {
            when (val hits = current.textSelection().search(query)) {
                is AppResult.Ok -> {
                    _searchResultCount.value = hits.value.size
                    hits.value.firstOrNull()?.let { onFirstHit(it.pageIndex) }
                }
                is AppResult.Err -> _searchResultCount.value = 0
            }
        }
    }

    // ---- hover-to-word ---------------------------------------------------------

    /** Page text snapshot for text-anchor building (Phase 3). */
    suspend fun pageTextFor(pageIndex: Int): String? {
        val current = session ?: return null
        if (current.isClosed) return null
        return (current.textSelection().pageText(pageIndex) as? AppResult.Ok)?.value
    }

    /**
     * Local-only word lookup for the hover spike. [pdfPointProvider] maps viewport
     * coordinates onto PDF coordinates via the rendering view's own mapping.
     */
    suspend fun resolveHoverWord(
        x: Float,
        y: Float,
        pdfPointProvider: (Float, Float) -> PdfPoint?,
    ): HoverWordResult {
        val current = session ?: return HoverWordResult.None
        if (current.isClosed) return HoverWordResult.None
        val point = pdfPointProvider(x, y) ?: return HoverWordResult.None
        return when (val hit = current.textSelection().wordAt(point.pageNum, point.x, point.y)) {
            is AppResult.Err -> HoverWordResult.None
            is AppResult.Ok -> {
                val wordHit = hit.value ?: return HoverWordResult.None
                val sentence = if (wordHit.charStart >= 0) {
                    current.textSelection().sentenceContaining(wordHit.pageIndex, wordHit.charStart).getOrNull()
                } else {
                    null
                }
                HoverWordResult.Candidate(
                    word = wordHit.word,
                    sentence = sentence,
                    anchorX = x,
                    anchorY = y,
                )
            }
        }
    }

    // ---- EVREN explanation ----------------------------------------------------

    fun onExplainSelection(selectedText: String, pageIndex: Int) {
        val word = selectedText.trim()
        if (word.isEmpty()) return
        viewModelScope.launch {
            val prefs = preferencesStore.preferences.first().ai
            if (prefs.providerId == com.lexpira.core.common.preferences.AiPreferences.PROVIDER_DISABLED) {
                _explanation.value = ExplanationUi.Error(
                    "AI is disabled. Enable EVREN in Settings → AI to explain selections."
                )
                return@launch
            }

            val sentence = if (prefs.sendSelectedTextOnly) {
                null
            } else {
                extractSentence(word, pageIndex)
            }

            val request = ContextualExplanationRequest(
                selectedWord = word.take(MAX_SELECTION_CHARS),
                sourceSentence = sentence?.take(MAX_SENTENCE_CHARS),
                sourceLanguage = null,
                targetLanguage = prefs.responseLanguage,
                domainHint = null,
                providerId = prefs.providerId,
                modelId = prefs.modelId,
            )

            if (prefs.showDataPreview && !prefs.rememberConsent) {
                _explanation.value = ExplanationUi.ConsentPreview(
                    word = request.selectedWord,
                    payloadPreview = buildPayloadPreview(request),
                    pending = request,
                )
            } else {
                runExplain(request)
            }
        }
    }

    fun confirmExplain() {
        val pending = (_explanation.value as? ExplanationUi.ConsentPreview)?.pending ?: return
        viewModelScope.launch { runExplain(pending) }
    }

    fun dismissExplanation() {
        _explanation.value = ExplanationUi.Hidden
    }

    private suspend fun runExplain(request: ContextualExplanationRequest) {
        _explanation.value = ExplanationUi.Loading
        val id = documentId
        when (val result = explainWordService.explain(request, documentId = id, explicitConsent = true)) {
            is AppResult.Ok -> _explanation.value = ExplanationUi.Result(result.value)
            is AppResult.Err -> _explanation.value = ExplanationUi.Error(result.error.toUserMessage())
        }
    }

    private suspend fun extractSentence(word: String, pageIndex: Int): String? {
        val current = session ?: return null
        val text = (current.textSelection().pageText(pageIndex) as? AppResult.Ok)?.value ?: return null
        val index = text.indexOf(word, ignoreCase = false)
        if (index < 0) return null
        return current.textSelection().sentenceContaining(pageIndex, index).getOrNull()
    }

    private fun buildPayloadPreview(request: ContextualExplanationRequest): String = buildString {
        appendLine("This exact text will be sent to EVREN:")
        appendLine()
        appendLine("Word: ${request.selectedWord}")
        request.sourceSentence?.let { appendLine("Sentence: $it") }
        request.targetLanguage?.let { appendLine("Answer language: $it") }
        appendLine()
        append("No other pages or document content are transmitted.")
    }

    override fun onCleared() {
        positionSaveJob?.cancel()
        session?.close()
        super.onCleared()
    }

    private fun AppError.toUiError(): UiState = when (this) {
        is AppError.DocumentCorrupted -> UiState.Error(message, recoverable = true)
        is AppError.DocumentProtected -> UiState.PasswordRequired(message)
        is AppError.PermissionRevoked -> UiState.Error(message, recoverable = true)
        is AppError.NotFound -> UiState.Error(message, recoverable = true)
        else -> UiState.Error("Could not open the document", recoverable = true)
    }

    private fun AppError.toUserMessage(): String = when (this) {
        is AppError.TermsNotAccepted -> "EVREN terms are not accepted yet. Review and accept them in Settings → AI."
        is AppError.Authentication -> "EVREN rejected the API key. Check it in Settings → AI."
        is AppError.RateLimited -> "EVREN rate limit reached. Try again in a moment."
        is AppError.QuotaExceeded -> "EVREN quota is exhausted for now."
        is AppError.Timeout -> "The EVREN request timed out."
        is AppError.Network -> "Cannot reach EVREN. Reading keeps working offline."
        is AppError.FeatureUnavailable -> message
        is AppError.Http -> "EVREN error ($code)."
        else -> "The explanation could not be produced."
    }

    companion object {
        private const val POSITION_SAVE_DEBOUNCE_MS = 800L
        const val MAX_SELECTION_CHARS = 300
        const val MAX_SENTENCE_CHARS = 600
    }
}
