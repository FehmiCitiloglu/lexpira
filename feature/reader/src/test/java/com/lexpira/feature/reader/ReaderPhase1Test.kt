package com.lexpira.feature.reader

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIInferenceRequest
import com.lexpira.core.ai.api.AIInferenceResponse
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIModelDiscovery
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderHealth
import com.lexpira.core.ai.api.CapabilityClaim
import com.lexpira.core.ai.api.CapabilityEvidence
import com.lexpira.core.ai.api.ModelRefreshResult
import com.lexpira.core.ai.api.ProviderState
import com.lexpira.core.ai.api.TermsStatus
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.ai.domain.ContextualTranslationService
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.ai.domain.DefaultAiRequestRouter
import com.lexpira.core.ai.domain.ExplainWordService
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryRepository
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.language.GoogleToolsRuntime
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.LocalSummaryService
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.dictionary.repository.VocabularySourceResolver
import com.lexpira.core.document.DefaultDocumentRepository
import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentEngineCapabilities
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentMetadataReader
import com.lexpira.core.document.DocumentSession
import com.lexpira.core.document.DocumentSource
import com.lexpira.core.document.DocumentTechnicalMetadata
import com.lexpira.core.document.LinearPageGeometryMapper
import com.lexpira.core.document.MutablePageNavigationController
import com.lexpira.core.document.OpenDocumentRequest
import com.lexpira.core.document.PageGeometryMapper
import com.lexpira.core.document.PageNavigationController
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageSize
import com.lexpira.core.document.ReadingPosition
import com.lexpira.core.document.SearchHit
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.document.WordHit
import com.lexpira.core.ink.BrushSpec
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkStroke
import com.lexpira.core.pdf.AnnotationExportService
import com.lexpira.core.pdf.TextMarkPdfExportService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp")
class ReaderPhase1Test {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: LexpiraDatabase
    private lateinit var repository: DefaultDocumentRepository
    private val fixedTime = object : TimeProvider {
        var now = 10_000L
        override fun nowMillis(): Long = now
    }

    private class FakePreferences(initial: UserPreferences = UserPreferences()) : UserPreferenceSource {
        val state = MutableStateFlow(initial)
        override val preferences: Flow<UserPreferences> = state
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            state.value = state.value.copy(ai = transform(state.value.ai))
        }
    }

    private class FakeProvider : AIProvider {
        override val providerId: String = "openai"
        override val displayName: String = "OpenAI"
        private val model = AIModel(
            id = "gpt-test",
            providerId = providerId,
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                CapabilityClaim(AICapability.CONTEXT_EXPLANATION, CapabilityEvidence.CONFIRMED_BY_API),
            ),
        )
        override val modelDiscovery: AIModelDiscovery = object : AIModelDiscovery {
            override suspend fun refresh() = AppResult.ok(ModelRefreshResult(listOf(model), 0L))
            override fun cached() = ModelRefreshResult(listOf(model), 0L)
        }
        override suspend fun capabilities() = model.capabilities
        override suspend fun health() = AIProviderHealth(providerId, ProviderState.READY, 0L)
        override suspend fun termsStatus() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun termsText() = AppResult.ok("terms")
        override suspend fun acceptTerms() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> =
            AppResult.ok(AIInferenceResponse("Explanation", providerId, model.id, null, "stop", 5L))
    }

    private class FakeLanguageTools : LanguageTools {
        override suspend fun detect(text: String): String = "en"
        override suspend fun translate(text: String, source: String, target: String): String = text
        override suspend fun models(): Set<String> = setOf("en", "tr")
        override suspend fun download(language: String, wifiOnly: Boolean) = Unit
        override suspend fun remove(language: String) = Unit
        override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String): OcrPage =
            OcrPage("", emptyList())
        override suspend fun cachedOcr(key: String): OcrPage? = null
        override suspend fun clearCache() = Unit
    }

    private class FakeDictionaryRepo : DictionaryRepository {
        override suspend fun installedPacks(): List<DictionaryPack> = emptyList()
        override suspend fun lookup(surfaceForm: String, language: String): AppResult<DictionaryLookup> =
            AppResult.ok(DictionaryLookup(surfaceForm, surfaceForm.lowercase(), listOf(surfaceForm.lowercase()), emptyList(), packMissing = false))
        override suspend fun search(query: String, language: String, limit: Int): AppResult<List<LexicalEntry>> =
            AppResult.ok(emptyList())
        override suspend fun sensesFor(normalizedLemma: String, language: String): List<LexicalSense> = emptyList()
    }

    private class FakeInkRepo : InkRepository {
        override fun strokesForDocument(documentId: String): Flow<List<InkStroke>> = flowOf(emptyList())
        override suspend fun strokesForPage(documentId: String, pageIndex: Int): List<InkStroke> = emptyList()
        override suspend fun saveStrokes(strokes: List<InkStroke>) = Unit
        override suspend fun deleteStrokes(documentId: String, strokeIds: List<String>) = Unit
        override suspend fun strokeCount(documentId: String): Int = 0
        override fun brushPresets(): Flow<List<BrushSpec>> = flowOf(emptyList())
        override suspend fun saveBrushPreset(preset: BrushSpec) = Unit
        override suspend fun deleteBrushPreset(presetId: String) = Unit
    }

    private class FakeSession(
        override val pageCount: Int = 10,
        private val searchResponder: (String) -> List<SearchHit> = { emptyList() },
    ) : DocumentSession {
        val searchedQueries = mutableListOf<String>()
        private val nav = MutablePageNavigationController { pageCount }
        override var isClosed: Boolean = false
        override suspend fun pageSizePoints(pageIndex: Int): PageSize = PageSize(612f, 792f)
        override fun geometry(): PageGeometryMapper = LinearPageGeometryMapper
        override fun navigation(): PageNavigationController = nav
        override fun close() { isClosed = true }
        override fun textSelection(): TextSelectionProvider = object : TextSelectionProvider {
            override suspend fun pageText(pageIndex: Int): AppResult<String> = AppResult.Ok("Sample text on page $pageIndex.")
            override suspend fun wordAt(pageIndex: Int, pageX: Float, pageY: Float): AppResult<WordHit?> = AppResult.Ok(null)
            override suspend fun sentenceContaining(pageIndex: Int, charIndex: Int): AppResult<String?> = AppResult.Ok(null)
            override suspend fun search(query: String, maxResults: Int): AppResult<List<SearchHit>> {
                searchedQueries += query
                return AppResult.Ok(searchResponder(query))
            }
        }
    }

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DefaultDocumentRepository(
            context = context,
            documentDao = db.documentDao(),
            readingPositionDao = db.readingPositionDao(),
            annotationDao = db.annotationDao(),
            inkStrokeDao = db.inkStrokeDao(),
            aiMetadataDao = db.aiMetadataDao(),
            metadataReader = object : DocumentMetadataReader {
                override suspend fun read(source: DocumentSource, localFile: File?): AppResult<DocumentTechnicalMetadata> =
                    AppResult.Ok(DocumentTechnicalMetadata(pageCount = 10, title = "Imported Paper", isPasswordProtected = false))
            },
            timeProvider = fixedTime,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun buildReaderViewModel(
        prefs: UserPreferenceSource,
        session: FakeSession,
    ): ReaderViewModel {
        val context = RuntimeEnvironment.getApplication()
        val engine = object : DocumentEngine {
            override val engineId: String = "fake-engine"
            override val capabilities = DocumentEngineCapabilities(true, true, true, false, false, false)
            override suspend fun open(request: OpenDocumentRequest): AppResult<DocumentSession> = AppResult.Ok(session)
        }
        val provider = FakeProvider()
        val registry = DefaultAIProviderRegistry(setOf(provider), prefs)
        val router = DefaultAiRequestRouter(registry)
        val cache = AiResponseCache(db.aiMetadataDao(), fixedTime)
        val usage = AiUsageRecorder(db.aiMetadataDao(), fixedTime)
        val explain = ExplainWordService(registry, router, cache, usage, prefs, fixedTime)
        val langPrefs = LanguagePreferences(context)
        val langTools = FakeLanguageTools()
        val normalizer = DefaultWordNormalizer()
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao(), db.commentDao())
        val annotations = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        val sourceResolver = VocabularySourceResolver(db, annotations, normalizer, fixedTime)
        val share = PdfShareService(
            context = context,
            documents = repository,
            ink = FakeInkRepo(),
            annotations = annotations,
            inkExport = AnnotationExportService(context),
            marksExport = TextMarkPdfExportService(context),
        )
        val localSummary = LocalSummaryService(context, GoogleToolsRuntime(context, langPrefs))
        val vocabRepo = RoomVocabularyCaptureRepository(db, normalizer, indexer)
        val translationService = ContextualTranslationService(registry, router, cache, usage, prefs, fixedTime)
        val hover = HoverTranslationOrchestrator(
            contextualTranslationService = translationService,
            dictionaryRepository = FakeDictionaryRepo(),
            languageTools = langTools,
            languagePreferences = langPrefs,
            preferencesStore = prefs,
        )
        return ReaderViewModel(
            repository = repository,
            engine = engine,
            explainWordService = explain,
            preferencesStore = prefs,
            timeProvider = fixedTime,
            languageTools = langTools,
            sourceResolver = sourceResolver,
            database = db,
            languagePreferences = langPrefs,
            pdfSharing = share,
            localSummary = localSummary,
            vocabularyCaptureRepository = vocabRepo,
            hoverOrchestrator = hover,
        )
    }

    @Test
    fun `SearchPanel displays active match counter, navigates next and previous, and selects from hit list`() {
        val hits = listOf(
            SearchHit(pageIndex = 0, charStart = 0, charEnd = 7, context = "First quantum match", bounds = listOf(PageRect(10f, 10f, 80f, 24f))),
            SearchHit(pageIndex = 2, charStart = 5, charEnd = 12, context = "Second quantum match", bounds = listOf(PageRect(20f, 40f, 90f, 54f))),
            SearchHit(pageIndex = 5, charStart = 2, charEnd = 9, context = "Third quantum match", bounds = listOf(PageRect(30f, 60f, 100f, 74f))),
        )
        var searchState by mutableStateOf(
            ReaderViewModel.SearchUiState(query = "quantum", hits = hits, activeHitIndex = 0, isSearching = false)
        )
        var selectedIndex = -1

        compose.setContent {
            LexpiraTheme(appLanguage = AppLanguage.ENGLISH) {
                SearchPanel(
                    state = searchState,
                    onClose = {},
                    onSearch = {},
                    onNext = {
                        searchState = searchState.copy(activeHitIndex = (searchState.activeHitIndex + 1) % hits.size)
                    },
                    onPrevious = {
                        val prev = if (searchState.activeHitIndex <= 0) hits.lastIndex else searchState.activeHitIndex - 1
                        searchState = searchState.copy(activeHitIndex = prev)
                    },
                    onSelectHit = { idx ->
                        selectedIndex = idx
                        searchState = searchState.copy(activeHitIndex = idx)
                    },
                )
            }
        }

        compose.onNodeWithText("1 / 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next match").performClick()
        compose.onNodeWithText("2 / 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Previous match").performClick()
        compose.onNodeWithText("1 / 3").assertIsDisplayed()

        compose.onNodeWithContentDescription("Show search results list").performClick()
        compose.onNodeWithText("Third quantum match").assertIsDisplayed().performClick()
        assertEquals(2, selectedIndex)
        compose.onNodeWithText("3 / 3").assertIsDisplayed()
    }

    @Test
    fun `ReaderViewModel debounces search, exposes SearchHit bounds, cycles next and previous, and restores pageOffsetFraction`(): Unit = runBlocking {
        val mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        try {
            val context = RuntimeEnvironment.getApplication()
            val localDir = File(context.filesDir, "documents").apply { mkdirs() }
            val pdfFile = File(localDir, "doc-search.pdf").apply { writeBytes("%PDF-1.4\n".toByteArray()) }

            db.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-search",
                    title = "Quantum Systems",
                    sourceUri = "content://doc-search",
                    storageMode = "COPIED",
                    localFileName = pdfFile.name,
                    sizeBytes = pdfFile.length(),
                    pageCount = 10,
                    mimeType = "application/pdf",
                    contentHash = "sha-search",
                    documentRevision = 0,
                    addedAt = 1000L,
                    lastOpenedAt = 1000L,
                )
            )
            repository.saveReadingPosition(
                DocumentId("doc-search"),
                ReadingPosition(pageIndex = 3, pageOffsetFraction = 0.62f, zoom = 1.4f, updatedAt = 2000L),
            )

            val bounds1 = listOf(PageRect(12f, 24f, 88f, 38f))
            val bounds2 = listOf(PageRect(40f, 120f, 115f, 134f))
            val session = FakeSession(pageCount = 10) { q ->
                if (q == "quantum") {
                    listOf(
                        SearchHit(pageIndex = 1, charStart = 0, charEnd = 7, context = "quantum one", bounds = bounds1),
                        SearchHit(pageIndex = 4, charStart = 10, charEnd = 17, context = "quantum two", bounds = bounds2),
                    )
                } else {
                    emptyList()
                }
            }
            val vm = buildReaderViewModel(FakePreferences(), session)

            vm.open("doc-search")
            val ready = withTimeout(5_000) {
                vm.uiState.first { it is ReaderViewModel.UiState.Ready } as ReaderViewModel.UiState.Ready
            }
            assertEquals(3, ready.initialPageIndex)
            assertEquals(0.62f, ready.initialPageOffsetFraction, 0.001f)
            assertEquals(792f, ready.initialPageHeightPoints, 0.01f)
            assertEquals(1.4f, ready.initialZoom, 0.001f)

            // Debounce cancels intermediate queries before 250ms.
            val selected = mutableListOf<SearchHit>()
            vm.search("qu") { selected += it }
            mainDispatcher.scheduler.advanceTimeBy(100)
            mainDispatcher.scheduler.runCurrent()
            vm.search("quantum") { selected += it }
            mainDispatcher.scheduler.advanceTimeBy(300)
            mainDispatcher.scheduler.runCurrent()
            withTimeout(5_000) {
                vm.searchState.first { !it.isSearching && it.totalHits == 2 }
            }

            assertEquals(listOf("quantum"), session.searchedQueries)
            assertEquals(2, vm.searchState.value.totalHits)
            assertEquals(0, vm.searchState.value.activeHitIndex)
            assertEquals(bounds1, vm.searchState.value.activeHit?.bounds)

            vm.nextSearchHit { selected += it }
            assertEquals(1, vm.searchState.value.activeHitIndex)
            assertEquals(bounds2, vm.searchState.value.activeHit?.bounds)

            vm.nextSearchHit { selected += it }
            assertEquals(0, vm.searchState.value.activeHitIndex)

            vm.previousSearchHit { selected += it }
            assertEquals(1, vm.searchState.value.activeHitIndex)

            vm.clearSearch()
            assertEquals(0, vm.searchState.value.totalHits)
            assertEquals(-1, vm.searchState.value.activeHitIndex)
            pdfFile.delete()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `ReaderViewModel honors prefs contextLengthChars without enforcing a 1500-char minimum`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val prefs = FakePreferences(
                UserPreferences(
                    ai = AiPreferences(
                        providerId = "openai",
                        cloudProcessingEnabled = true,
                        sendSelectedTextOnly = false,
                        showDataPreview = true,
                        rememberConsent = false,
                        contextLengthChars = 85,
                    )
                )
            )
            val vm = buildReaderViewModel(prefs, FakeSession())
            val longSentence = "A".repeat(400) + " synaptic plasticity."
            vm.onExplainSelection(selectedText = "plasticity", pageIndex = 0, sentenceHint = longSentence)
            advanceUntilIdle()

            val preview = vm.explanation.value as ReaderViewModel.ExplanationUi.ConsentPreview
            assertNotNull(preview.pending.sourceSentence)
            assertTrue(
                "Expected sentence capped at 85 chars, got ${preview.pending.sourceSentence?.length}",
                (preview.pending.sourceSentence?.length ?: 999) <= 85,
            )

            prefs.updateAi { it.copy(contextLengthChars = 0) }
            vm.onExplainSelection(selectedText = "plasticity", pageIndex = 0, sentenceHint = longSentence)
            advanceUntilIdle()
            val zeroPreview = vm.explanation.value as ReaderViewModel.ExplanationUi.ConsentPreview
            assertNull(zeroPreview.pending.sourceSentence)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `DefaultDocumentRepository sorts by real PROGRESS_DESC, preserves progress during search, detects duplicates, and clears AI cache on delete`() = runBlocking {
        db.documentDao().upsert(
            DocumentEntity("d-low", "Neuro Alpha", "content://low", "COPIED", "low.pdf", 100, 100, "application/pdf", "h1", 0, 100, 3000)
        )
        db.documentDao().upsert(
            DocumentEntity("d-high", "Neuro Beta", "content://high", "COPIED", "high.pdf", 100, 10, "application/pdf", "h2", 0, 100, 1000)
        )
        db.documentDao().upsert(
            DocumentEntity("d-mid", "Neuro Gamma", "content://mid", "COPIED", "mid.pdf", 100, 20, "application/pdf", "h3", 0, 100, 2000)
        )
        repository.saveReadingPosition(DocumentId("d-low"), ReadingPosition(pageIndex = 4, pageOffsetFraction = 0f, zoom = 1f, updatedAt = 1L))   // 5/100 = 5%
        repository.saveReadingPosition(DocumentId("d-mid"), ReadingPosition(pageIndex = 9, pageOffsetFraction = 0f, zoom = 1f, updatedAt = 1L))   // 10/20 = 50%
        repository.saveReadingPosition(DocumentId("d-high"), ReadingPosition(pageIndex = 8, pageOffsetFraction = 0f, zoom = 1f, updatedAt = 1L))  // 9/10 = 90%

        val sortedByProgress = repository.observeLibrary(LibrarySort.PROGRESS_DESC).first()
        assertEquals(listOf("d-high", "d-mid", "d-low"), sortedByProgress.map { it.id.value })

        // Library search must join reading_positions (no 0% reset) AND honor active sort.
        val searchResults = repository.search("Neuro", LibrarySort.PROGRESS_DESC).first()
        assertEquals(listOf("d-high", "d-mid", "d-low"), searchResults.map { it.id.value })
        assertEquals(0.80f, searchResults.first().progress, 0.01f)
        assertEquals(0.45f, searchResults[1].progress, 0.01f)
        assertEquals(0.04f, searchResults[2].progress, 0.01f)

        // Duplicate PDF detection via SHA-256 contentHash (different file URIs, identical bytes).
        val cacheDir = RuntimeEnvironment.getApplication().cacheDir
        val pdfBytes = "%PDF-1.4\n%duplicate-check-payload\n".toByteArray()
        val file1 = File(cacheDir, "dup_a.pdf").apply { writeBytes(pdfBytes) }
        val file2 = File(cacheDir, "dup_b.pdf").apply { writeBytes(pdfBytes) }
        try {
            val firstImport = (repository.importFromUriWithStatus(Uri.fromFile(file1), copyToStorage = true) as AppResult.Ok).value
            assertFalse(firstImport.wasDuplicate)

            val dupByHash = (repository.importFromUriWithStatus(Uri.fromFile(file2), copyToStorage = true) as AppResult.Ok).value
            assertTrue(dupByHash.wasDuplicate)
            assertEquals(firstImport.document.id, dupByHash.document.id)

            // Deleting a document must clear its AI response cache while keeping other documents' cache intact.
            db.aiMetadataDao().cacheResponse(
                AiCacheEntity(
                    documentId = firstImport.document.id.value,
                    provider = "openai",
                    model = "gpt",
                    requestHash = "req-1",
                    contextHash = "ctx-1",
                    createdAt = 100L,
                    response = "cached-1",
                )
            )
            db.aiMetadataDao().cacheResponse(
                AiCacheEntity(
                    documentId = "d-high",
                    provider = "openai",
                    model = "gpt",
                    requestHash = "req-2",
                    contextHash = "ctx-2",
                    createdAt = 100L,
                    response = "cached-2",
                )
            )
            assertTrue(repository.delete(firstImport.document.id) is AppResult.Ok)
            assertNull(db.aiMetadataDao().cachedResponse("req-1", firstImport.document.id.value))
            assertNotNull(db.aiMetadataDao().cachedResponse("req-2", "d-high"))
        } finally {
            file1.delete()
            file2.delete()
        }
    }
}
