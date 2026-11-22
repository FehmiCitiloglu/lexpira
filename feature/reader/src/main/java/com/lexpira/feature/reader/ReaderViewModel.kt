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
import com.lexpira.core.document.DocumentSession
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.document.SearchHit
import com.lexpira.core.input.HoverWordResult
import com.lexpira.core.pdf.AndroidxPdfSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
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
    private val sourceResolver: com.lexpira.core.dictionary.repository.VocabularySourceResolver,
    private val database: com.lexpira.core.database.LexpiraDatabase,
    private val languagePreferences: com.lexpira.core.dictionary.language.LanguagePreferences,
    private val pdfSharing: PdfShareService,
    private val localSummary: com.lexpira.core.dictionary.language.LocalSummaryService,
    private val vocabularyCaptureRepository: com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository,
    private val hoverOrchestrator: HoverTranslationOrchestrator,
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
            val hasAppearanceOverride: Boolean = false,
            val initialPageIndex: Int,
            val initialPageOffsetFraction: Float = 0f,
            val initialPageHeightPoints: Float = 0f,
            val initialZoom: Float,
        ) : UiState
    }

    data class SearchUiState(
        val query: String = "",
        val hits: List<SearchHit> = emptyList(),
        val activeHitIndex: Int = -1,
        val isSearching: Boolean = false,
    ) {
        val activeHit: SearchHit? get() = hits.getOrNull(activeHitIndex)
        val totalHits: Int get() = hits.size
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
                val current = _uiState.value
                if (current is UiState.Ready && !current.hasAppearanceOverride) {
                    val globalAppearance = ReadingAppearance.byId(prefs.globalAppearanceId)
                    if (current.appearance != globalAppearance) {
                        _uiState.value = current.copy(appearance = globalAppearance)
                    }
                }
            }
        }
    }

    val aiPreferences: StateFlow<AiPreferences> = preferencesStore.preferences
        .map { it.ai }
        .stateIn(
            viewModelScope,
            kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000),
            AiPreferences(),
        )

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
    private var session: DocumentSession? = null
    private var sessionPassword: String? = null
    var viewportState: android.util.SparseArray<android.os.Parcelable>? = null
        private set

    fun activeDocumentPassword(): String? = sessionPassword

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
            _shareState.value = when (val result = pdfSharing.prepare(id, annotated, password = sessionPassword)) {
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
                modelId = prefs.effectiveModelIdFor(prefs.providerId),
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

    fun recognizePage(page: Int) {
        if (!languagePreferences.mlKitEnabled) {
            _ocr.value = OcrUi(message = cachedStrings.reader.enableGoogleToolsForOcr)
            return
        }
        if (_ocr.value.loading) return
        val current = session as? AndroidxPdfSession ?: return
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

    sealed interface RegionOcrUi {
        data object Hidden : RegionOcrUi
        data class ConsentRequired(
            val region: com.lexpira.core.ink.LassoRegion,
            val strokes: List<com.lexpira.core.ink.InkStroke>,
        ) : RegionOcrUi

        data class Loading(val region: com.lexpira.core.ink.LassoRegion) : RegionOcrUi
        data class Ready(
            val region: com.lexpira.core.ink.LassoRegion,
            val result: com.lexpira.core.dictionary.language.OcrPage,
            val fromInkFallback: Boolean = false,
        ) : RegionOcrUi

        data class Empty(
            val region: com.lexpira.core.ink.LassoRegion,
            val message: String,
        ) : RegionOcrUi
    }

    private val _regionOcr = MutableStateFlow<RegionOcrUi>(RegionOcrUi.Hidden)
    val regionOcr: StateFlow<RegionOcrUi> = _regionOcr.asStateFlow()
    private var regionOcrJob: Job? = null
    private var lastRegionOcrRequest: Pair<com.lexpira.core.ink.LassoRegion, List<com.lexpira.core.ink.InkStroke>>? = null

    /** Runs on-device ML Kit OCR over a lasso-selected PDF region (with handwritten ink fallback). */
    fun recognizeRegion(
        region: com.lexpira.core.ink.LassoRegion,
        pageStrokes: List<com.lexpira.core.ink.InkStroke> = emptyList(),
        selectedStrokeIds: Set<String> = emptySet(),
    ) {
        regionOcrJob?.cancel()
        val regionStrokes = RegionOcrHelper.strokesInRegion(region, pageStrokes, selectedStrokeIds)
        lastRegionOcrRequest = region to regionStrokes
        if (!languagePreferences.mlKitEnabled) {
            _regionOcr.value = RegionOcrUi.ConsentRequired(region, regionStrokes)
            return
        }
        val current = session as? AndroidxPdfSession ?: return
        val id = documentId ?: return
        val page = region.pageIndex
        if (page !in 0 until current.pageCount) return
        _regionOcr.value = RegionOcrUi.Loading(region)
        regionOcrJob = viewModelScope.launch {
            val strings = preferencesStore.currentStrings()
            try {
                val size = current.pageSizePoints(page)
                val spec = RegionOcrHelper.computeTileSpec(size.widthPoints, size.heightPoints, region.bounds)
                if (spec == null) {
                    _regionOcr.value = RegionOcrUi.Empty(region, strings.reader.regionOcrNoText)
                    return@launch
                }
                val document = database.documentDao().getById(id)
                val baseKey = "$id:${document?.contentHash}:${document?.documentRevision}:$page:" +
                    "region:${spec.tileLeft},${spec.tileTop},${spec.tileRight},${spec.tileBottom}@" +
                    "${spec.fullScaledWidth}x${spec.fullScaledHeight}"

                val pdfTileOcr = languageTools.cachedOcr(baseKey) ?: run {
                    val rawTile = current.engineDocument.getPageBitmapSource(page).use { source ->
                        source.getBitmap(spec.toFullSize(), spec.toTileRect())
                    }
                    val prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        RegionOcrHelper.ensureMinOcrBitmap(rawTile, spec.scale)
                    }
                    try {
                        languageTools.recognize(prepared.bitmap, prepared.widthPoints, prepared.heightPoints, baseKey)
                    } finally {
                        if (prepared.ownsBitmap) prepared.bitmap.recycle()
                        rawTile.recycle()
                    }
                }
                val mappedPdf = RegionOcrHelper.mapAndFilterResult(region, pdfTileOcr, spec.originPageX, spec.originPageY)
                if (mappedPdf.text.isNotBlank()) {
                    _regionOcr.value = RegionOcrUi.Ready(region = region, result = mappedPdf, fromInkFallback = false)
                    return@launch
                }

                if (regionStrokes.isNotEmpty()) {
                    val inkKey = "$baseKey:ink:${RegionOcrHelper.inkContentFingerprint(regionStrokes)}"
                    val inkTileOcr = languageTools.cachedOcr(inkKey) ?: run {
                        val (rawInk, prepared) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            val raw = RegionOcrHelper.renderInkStrokesForOcr(regionStrokes, spec)
                            raw to RegionOcrHelper.ensureMinOcrBitmap(raw, spec.scale)
                        }
                        try {
                            languageTools.recognize(prepared.bitmap, prepared.widthPoints, prepared.heightPoints, inkKey)
                        } finally {
                            if (prepared.ownsBitmap) prepared.bitmap.recycle()
                            rawInk.recycle()
                        }
                    }
                    val mappedInk = RegionOcrHelper.mapAndFilterResult(region, inkTileOcr, spec.originPageX, spec.originPageY)
                    if (mappedInk.text.isNotBlank()) {
                        _regionOcr.value = RegionOcrUi.Ready(region = region, result = mappedInk, fromInkFallback = true)
                        return@launch
                    }
                }

                _regionOcr.value = RegionOcrUi.Empty(region, strings.reader.regionOcrNoText)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _regionOcr.value = RegionOcrUi.Empty(region, strings.reader.ocrFailed)
            }
        }
    }

    /** Records explicit user consent for on-device ML Kit OCR and runs the queued region request. */
    fun enableMlKitAndRecognizePendingRegion() {
        val pending = _regionOcr.value as? RegionOcrUi.ConsentRequired ?: return
        languagePreferences.mlKitEnabled = true
        recognizeRegion(
            region = pending.region,
            pageStrokes = pending.strokes,
            selectedStrokeIds = pending.strokes.mapTo(HashSet(pending.strokes.size)) { it.id },
        )
    }

    fun retryRegionOcr() {
        val (region, strokes) = lastRegionOcrRequest ?: return
        recognizeRegion(
            region = region,
            pageStrokes = strokes,
            selectedStrokeIds = strokes.mapTo(HashSet(strokes.size)) { it.id },
        )
    }

    fun dismissRegionOcr() {
        regionOcrJob?.cancel()
        _regionOcr.value = RegionOcrUi.Hidden
    }

    /** Builds a persistent [DocumentTextAnchor] anchored to the recognized lasso region. */
    fun regionOcrAnchor(textOverride: String? = null): DocumentTextAnchor? {
        val ready = _regionOcr.value as? RegionOcrUi.Ready ?: return null
        val id = documentId ?: return null
        val page = ready.region.pageIndex
        val anchorText = textOverride?.trim()?.takeIf { it.isNotEmpty() } ?: ready.result.text.trim()
        if (anchorText.isEmpty()) return null
        val bounds = ready.region.bounds
        val quads = if (textOverride == null && ready.result.words.isNotEmpty()) {
            ready.result.words.map { w ->
                com.lexpira.core.annotation.model.TextQuad(w.left, w.top, w.right, w.bottom)
            }
        } else {
            listOf(com.lexpira.core.annotation.model.TextQuad(bounds.left, bounds.top, bounds.right, bounds.bottom))
        }
        return com.lexpira.core.annotation.anchor.AnchorBuilder(
            { "ocr-${java.util.UUID.randomUUID()}" },
            timeProvider::nowMillis,
        ).build(
            DocumentId(id),
            0,
            listOf(
                com.lexpira.core.annotation.anchor.SelectedPageSegment(
                    pageIndex = page,
                    pageText = anchorText,
                    startOffset = 0,
                    endOffset = anchorText.length,
                    quads = quads,
                    prefixText = "",
                    suffixText = "",
                )
            ),
            com.lexpira.core.annotation.model.ExtractionMethod.OCR_TEXT,
        )
    }

    /** Builds a [DictionaryRequest] for a tapped word inside the region OCR result sheet. */
    fun regionOcrWordRequest(word: com.lexpira.core.dictionary.language.OcrWord): com.lexpira.feature.dictionary.DictionaryRequest? {
        val ready = _regionOcr.value as? RegionOcrUi.Ready ?: return null
        val id = documentId ?: return null
        val page = ready.region.pageIndex
        val content = ready.result
        if (word.start < 0 || word.end > content.text.length || word.start > word.end) return null
        val anchor = com.lexpira.core.annotation.anchor.AnchorBuilder(
            { "ocr-${java.util.UUID.randomUUID()}" },
            timeProvider::nowMillis,
        ).build(
            DocumentId(id),
            0,
            listOf(
                com.lexpira.core.annotation.anchor.SelectedPageSegment(
                    pageIndex = page,
                    pageText = content.text,
                    startOffset = word.start,
                    endOffset = word.end,
                    quads = listOf(com.lexpira.core.annotation.model.TextQuad(word.left, word.top, word.right, word.bottom)),
                    prefixText = content.text.substring(maxOf(0, word.start - 64), word.start),
                    suffixText = content.text.substring(word.end, minOf(content.text.length, word.end + 64)),
                )
            ),
            com.lexpira.core.annotation.model.ExtractionMethod.OCR_TEXT,
        )
        return com.lexpira.feature.dictionary.DictionaryRequest(
            id,
            page,
            word.text,
            com.lexpira.core.dictionary.extraction.TextWindows.sentenceAt(content.text, word.start, word.end),
            anchor,
        )
    }
    enum class HoverTranslationSource { NONE, AI_CONTEXTUAL, OFFLINE_DICTIONARY, ML_KIT }

    enum class HoverAiActionState { IDLE, LOADING, READY, NEEDS_OPT_IN, NEEDS_PROVIDER, FAILED }

    enum class HoverActionCommand { AUTO, ENABLE_AI_AND_TRANSLATE, RETRY_AI, ENABLE_AND_DOWNLOAD_MLKIT, WEB_SEARCH_TRANSLATE }

    data class HoverAiTranslation(
        val wordMeaning: String,
        val sentenceTranslation: String?,
        val certainty: String,
        val lemma: String? = null,
        val partOfSpeech: String? = null,
        val ipa: String? = null,
        val alternativeMeanings: List<String> = emptyList(),
        val synonyms: List<String> = emptyList(),
        val selectedSenseId: String? = null,
        val providerName: String,
        val modelId: String,
        val fromCache: Boolean,
        val generatedAtMillis: Long,
        val detectedSourceLanguage: String? = null,
        val webSources: List<com.lexpira.core.ai.domain.TranslationWebSource> = emptyList(),
    )

    data class HoverSenseItem(
        val senseId: String,
        val partOfSpeech: String?,
        val domain: String?,
        val englishGloss: String,
        val turkishGloss: String?,
        val synonyms: List<String>,
        val example: String?,
        val evidenceNote: String?,
        val provenance: com.lexpira.core.dictionary.domain.LexicalProvenance? = null,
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
        val targetLanguage: String = "tr",
        val activeSource: HoverTranslationSource = when {
            senses.isNotEmpty() -> HoverTranslationSource.OFFLINE_DICTIONARY
            !translatedWord.isNullOrBlank() -> HoverTranslationSource.ML_KIT
            else -> HoverTranslationSource.NONE
        },
        val aiTranslation: HoverAiTranslation? = null,
        val aiActionState: HoverAiActionState = HoverAiActionState.IDLE,
        val aiProviderDisplayName: String? = null,
        val aiStatusMessage: String? = null,
        val mlKitAvailable: Boolean = false,
        val mlKitNeedsModelDownload: Boolean = false,
        val mlKitDownloading: Boolean = false,
        val mlKitStatusMessage: String? = null,
        val packMissing: Boolean = false,
        val targetLanguagePreference: String? = null,
        val detectedSourceLanguage: String? = null,
        val webSources: List<com.lexpira.core.ai.domain.TranslationWebSource> = emptyList(),
        val webSearchEnabled: Boolean = false,
    ) {
        fun summaryText(): String? =
            aiTranslation?.wordMeaning?.takeIf { it.isNotBlank() }
                ?: senses.firstOrNull()?.let { it.turkishGloss ?: it.englishGloss }
                ?: translatedWord
    }

    fun observeHoverPreview(
        candidate: HoverWordResult.Candidate,
        command: HoverActionCommand = HoverActionCommand.AUTO,
    ): Flow<HoverLexicalPreview> = hoverOrchestrator.observe(
        documentId = documentId,
        candidate = candidate,
        command = command,
        resolveProviderName = ::resolveProviderDisplayName,
        onStringsResolved = { cachedStrings = it },
    )

    suspend fun hoverPreview(candidate: HoverWordResult.Candidate): String? =
        hoverLexicalPreview(candidate).summaryText()

    suspend fun hoverLexicalPreview(candidate: HoverWordResult.Candidate): HoverLexicalPreview =
        observeHoverPreview(candidate).last()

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
            val ai = preview.aiTranslation
            val primary = preview.senses.firstOrNull()
            val primaryMeaning = ai?.wordMeaning?.takeIf { it.isNotBlank() }
                ?: listOfNotNull(primary?.turkishGloss, primary?.englishGloss)
                    .distinct()
                    .joinToString(" — ")
                    .ifBlank { preview.translatedWord ?: candidate.word }
            val alternatives = if (ai != null) {
                val dictAlternatives = preview.senses
                    .filter { it.senseId != ai.selectedSenseId }
                    .mapNotNull { sense ->
                        listOfNotNull(sense.turkishGloss, sense.englishGloss)
                            .distinct()
                            .joinToString(" — ")
                            .takeIf { it.isNotBlank() }
                    }
                (ai.alternativeMeanings + dictAlternatives).distinct().take(4)
            } else {
                preview.senses.drop(1).mapNotNull { sense ->
                    listOfNotNull(sense.turkishGloss, sense.englishGloss)
                        .distinct()
                        .joinToString(" — ")
                        .takeIf { it.isNotBlank() }
                }.take(4)
            }
            val synonyms = (ai?.synonyms.orEmpty() + preview.senses.flatMap { it.synonyms })
                .distinct()
                .take(8)
            val provenance = buildList {
                if (ai != null) {
                    add(
                        com.lexpira.core.dictionary.domain.LexicalProvenance.AiGenerated(
                            providerId = ai.providerName,
                            modelId = ai.modelId,
                            generatedAt = ai.generatedAtMillis,
                        ),
                    )
                }
                primary?.provenance?.let(::add)
                if (
                    preview.activeSource == HoverTranslationSource.ML_KIT ||
                    (ai == null && primary == null && !preview.translatedWord.isNullOrBlank())
                ) {
                    add(
                        com.lexpira.core.dictionary.domain.LexicalProvenance.MachineTranslated(
                            engineId = "mlkit",
                            engineVersion = "17.0.3",
                        ),
                    )
                }
            }
            val capture = com.lexpira.core.dictionary.domain.VocabularyCapture(
                id = java.util.UUID.randomUUID().toString(),
                surfaceForm = candidate.word,
                lemma = ai?.lemma?.takeIf { it.isNotBlank() } ?: preview.lemma,
                sourceLanguage = (preview.detectedSourceLanguage ?: preview.language).ifBlank { "en" },
                targetLanguage = preview.targetLanguage.ifBlank { "tr" },
                selectedSenseId = (ai?.selectedSenseId ?: primary?.senseId)
                    ?.let { com.lexpira.core.dictionary.domain.SenseId(it) },
                contextualMeaning = primaryMeaning,
                sourceSentence = candidate.sentence?.takeIf { it.isNotBlank() } ?: candidate.word,
                translatedSentence = ai?.sentenceTranslation ?: preview.translatedSentence,
                documentId = request.documentId,
                documentRevision = 0,
                pageIndex = candidate.pageIndex,
                documentAnchorId = request.anchor?.id?.value,
                alternativeMeanings = alternatives,
                selectedSynonyms = synonyms,
                pronunciation = (preview.ipa ?: ai?.ipa)?.let { com.lexpira.core.dictionary.domain.Pronunciation(it) },
                providerProvenance = provenance,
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

    fun setTranslationTargetLanguage(languageCode: String?) {
        val normalized = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(languageCode)
        viewModelScope.launch { preferencesStore.setTranslationTargetLanguage(normalized) }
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
                val pdfSession = opened.value
                session = pdfSession
                sessionPassword = password
                val id = documentId ?: return
                val doc = (repository.get(DocumentId(id)) as? AppResult.Ok)?.value
                val position = repository.readingPosition(DocumentId(id))
                val prefs = preferencesStore.preferences.first()
                val resolvedStrings = AppStrings.forLanguage(prefs.appLanguage)
                cachedStrings = resolvedStrings
                val overrideId = doc?.appearanceOverrideId
                val appearanceId = overrideId ?: prefs.globalAppearanceId
                val targetPage = (pendingJumpToPage ?: position?.pageIndex ?: 0)
                    .coerceIn(0, (pdfSession.pageCount - 1).coerceAtLeast(0))
                val targetOffsetFraction = if (pendingJumpToPage != null) {
                    0f
                } else {
                    (position?.pageOffsetFraction ?: 0f).coerceIn(0f, 1f)
                }
                val targetPageHeight = if (targetOffsetFraction > 0f) {
                    runCatching { pdfSession.pageSizePoints(targetPage).heightPoints }.getOrDefault(0f)
                } else {
                    0f
                }
                repository.markOpened(DocumentId(id), timeProvider.nowMillis())
                _uiState.value = UiState.Ready(
                    documentId = id,
                    title = doc?.title ?: resolvedStrings.reader.documentFallbackTitle,
                    pageCount = pdfSession.pageCount,
                    appearance = ReadingAppearance.byId(appearanceId),
                    hasAppearanceOverride = overrideId != null,
                    initialPageIndex = targetPage,
                    initialPageOffsetFraction = targetOffsetFraction,
                    initialPageHeightPoints = targetPageHeight,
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
                _uiState.value = current.copy(
                    appearance = ReadingAppearance.byId(appearanceId),
                    hasAppearanceOverride = true,
                )
            }
        }
    }

    fun resetAppearanceToGlobal() {
        val id = documentId ?: return
        viewModelScope.launch {
            repository.setAppearanceOverride(DocumentId(id), null)
            val prefs = preferencesStore.preferences.first()
            val current = _uiState.value
            if (current is UiState.Ready) {
                _uiState.value = current.copy(
                    appearance = ReadingAppearance.byId(prefs.globalAppearanceId),
                    hasAppearanceOverride = false,
                )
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
        if (state is UiState.Ready) session as? AndroidxPdfSession else null

    fun nextPage() {
        session?.navigation()?.nextPage()
    }

    fun previousPage() {
        session?.navigation()?.previousPage()
    }

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()
    private var searchJob: Job? = null

    fun search(query: String, onHitSelected: (SearchHit) -> Unit = {}) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchState.value = SearchUiState(query = query)
            return
        }
        val current = session ?: run {
            _searchState.value = SearchUiState(query = query)
            return
        }
        _searchState.value = _searchState.value.copy(
            query = query,
            isSearching = true,
        )
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            when (val hits = current.textSelection().search(query)) {
                is AppResult.Ok -> {
                    val list = hits.value
                    val activeIdx = if (list.isNotEmpty()) 0 else -1
                    _searchState.value = SearchUiState(
                        query = query,
                        hits = list,
                        activeHitIndex = activeIdx,
                        isSearching = false,
                    )
                    list.firstOrNull()?.let(onHitSelected)
                }
                is AppResult.Err -> {
                    _searchState.value = SearchUiState(
                        query = query,
                        hits = emptyList(),
                        activeHitIndex = -1,
                        isSearching = false,
                    )
                }
            }
        }
    }

    fun nextSearchHit(onHitSelected: (SearchHit) -> Unit = {}) {
        val state = _searchState.value
        if (state.hits.isEmpty()) return
        val nextIndex = if (state.activeHitIndex < 0) 0 else (state.activeHitIndex + 1) % state.hits.size
        _searchState.value = state.copy(activeHitIndex = nextIndex)
        onHitSelected(state.hits[nextIndex])
    }

    fun previousSearchHit(onHitSelected: (SearchHit) -> Unit = {}) {
        val state = _searchState.value
        if (state.hits.isEmpty()) return
        val prevIndex = if (state.activeHitIndex <= 0) state.hits.lastIndex else state.activeHitIndex - 1
        _searchState.value = state.copy(activeHitIndex = prevIndex)
        onHitSelected(state.hits[prevIndex])
    }

    fun selectSearchHit(index: Int, onHitSelected: (SearchHit) -> Unit = {}) {
        val state = _searchState.value
        if (index !in state.hits.indices) return
        _searchState.value = state.copy(activeHitIndex = index)
        onHitSelected(state.hits[index])
    }

    fun clearSearch() {
        searchJob?.cancel()
        _searchState.value = SearchUiState()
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
    private var lastExplainInputs: Triple<String, String?, ExplainSourceContext?>? = null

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
            val boundedWord = word.take(MAX_SELECTION_CHARS)
            val boundedSentence = if (prefs.contextLengthChars <= 0) {
                null
            } else {
                sentence?.take(prefs.contextLengthChars)
            }
            lastExplainInputs = Triple(boundedWord, boundedSentence, sourceContext)

            if (prefs.providerId == AiPreferences.PROVIDER_DISABLED) {
                _explanation.value = ExplanationUi.Error(
                    message = strings.reader.aiDisabledPrompt,
                    canOpenAiSettings = true,
                    sourceContext = sourceContext,
                )
                return@launch
            }
            val providerName = resolveProviderDisplayName(prefs, strings)

            val request = ContextualExplanationRequest(
                selectedWord = boundedWord,
                sourceSentence = boundedSentence,
                sourceLanguage = null,
                targetLanguage = prefs.responseLanguage,
                domainHint = null,
                providerId = prefs.providerId,
                modelId = prefs.effectiveModelIdFor(prefs.providerId),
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

    fun onChangeExplanationLanguage(languageCode: String?) {
        val normalized = com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(languageCode)
        explainJob?.cancel()
        explainJob = viewModelScope.launch {
            preferencesStore.setResponseLanguage(normalized)
            val allPrefs = preferencesStore.preferences.first()
            val prefs = allPrefs.ai
            val strings = AppStrings.forLanguage(allPrefs.appLanguage)
            cachedStrings = strings
            val providerName = resolveProviderDisplayName(prefs, strings)
            when (val current = _explanation.value) {
                is ExplanationUi.ConsentPreview -> {
                    val updated = current.pending.copy(targetLanguage = normalized)
                    _explanation.value = current.copy(
                        pending = updated,
                        payloadPreview = buildPayloadPreview(updated, providerName, strings),
                    )
                }
                is ExplanationUi.Result -> {
                    val baseWord = lastExplainInputs?.first ?: current.sourceQuote.ifBlank { current.explanation.word }
                    val baseSentence = lastExplainInputs?.second
                    val ctx = lastExplainInputs?.third ?: ExplainSourceContext(
                        anchor = current.sourceAnchor,
                        pageIndex = current.sourcePageIndex,
                        quote = current.sourceQuote,
                    )
                    val req = ContextualExplanationRequest(
                        selectedWord = baseWord,
                        sourceSentence = baseSentence,
                        sourceLanguage = null,
                        targetLanguage = normalized,
                        domainHint = null,
                        providerId = prefs.providerId,
                        modelId = prefs.effectiveModelIdFor(prefs.providerId),
                    )
                    runExplain(req, ctx, providerName)
                }
                is ExplanationUi.Error -> {
                    val base = current.retryRequest
                    if (base != null) {
                        runExplain(base.copy(targetLanguage = normalized), current.sourceContext, providerName)
                    } else {
                        val inputs = lastExplainInputs ?: return@launch
                        val req = ContextualExplanationRequest(
                            selectedWord = inputs.first,
                            sourceSentence = inputs.second,
                            sourceLanguage = null,
                            targetLanguage = normalized,
                            domainHint = null,
                            providerId = prefs.providerId,
                            modelId = prefs.modelId,
                        )
                        runExplain(req, inputs.third, providerName)
                    }
                }
                ExplanationUi.Hidden,
                ExplanationUi.Loading -> Unit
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
        val langLabel = request.targetLanguage?.let {
            com.lexpira.core.common.i18n.SupportedLanguages.displayName(it, strings.language)
        } ?: strings.aiSettings.responseLanguageAuto
        appendLine(strings.reader.sendPreviewLang(langLabel))
        appendLine()
        append(strings.reader.sendPreviewFooter)
    }

    fun isMlKitEnabled(): Boolean = languagePreferences.mlKitEnabled

    override fun onCleared() {
        positionSaveJob?.cancel()
        searchJob?.cancel()
        sessionPassword = null
        hoverOrchestrator.clearSessionCaches()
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
        internal const val SEARCH_DEBOUNCE_MS = 250L
        const val MAX_SELECTION_CHARS = 3000
        const val MAX_SENTENCE_CHARS = 1500
    }
}
