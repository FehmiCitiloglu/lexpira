package com.lexpira.feature.reader

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.pdf.PdfPoint
import com.lexpira.core.ai.domain.ContextualExplanation
import com.lexpira.core.ai.domain.ContextualExplanationRequest
import com.lexpira.core.ai.domain.ExplainWordService
import com.lexpira.core.ai.domain.TextSummaryRequest
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.text.PdfTextCleaner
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val repository: DocumentRepository,
    private val engine: DocumentEngine,
    private val explainWordService: ExplainWordService,
    private val preferencesStore: UserPreferenceSource,
    private val timeProvider: TimeProvider,
    private val languageTools: com.lexpira.core.dictionary.language.LanguageTools,
    private val dictionaryRepository: com.lexpira.core.dictionary.domain.DictionaryRepository,
    private val sourceResolver: com.lexpira.core.dictionary.repository.VocabularySourceResolver,
    private val database: com.lexpira.core.database.LexpiraDatabase,
    private val languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
    private val pdfSharing: PdfShareService,
    private val localSummary: com.lexpira.core.dictionary.language.LocalSummaryService,
    private val vocabularyCaptureRepository: com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository,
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

    data class ExplainSourceContext(
        val anchor: DocumentTextAnchor? = null,
        val pageIndex: Int = 0,
        val quote: String = "",
    )

    sealed interface ExplanationUi {
        data object Hidden : ExplanationUi
        data class ConsentPreview(
            val word: String,
            val payloadPreview: String,
            val pending: ContextualExplanationRequest,
            val sourceContext: ExplainSourceContext? = null,
        ) : ExplanationUi

        data object Loading : ExplanationUi
        data class Result(
            val explanation: ContextualExplanation,
            val sourceAnchor: DocumentTextAnchor? = null,
            val sourcePageIndex: Int = 0,
            val sourceQuote: String = explanation.word,
            val savedAsResearchNote: Boolean = false,
        ) : ExplanationUi
        data class Error(
            val message: String,
            val canOpenAiSettings: Boolean = false,
            val retryRequest: ContextualExplanationRequest? = null,
            val sourceContext: ExplainSourceContext? = null,
        ) : ExplanationUi
    }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _readerMode = MutableStateFlow(ReaderMode.STUDY)
    val readerMode: StateFlow<ReaderMode> = _readerMode.asStateFlow()
    fun setReaderMode(mode: ReaderMode) { _readerMode.value = mode }

    @Volatile
    private var cachedStrings: AppStrings = AppStrings.en

    init {
        viewModelScope.launch {
            preferencesStore.preferences.collect { prefs ->
                cachedStrings = AppStrings.forLanguage(prefs.appLanguage)
            }
        }
    }

    val activeAiProviderName: StateFlow<String> = preferencesStore.preferences
        .map { prefs ->
            val strings = AppStrings.forLanguage(prefs.appLanguage)
            cachedStrings = strings
            resolveProviderDisplayName(prefs.ai, strings)
        }
        .stateIn(
            viewModelScope,
            kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            AppStrings.en.aiSettings.builtInEvrenName,
        )

    private fun resolveProviderDisplayName(ai: AiPreferences, strings: AppStrings): String {
        if (ai.providerId == AiPreferences.PROVIDER_DISABLED) return strings.reader.offlineProviderName
        ai.customProviders.firstOrNull { it.id == ai.providerId }?.let {
            return strings.aiProviderDisplayName(it.id, it.displayName)
        }
        return when (ai.providerId) {
            "evren" -> strings.aiSettings.builtInEvrenName
            else -> ai.providerId
        }
    }

    private val _explanation = MutableStateFlow<ExplanationUi>(ExplanationUi.Hidden)
    val explanation: StateFlow<ExplanationUi> = _explanation.asStateFlow()

    private var documentId: String? = null
    private var session: AndroidxPdfSession? = null
    var viewportState: android.util.SparseArray<android.os.Parcelable>? = null
        private set

    fun retainViewport(state: android.util.SparseArray<android.os.Parcelable>) {
        viewportState = state
    }
    private var pendingSource: DocumentSource? = null
    private var pendingJumpToPage: Int? = null
    data class OcrUi(val loading: Boolean = false, val page: Int = 0,
        val result: com.lexpira.core.dictionary.language.OcrPage? = null, val message: String? = null)
    private val _ocr = MutableStateFlow(OcrUi())
    val ocr = _ocr.asStateFlow()
    private val ocrPages = LinkedHashMap<Int, com.lexpira.core.dictionary.language.OcrPage>()
    private val _sourceTarget = MutableStateFlow<com.lexpira.core.dictionary.repository.VocabularySourceTarget?>(null)
    val sourceTarget = _sourceTarget.asStateFlow()
    sealed interface ShareUi {
        data object Hidden : ShareUi
        data object Working : ShareUi
        data class Ready(val uri: Uri) : ShareUi
        data class Error(val message: String) : ShareUi
    }
    private val _shareState = MutableStateFlow<ShareUi>(ShareUi.Hidden)
    val shareState = _shareState.asStateFlow()
    fun prepareShare(annotated: Boolean) {
        if (_shareState.value is ShareUi.Working) return
        val id = documentId ?: return
        _shareState.value = ShareUi.Working
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            _shareState.value = when (val result = pdfSharing.prepare(id, annotated)) {
                is AppResult.Ok -> ShareUi.Ready(result.value)
                is AppResult.Err -> ShareUi.Error(strings.reader.sharePrepareError)
            }
        }
    }
    fun consumeShare() { _shareState.value = ShareUi.Hidden }
    fun shareUnavailable() { _shareState.value = ShareUi.Error(cachedStrings.reader.shareNoAppError) }
    sealed interface SummaryUi {
        data object Hidden : SummaryUi
        data class Preview(
            val text: String,
            val localEligible: Boolean,
            val localUnavailableReason: String? = null,
            val sourceAnchor: DocumentTextAnchor? = null,
            val sourcePageIndex: Int = 0,
        ) : SummaryUi
        data object Working : SummaryUi
        data class Result(
            val text: String,
            val provenance: String,
            val isCloud: Boolean = false,
            val sourceAnchor: DocumentTextAnchor? = null,
            val sourcePageIndex: Int = 0,
            val sourceText: String? = null,
        ) : SummaryUi
        data class Error(
            val message: String,
            val originalText: String? = null,
            val canOpenAiSettings: Boolean = false,
            val sourceAnchor: DocumentTextAnchor? = null,
            val sourcePageIndex: Int = 0,
        ) : SummaryUi
    }
    private val _summary = MutableStateFlow<SummaryUi>(SummaryUi.Hidden)
    val summary = _summary.asStateFlow()
    private var summaryJob: Job? = null
    fun previewSummary(
        text: String,
        sourceAnchor: DocumentTextAnchor? = null,
        pageIndex: Int = 0,
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            _summary.value = SummaryUi.Error(cachedStrings.reader.noTextForSummary)
            return
        }
        val localValidation = runCatching { com.lexpira.core.dictionary.language.SummaryInputPolicy.validate(trimmed) }
        _summary.value = SummaryUi.Preview(
            text = trimmed,
            localEligible = localValidation.isSuccess,
            localUnavailableReason = localValidation.exceptionOrNull()?.message,
            sourceAnchor = sourceAnchor,
            sourcePageIndex = pageIndex,
        )
    }
    fun runLocalSummary() {
        val preview = _summary.value as? SummaryUi.Preview ?: return
        val text = preview.text
        val anchor = preview.sourceAnchor
        val pageIndex = preview.sourcePageIndex
        _summary.value = SummaryUi.Working
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            try {
                _summary.value = SummaryUi.Result(
                    text = localSummary.summarize(text, true),
                    provenance = "Google AICore / Gemini Nano",
                    isCloud = false,
                    sourceAnchor = anchor,
                    sourcePageIndex = pageIndex,
                    sourceText = text,
                )
            }
            catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                val strings = preferencesStore.currentStrings()
                val providerLabel = activeAiProviderName.value
                _summary.value = SummaryUi.Error(
                    strings.reader.localSummaryTimeout(providerLabel),
                    originalText = text,
                    sourceAnchor = anchor,
                    sourcePageIndex = pageIndex,
                )
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) {
                val strings = preferencesStore.currentStrings()
                val providerLabel = activeAiProviderName.value
                _summary.value = SummaryUi.Error(
                    strings.reader.localSummaryUnavailable(providerLabel),
                    originalText = text,
                    sourceAnchor = anchor,
                    sourcePageIndex = pageIndex,
                )
            }
        }
    }
    fun runCloudSummary(
        overrideText: String? = null,
        overrideAnchor: DocumentTextAnchor? = null,
        overridePageIndex: Int? = null,
    ) {
        val preview = _summary.value as? SummaryUi.Preview
        val error = _summary.value as? SummaryUi.Error
        val text = overrideText
            ?: preview?.text
            ?: error?.originalText
            ?: return
        val anchor = overrideAnchor ?: preview?.sourceAnchor ?: error?.sourceAnchor
        val pageIndex = overridePageIndex ?: preview?.sourcePageIndex ?: error?.sourcePageIndex ?: 0
        _summary.value = SummaryUi.Working
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch {
            val allPrefs = preferencesStore.preferences.first()
            val prefs = allPrefs.ai
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            cachedStrings = strings
            if (prefs.providerId == AiPreferences.PROVIDER_DISABLED) {
                _summary.value = SummaryUi.Error(
                    message = strings.reader.aiDisabledPrompt,
                    originalText = text,
                    canOpenAiSettings = true,
                    sourceAnchor = anchor,
                    sourcePageIndex = pageIndex,
                )
                return@launch
            }
            val providerName = resolveProviderDisplayName(prefs, strings)
            val request = TextSummaryRequest(
                selectedText = PdfTextCleaner.cleanExtractedText(text, preserveParagraphBreaks = true),
                targetLanguage = prefs.responseLanguage,
                providerId = prefs.providerId,
                modelId = prefs.modelId,
            )
            when (val res = explainWordService.summarize(request, documentId = documentId, explicitConsent = true)) {
                is AppResult.Ok -> {
                    val usedProvider = res.value.providerName.ifBlank { providerName }
                    _summary.value = SummaryUi.Result(
                        text = res.value.summaryText,
                        provenance = "$usedProvider · ${res.value.modelId}",
                        isCloud = true,
                        sourceAnchor = anchor,
                        sourcePageIndex = pageIndex,
                        sourceText = request.selectedText,
                    )
                }
                is AppResult.Err -> _summary.value = SummaryUi.Error(
                    message = res.error.toUserMessage(strings, providerName),
                    originalText = text,
                    canOpenAiSettings = res.error.canOpenSettings(),
                    sourceAnchor = anchor,
                    sourcePageIndex = pageIndex,
                )
            }
        }
    }
    fun dismissSummary() { summaryJob?.cancel(); _summary.value = SummaryUi.Hidden }
    private var ocrJob: Job? = null
    private var hoverLanguage: String? = null

    fun recognizePage(page: Int) {
        if (!languagePreferences.mlKitEnabled) {
            _ocr.value = OcrUi(message = cachedStrings.reader.enableGoogleToolsForOcr)
            return
        }
        if (_ocr.value.loading) return
        val current = session ?: return
        if (page !in 0 until current.pageCount) return
        val id = documentId ?: return
        _ocr.value = OcrUi(loading = true, page = page)
        ocrJob = viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            try {
                val document = database.documentDao().getById(id)
                val key = "$id:${document?.contentHash}:${document?.documentRevision}:$page"
                val cached = languageTools.cachedOcr(key)
                val result = cached ?: run {
                    val size = current.pageSizePoints(page)
                    val scale = minOf(2f, 2000f / maxOf(size.widthPoints, size.heightPoints))
                    val bitmap = current.engineDocument.getPageBitmapSource(page).use { source ->
                        source.getBitmap(android.util.Size(maxOf(1, (size.widthPoints * scale).toInt()),
                            maxOf(1, (size.heightPoints * scale).toInt())), null)
                    }
                    try { languageTools.recognize(bitmap, size.widthPoints, size.heightPoints, key) }
                    finally { bitmap.recycle() }
                }
                ocrPages[page] = result
                while (ocrPages.size > 8) ocrPages.remove(ocrPages.keys.first())
                _ocr.value = OcrUi(page = page, result = result,
                    message = if (result.words.isEmpty()) strings.reader.ocrNoWords else null)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { _ocr.value = OcrUi(page = page, message = strings.reader.ocrFailed) }
        }
    }
    fun dismissOcr() { _ocr.value = OcrUi() }

    fun ocrRequest(word: com.lexpira.core.dictionary.language.OcrWord): com.lexpira.feature.dictionary.DictionaryRequest? {
        val page = _ocr.value.page
        val content = _ocr.value.result ?: return null
        val id = documentId ?: return null
        val anchor = com.lexpira.core.annotation.anchor.AnchorBuilder({ "ocr-${java.util.UUID.randomUUID()}" }, timeProvider::nowMillis).build(
            DocumentId(id), 0, listOf(com.lexpira.core.annotation.anchor.SelectedPageSegment(page, content.text, word.start, word.end,
                listOf(com.lexpira.core.annotation.model.TextQuad(word.left, word.top, word.right, word.bottom)),
                content.text.substring(maxOf(0, word.start - 64), word.start),
                content.text.substring(word.end, minOf(content.text.length, word.end + 64)))),
            com.lexpira.core.annotation.model.ExtractionMethod.OCR_TEXT)
        return com.lexpira.feature.dictionary.DictionaryRequest(id, page, word.text,
            com.lexpira.core.dictionary.extraction.TextWindows.sentenceAt(content.text, word.start, word.end), anchor)
    }
    data class HoverSenseItem(
        val senseId: String,
        val partOfSpeech: String?,
        val domain: String?,
        val englishGloss: String,
        val turkishGloss: String?,
        val synonyms: List<String>,
        val example: String?,
        val evidenceNote: String?,
    )

    data class HoverLexicalPreview(
        val surfaceForm: String,
        val lemma: String,
        val language: String,
        val ipa: String?,
        val contextSentence: String?,
        val translatedWord: String?,
        val translatedSentence: String?,
        val senses: List<HoverSenseItem>,
    ) {
        fun summaryText(): String? =
            senses.firstOrNull()?.let { it.turkishGloss ?: it.englishGloss } ?: translatedWord
    }

    suspend fun hoverPreview(candidate: HoverWordResult.Candidate): String? =
        hoverLexicalPreview(candidate).summaryText()

    suspend fun hoverLexicalPreview(candidate: HoverWordResult.Candidate): HoverLexicalPreview {
        if (hoverLanguage == null) {
            hoverLanguage = (if (languagePreferences.autoDetect && !candidate.sentence.isNullOrBlank()) {
                try {
                    languageTools.detect(candidate.sentence!!)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else null) ?: "en"
        }
        val lang = hoverLanguage ?: "en"
        val lookup = dictionaryRepository.lookup(candidate.word, lang).getOrNull()
        val ranked = lookup?.let {
            com.lexpira.core.dictionary.domain.ContextualSenseRanker.rank(it, candidate.sentence.orEmpty())
        }.orEmpty()
        val primaryEntry = lookup?.entries?.firstOrNull()
        val senseItems = ranked.take(4).map { sc ->
            val domainLabel = sc.sense.domain
                ?.takeIf {
                    it != com.lexpira.core.dictionary.domain.AcademicDomain.GENERAL_ACADEMIC &&
                        it != com.lexpira.core.dictionary.domain.AcademicDomain.OTHER
                }
                ?.name?.lowercase()?.replace('_', ' ')
            HoverSenseItem(
                senseId = sc.sense.id.value,
                partOfSpeech = sc.sense.partOfSpeech?.name?.lowercase()?.replace('_', ' '),
                domain = domainLabel,
                englishGloss = sc.sense.gloss,
                turkishGloss = sc.sense.translatedGlosses
                    .firstOrNull { it.targetLanguage.equals("tr", ignoreCase = true) }?.text
                    ?: sc.sense.translatedGlosses.firstOrNull()?.text,
                synonyms = sc.sense.synonyms.map { it.text }.distinct().take(4),
                example = sc.sense.examples.firstOrNull()?.text,
                evidenceNote = sc.evidenceNotes.firstOrNull(),
            )
        }
        val mlKitActive = languagePreferences.mlKitEnabled
        val translatedWord = if (mlKitActive && senseItems.none { !it.turkishGloss.isNullOrBlank() }) {
            try {
                languageTools.translate(candidate.word, lang, "tr").takeIf { it.isNotBlank() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else null
        val translatedSentence = if (mlKitActive && !candidate.sentence.isNullOrBlank()) {
            try {
                languageTools.translate(candidate.sentence!!, lang, "tr").takeIf { it.isNotBlank() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else null
        return HoverLexicalPreview(
            surfaceForm = candidate.word,
            lemma = primaryEntry?.lemma ?: lookup?.lemmas?.lastOrNull() ?: candidate.word.lowercase(),
            language = primaryEntry?.language ?: lang,
            ipa = primaryEntry?.pronunciation?.ipa,
            contextSentence = candidate.sentence?.takeIf { it.isNotBlank() },
            translatedWord = translatedWord,
            translatedSentence = translatedSentence,
            senses = senseItems,
        )
    }

    fun quickSaveHoverWord(
        candidate: HoverWordResult.Candidate,
        preview: HoverLexicalPreview,
        onResult: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val request = hoverRequest(candidate)
            if (request == null) {
                onResult(false)
                return@launch
            }
            val primary = preview.senses.firstOrNull()
            val primaryMeaning = listOfNotNull(primary?.turkishGloss, primary?.englishGloss)
                .distinct()
                .joinToString(" — ")
                .ifBlank { preview.translatedWord ?: candidate.word }
            val alternatives = preview.senses.drop(1).mapNotNull { sense ->
                listOfNotNull(sense.turkishGloss, sense.englishGloss)
                    .distinct()
                    .joinToString(" — ")
                    .takeIf { it.isNotBlank() }
            }.take(4)
            val synonyms = preview.senses.flatMap { it.synonyms }.distinct().take(8)
            val capture = com.lexpira.core.dictionary.domain.VocabularyCapture(
                id = java.util.UUID.randomUUID().toString(),
                surfaceForm = candidate.word,
                lemma = preview.lemma,
                sourceLanguage = preview.language,
                targetLanguage = "tr",
                selectedSenseId = primary?.senseId?.let { com.lexpira.core.dictionary.domain.SenseId(it) },
                contextualMeaning = primaryMeaning,
                sourceSentence = candidate.sentence?.takeIf { it.isNotBlank() } ?: candidate.word,
                translatedSentence = preview.translatedSentence,
                documentId = request.documentId,
                documentRevision = 0,
                pageIndex = candidate.pageIndex,
                documentAnchorId = request.anchor?.id?.value,
                alternativeMeanings = alternatives,
                selectedSynonyms = synonyms,
                pronunciation = preview.ipa?.let { com.lexpira.core.dictionary.domain.Pronunciation(it) },
                providerProvenance = emptyList(),
                savedAt = timeProvider.nowMillis(),
            )
            val result = vocabularyCaptureRepository.saveWithAnchor(capture, request.anchor)
            onResult(result is AppResult.Ok)
        }
    }

    suspend fun hoverEnabled() = preferencesStore.preferences.first().hoverPreviewEnabled
    val hoverPreference = preferencesStore.preferences.map { it.hoverPreviewEnabled }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), false)

    fun setHoverPreviewEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHoverPreviewEnabled(enabled) }
    }
    fun hoverRequest(candidate: HoverWordResult.Candidate): com.lexpira.feature.dictionary.DictionaryRequest? {
        val id = documentId ?: return null
        if (candidate.pageIndex < 0) return null
        val bounds = candidate.bounds
        val text = candidate.word
        val anchor = bounds?.let { com.lexpira.core.annotation.anchor.AnchorBuilder({ "hover-${java.util.UUID.randomUUID()}" }, timeProvider::nowMillis).build(
            DocumentId(id), 0, listOf(com.lexpira.core.annotation.anchor.SelectedPageSegment(candidate.pageIndex, text, 0, text.length,
                listOf(com.lexpira.core.annotation.model.TextQuad(it.left, it.top, it.right, it.bottom)), "", "")),
            if (candidate.fromOcr) com.lexpira.core.annotation.model.ExtractionMethod.OCR_TEXT else
                com.lexpira.core.annotation.model.ExtractionMethod.EMBEDDED_PDF_TEXT).copy(startTextOffset = candidate.charStart, endTextOffset = candidate.charEnd) }
        return com.lexpira.feature.dictionary.DictionaryRequest(id, candidate.pageIndex, text, candidate.sentence ?: text, anchor)
    }
    fun locateVocabularySource(id: String) {
        val current = session ?: return
        val document = documentId ?: return
        viewModelScope.launch {
            val capture = database.vocabularyDao().byId(id)
            val metadata = database.documentDao().getById(document)
            val preferOcr = capture?.documentAnchorId?.let { database.annotationDao().anchorById(it)?.extractionMethod } == "OCR_TEXT"
            if (capture != null && capture.documentId == document) {
                languageTools.cachedOcr("$document:${metadata?.contentHash}:${metadata?.documentRevision}:${capture.pageIndex}")?.let { ocrPages[capture.pageIndex] = it }
            }
            val text = object : com.lexpira.core.document.TextSelectionProvider by current.textSelection() {
                override suspend fun pageText(pageIndex: Int): AppResult<String> = AppResult.ok(
                    (if (preferOcr) ocrPages[pageIndex]?.text else null) ?: pageTextFor(pageIndex).orEmpty())
            }
            _sourceTarget.value = sourceResolver.resolve(id, document, current.pageCount, text)
        }
    }
    fun repairVocabularySource(id: String, anchor: com.lexpira.core.annotation.model.DocumentTextAnchor) {
        viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            try {
                val validated = com.lexpira.feature.dictionary.selectionDictionaryRequest(anchor.documentId.value, anchor.startPageIndex,
                    anchor.selectedText, pageTextFor(anchor.startPageIndex), anchor).anchor ?: error("Invalid selection")
                sourceResolver.reanchor(id, validated); locateVocabularySource(id)
            }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { _sourceTarget.value = _sourceTarget.value?.copy(message = strings.reader.reanchorHint) }
        }
    }
    private var positionSaveJob: Job? = null

    fun open(documentId: String, jumpToPage: Int? = null) {
        if (this.documentId == documentId && session?.isClosed == false) return
        this.documentId = documentId
        this.pendingJumpToPage = jumpToPage
        viewModelScope.launch {
            _uiState.value = UiState.Loading
            val strings = preferencesStore.currentStrings()
            val source = when (val resolved = repository.resolveSource(DocumentId(documentId))) {
                is AppResult.Ok -> resolved.value
                is AppResult.Err -> {
                    _uiState.value = resolved.error.toUiError(strings)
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
        val strings = preferencesStore.currentStrings()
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
                    error.toUiError(strings)
                }
            }
            is AppResult.Ok -> {
                val pdfSession = opened.value as? AndroidxPdfSession
                if (pdfSession == null) {
                    _uiState.value = UiState.Error(strings.reader.unexpectedSessionError, recoverable = false)
                    return
                }
                session = pdfSession
                val id = documentId ?: return
                val doc = (repository.get(DocumentId(id)) as? AppResult.Ok)?.value
                val position = repository.readingPosition(DocumentId(id))
                val prefs = preferencesStore.preferences.first()
                val resolvedStrings = AppStrings.forLanguage(prefs.appLanguage)
                cachedStrings = resolvedStrings
                val appearanceId = doc?.appearanceOverrideId ?: prefs.globalAppearanceId
                repository.markOpened(DocumentId(id), timeProvider.nowMillis())
                _uiState.value = UiState.Ready(
                    documentId = id,
                    title = doc?.title ?: resolvedStrings.reader.documentFallbackTitle,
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
        return (current.textSelection().pageText(pageIndex) as? AppResult.Ok)?.value?.takeIf { it.isNotBlank() }
            ?: ocrPages[pageIndex]?.text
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
                val wordHit = hit.value ?: run {
                    val content = ocrPages[point.pageNum] ?: return HoverWordResult.None
                    val word = content.wordAt(point.x, point.y) ?: return HoverWordResult.None
                    return HoverWordResult.Candidate(word.text,
                        com.lexpira.core.dictionary.extraction.TextWindows.sentenceAt(content.text, word.start, word.end), x, y,
                        point.pageNum, word.start, word.end, com.lexpira.core.document.PageRect(word.left, word.top, word.right, word.bottom), fromOcr = true)
                }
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
                    pageIndex = wordHit.pageIndex, charStart = wordHit.charStart,
                    charEnd = wordHit.charEnd, bounds = wordHit.bounds,
                )
            }
        }
    }

    // ---- Contextual AI explanation ---------------------------------------------

    private var explainJob: Job? = null

    fun onExplainSelection(
        selectedText: String,
        pageIndex: Int,
        sentenceHint: String? = null,
        sourceAnchor: DocumentTextAnchor? = null,
    ) {
        val word = PdfTextCleaner.cleanExtractedText(
            raw = selectedText,
            preserveParagraphBreaks = true,
        )
        if (word.isEmpty()) return
        val sourceContext = ExplainSourceContext(
            anchor = sourceAnchor,
            pageIndex = pageIndex,
            quote = word,
        )
        explainJob?.cancel()
        explainJob = viewModelScope.launch {
            val allPrefs = preferencesStore.preferences.first()
            val prefs = allPrefs.ai
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            cachedStrings = strings
            if (prefs.providerId == AiPreferences.PROVIDER_DISABLED) {
                _explanation.value = ExplanationUi.Error(
                    message = strings.reader.aiDisabledPrompt,
                    canOpenAiSettings = true,
                    sourceContext = sourceContext,
                )
                return@launch
            }
            val providerName = resolveProviderDisplayName(prefs, strings)

            val rawSentence = if (prefs.sendSelectedTextOnly) {
                null
            } else {
                sentenceHint?.takeIf { it.isNotBlank() }
                    ?.let { PdfTextCleaner.cleanExtractedText(it, preserveParagraphBreaks = false) }
                    ?: extractSentence(word, pageIndex)
            }
            val sentence = rawSentence?.takeIf {
                it.isNotBlank() &&
                    PdfTextCleaner.normalizeForMatching(it) != PdfTextCleaner.normalizeForMatching(word)
            }

            val request = ContextualExplanationRequest(
                selectedWord = word.take(MAX_SELECTION_CHARS),
                sourceSentence = sentence?.take(maxOf(prefs.contextLengthChars, MAX_SENTENCE_CHARS)),
                sourceLanguage = null,
                targetLanguage = prefs.responseLanguage,
                domainHint = null,
                providerId = prefs.providerId,
                modelId = prefs.modelId,
            )

            if (prefs.showDataPreview && !prefs.rememberConsent) {
                _explanation.value = ExplanationUi.ConsentPreview(
                    word = request.selectedWord,
                    payloadPreview = buildPayloadPreview(request, providerName, strings),
                    pending = request,
                    sourceContext = sourceContext,
                )
            } else {
                runExplain(request, sourceContext, providerName)
            }
        }
    }

    fun confirmExplain() {
        val preview = _explanation.value as? ExplanationUi.ConsentPreview ?: return
        explainJob?.cancel()
        explainJob = viewModelScope.launch {
            val allPrefs = preferencesStore.preferences.first()
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            cachedStrings = strings
            runExplain(preview.pending, preview.sourceContext, resolveProviderDisplayName(allPrefs.ai, strings))
        }
    }

    fun retryExplain() {
        val error = _explanation.value as? ExplanationUi.Error ?: return
        val retry = error.retryRequest ?: return
        explainJob?.cancel()
        explainJob = viewModelScope.launch {
            val allPrefs = preferencesStore.preferences.first()
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            cachedStrings = strings
            runExplain(retry, error.sourceContext, resolveProviderDisplayName(allPrefs.ai, strings))
        }
    }

    fun markExplanationSavedAsResearchNote() {
        val current = _explanation.value as? ExplanationUi.Result ?: return
        _explanation.value = current.copy(savedAsResearchNote = true)
    }

    fun dismissExplanation() {
        explainJob?.cancel()
        _explanation.value = ExplanationUi.Hidden
    }

    private suspend fun runExplain(
        request: ContextualExplanationRequest,
        sourceContext: ExplainSourceContext? = null,
        providerName: String = activeAiProviderName.value,
    ) {
        _explanation.value = ExplanationUi.Loading
        val id = documentId
        val strings = preferencesStore.currentStrings()
        when (val result = explainWordService.explain(request, documentId = id, explicitConsent = true)) {
            is AppResult.Ok -> _explanation.value = ExplanationUi.Result(
                explanation = result.value,
                sourceAnchor = sourceContext?.anchor,
                sourcePageIndex = sourceContext?.pageIndex ?: 0,
                sourceQuote = sourceContext?.quote?.takeIf { it.isNotBlank() } ?: result.value.word,
            )
            is AppResult.Err -> _explanation.value = ExplanationUi.Error(
                message = result.error.toUserMessage(strings, providerName),
                canOpenAiSettings = result.error.canOpenSettings(),
                retryRequest = request,
                sourceContext = sourceContext,
            )
        }
    }

    private suspend fun extractSentence(word: String, pageIndex: Int): String? {
        val pageText = pageTextFor(pageIndex)?.let {
            PdfTextCleaner.cleanExtractedText(it, preserveParagraphBreaks = true)
        } ?: return null
        val match = PdfTextCleaner.locateMatchRange(pageText, word) ?: return null
        val start = match.first
        val end = match.last + 1
        val startSentence = com.lexpira.core.dictionary.extraction.TextWindows.sentenceAt(pageText, start, minOf(end, start + 1))
        val endSentence = if (end > start + 1) {
            com.lexpira.core.dictionary.extraction.TextWindows.sentenceAt(pageText, (end - 1).coerceAtLeast(start), end)
        } else {
            null
        }
        val combined = if (endSentence != null && startSentence != endSentence) {
            buildEnclosingRange(pageText, start, end, startSentence, endSentence)
        } else {
            startSentence
        }
        return PdfTextCleaner.cleanExtractedText(combined, preserveParagraphBreaks = false)
    }

    private fun buildEnclosingRange(
        pageText: String,
        matchStart: Int,
        matchEnd: Int,
        firstSentence: String,
        lastSentence: String,
    ): String {
        val sIdx = pageText.lastIndexOf(firstSentence, startIndex = matchStart).takeIf { it >= 0 } ?: matchStart
        val eIdx = pageText.indexOf(lastSentence, startIndex = (matchEnd - lastSentence.length).coerceAtLeast(0))
            .let { if (it >= 0) it + lastSentence.length else matchEnd }
        return if (eIdx > sIdx) pageText.substring(sIdx, eIdx) else "$firstSentence $lastSentence"
    }

    private fun buildPayloadPreview(
        request: ContextualExplanationRequest,
        providerName: String,
        strings: AppStrings,
    ): String = buildString {
        appendLine(strings.reader.sendPreviewHeader(providerName))
        appendLine()
        appendLine(strings.reader.sendPreviewSelected(request.selectedWord))
        request.sourceSentence?.let { appendLine(strings.reader.sendPreviewSentence(it)) }
        request.targetLanguage?.let { appendLine(strings.reader.sendPreviewLang(it)) }
        appendLine()
        append(strings.reader.sendPreviewFooter)
    }

    override fun onCleared() {
        positionSaveJob?.cancel()
        session?.close()
        super.onCleared()
    }

    private fun AppError.toUiError(strings: AppStrings): UiState = when (this) {
        is AppError.DocumentCorrupted -> UiState.Error(message, recoverable = true)
        is AppError.DocumentProtected -> UiState.PasswordRequired(message)
        is AppError.PermissionRevoked -> UiState.Error(message, recoverable = true)
        is AppError.NotFound -> UiState.Error(message, recoverable = true)
        else -> UiState.Error(strings.reader.openDocFailed, recoverable = true)
    }

    private fun AppError.toUserMessage(
        strings: AppStrings,
        providerName: String = strings.common.navAi,
    ): String = when (this) {
        is AppError.FeatureUnavailable -> message.ifBlank { strings.reader.aiExplanationFailed }
        is AppError.InvalidResponse -> message.ifBlank { strings.reader.aiExplanationFailed }
        is AppError.Unknown -> message.ifBlank { strings.reader.aiExplanationFailed }
        is AppError.Authentication,
        is AppError.TermsNotAccepted,
        is AppError.RateLimited,
        is AppError.QuotaExceeded,
        is AppError.Timeout,
        is AppError.Network,
        is AppError.Http -> strings.formatAiError(this, providerName)
        else -> strings.reader.aiExplanationFailed
    }

    private fun AppError.canOpenSettings(): Boolean = when (this) {
        is AppError.TermsNotAccepted,
        is AppError.Authentication,
        is AppError.FeatureUnavailable,
        is AppError.Timeout,
        is AppError.InvalidResponse -> true
        is AppError.Http -> code in setOf(400, 401, 403, 404)
        else -> false
    }

    companion object {
        private const val POSITION_SAVE_DEBOUNCE_MS = 800L
        const val MAX_SELECTION_CHARS = 3000
        const val MAX_SENTENCE_CHARS = 1500
    }
}
