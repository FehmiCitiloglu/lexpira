package com.lexpira.feature.dictionary

import android.graphics.Bitmap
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
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.AiProviderPresets
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakePreferences(initial: AiPreferences) : UserPreferenceSource {
        val state = MutableStateFlow(UserPreferences(ai = initial))
        override val preferences: Flow<UserPreferences> = state
        override suspend fun updateAi(transform: (AiPreferences) -> AiPreferences) {
            state.value = state.value.copy(ai = transform(state.value.ai))
        }
    }

    private class FakeDao : AiMetadataDao {
        private val cache = mutableListOf<AiCacheEntity>()
        override suspend fun recordUsage(usage: AiUsageEntity) = Unit
        override fun observeRequestCount(): Flow<Int> = flowOf(0)
        override suspend fun requestCount(): Int = 0
        override suspend fun totalTokens(): Int = 0
        override suspend fun recentUsage(limit: Int): List<AiUsageEntity> = emptyList()
        override suspend fun cachedResponse(requestHash: String, documentId: String?): AiCacheEntity? =
            cache.firstOrNull { it.requestHash == requestHash && (documentId == null || it.documentId == documentId) }
        override suspend fun cacheResponse(response: AiCacheEntity) { cache += response }
        override suspend fun clearCacheForDocument(documentId: String) = Unit
        override suspend fun clearCache() = cache.clear()
        override suspend fun clearUsage() = Unit
        override suspend fun cacheEntryCount(): Int = cache.size
    }

    private class FakeProvider(
        override val providerId: String = "openai",
        override val displayName: String = "OpenAI",
    ) : AIProvider {
        val requests = mutableListOf<AIInferenceRequest>()
        private val model = AIModel(
            id = "gpt-4o-mini",
            providerId = providerId,
            capabilities = listOf(
                CapabilityClaim(AICapability.TEXT_GENERATION, CapabilityEvidence.CONFIRMED_BY_API),
                CapabilityClaim(AICapability.TEXT_TRANSLATION, CapabilityEvidence.CONFIRMED_BY_API),
            ),
        )
        override val modelDiscovery = object : AIModelDiscovery {
            override suspend fun refresh() = AppResult.ok(ModelRefreshResult(listOf(model), 0L))
            override fun cached() = ModelRefreshResult(listOf(model), 0L)
        }
        override suspend fun capabilities() = model.capabilities
        override suspend fun health() = AIProviderHealth(providerId, ProviderState.READY, 0L)
        override suspend fun termsStatus() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun termsText() = AppResult.ok("terms")
        override suspend fun acceptTerms() = AppResult.ok(TermsStatus(requiresAcceptance = false, accepted = true))
        override suspend fun complete(request: AIInferenceRequest): AppResult<AIInferenceResponse> {
            requests += request
            val json = """
                {
                  "wordMeaning": "hipotez",
                  "sentenceTranslation": "Hipotez doğrulandı.",
                  "certainty": "LIKELY"
                }
            """.trimIndent()
            return AppResult.ok(AIInferenceResponse(json, providerId, model.id, null, "stop", 5L))
        }
    }

    private class RecordingLanguageTools(
        var installedModels: Set<String> = emptySet(),
    ) : LanguageTools {
        val downloaded = mutableListOf<String>()
        override suspend fun detect(text: String): String? = null
        override suspend fun translate(text: String, source: String, target: String): String =
            if (text == "hypothesis") "hipotez" else "Hipotez doğrulandı."
        override suspend fun models(): Set<String> = installedModels
        override suspend fun download(language: String, wifiOnly: Boolean) {
            downloaded += language
            installedModels = installedModels + language
        }
        override suspend fun remove(language: String) = Unit
        override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String) = OcrPage("", emptyList())
        override suspend fun cachedOcr(key: String): OcrPage? = null
        override suspend fun clearCache() = Unit
    }

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildVm(
        prefs: AiPreferences,
        tools: LanguageTools = FakeLanguageTools(),
        langPrefs: LanguagePreferences? = null,
        webLookup: com.lexpira.core.ai.domain.WebLexicalLookupClient = com.lexpira.core.ai.domain.NoOpWebLexicalLookupClient,
    ): Triple<TranslationViewModel, FakePreferences, FakeProvider> {
        val fakePrefs = FakePreferences(prefs)
        val provider = FakeProvider()
        val registry = DefaultAIProviderRegistry(setOf(provider), fakePrefs)
        val time = object : TimeProvider { override fun nowMillis() = 42L }
        val dao = FakeDao()
        val service = ContextualTranslationService(
            registry = registry,
            router = DefaultAiRequestRouter(registry),
            cache = AiResponseCache(dao, time),
            usage = AiUsageRecorder(dao, time),
            preferences = fakePrefs,
            time = time,
            webLookup = webLookup,
        )
        val vm = TranslationViewModel(tools, service, fakePrefs, langPrefs)
        return Triple(vm, fakePrefs, provider)
    }

    @Test
    fun `requestAiTranslation translates immediately when rememberConsent is true and resolves target language`() = runTest(dispatcher) {
        val (vm, _, provider) = buildVm(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                showDataPreview = true,
                responseLanguage = "German",
                sendSelectedTextOnly = false,
            ),
        )
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.requestAiTranslation(req, "en", null)
        advanceUntilIdle()

        assertNull(vm.state.value.preview)
        assertEquals("de", vm.state.value.aiTargetLanguage)
        assertEquals("hipotez", vm.state.value.ai?.interpretation?.wordMeaning)
        assertEquals(1, provider.requests.size)
        assertEquals("de", provider.requests.single().targetLanguage)
    }

    @Test
    fun `requestAiTranslation surfaces 1-tap enablement when cloud is off and enableCloudAndTranslate activates it`() = runTest(dispatcher) {
        val (vm, prefs, provider) = buildVm(
            AiPreferences(
                providerId = "openai",
                customProviders = listOf(AiProviderPresets.findTemplate("openai")!!.toProfile()),
                cloudProcessingEnabled = false,
                rememberConsent = false,
                sendSelectedTextOnly = true,
            ),
        )
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.requestAiTranslation(req, "en", null)
        advanceUntilIdle()

        assertTrue(vm.state.value.needsAiSetup)
        assertEquals("OpenAI", vm.state.value.canEnableCloudProviderName)
        assertTrue(provider.requests.isEmpty())

        vm.enableCloudAndTranslate(req, "en", null, rememberConsent = true)
        advanceUntilIdle()

        val updated = prefs.state.value.ai
        assertTrue(updated.cloudProcessingEnabled)
        assertFalse(updated.sendSelectedTextOnly)
        assertTrue(updated.rememberConsent)
        assertEquals("hipotez", vm.state.value.ai?.interpretation?.wordMeaning)
        assertFalse(vm.state.value.needsAiSetup)
    }

    @Test
    fun `preview dialog confirm with rememberChoice persists consent and completes translation`() = runTest(dispatcher) {
        val (vm, prefs, _) = buildVm(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = false,
                showDataPreview = true,
                sendSelectedTextOnly = false,
            ),
        )
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.requestAiTranslation(req, "en", null)
        advanceUntilIdle()

        assertNotNull(vm.state.value.preview)
        vm.confirm("doc-1", rememberChoice = true)
        advanceUntilIdle()

        assertTrue(prefs.state.value.ai.rememberConsent)
        assertEquals("hipotez", vm.state.value.ai?.interpretation?.wordMeaning)
    }

    @Test
    fun `enableAndDownloadMlKit enables ML Kit downloads missing models and translates word and sentence`() = runTest(dispatcher) {
        val app = RuntimeEnvironment.getApplication()
        val langPrefs = LanguagePreferences(app).apply {
            mlKitEnabled = false
            wifiOnly = false
        }
        val tools = RecordingLanguageTools(installedModels = emptySet())
        val (vm, _, _) = buildVm(AiPreferences(), tools = tools, langPrefs = langPrefs)
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.enableAndDownloadMlKit(req, "en")
        advanceUntilIdle()

        assertTrue(langPrefs.mlKitEnabled)
        assertEquals(listOf("tr"), tools.downloaded)
        assertEquals("tr", vm.state.value.offlineTargetLanguage)
        assertEquals("hipotez", vm.state.value.offlineMeaning)
        assertEquals("Hipotez doğrulandı.", vm.state.value.offlineText)
        assertFalse(vm.state.value.needsMlKitDownload)
    }

    @Test
    fun `setTargetLanguage persists preference and retranslates into German`() = runTest(dispatcher) {
        val (vm, prefs, provider) = buildVm(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                showDataPreview = false,
                translationTargetLanguage = "tr",
            ),
        )
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.requestAiTranslation(req, "en", null)
        advanceUntilIdle()
        assertEquals("tr", provider.requests.last().targetLanguage)

        vm.setTargetLanguage("de", req, "en", null)
        advanceUntilIdle()

        assertEquals("de", prefs.state.value.ai.translationTargetLanguage)
        assertEquals("de", vm.state.value.aiTargetLanguage)
        assertEquals("de", vm.state.value.targetLanguagePreference)
        assertEquals("de", provider.requests.last().targetLanguage)
    }

    @Test
    fun `autoTranslateSelection handles auto source and passage selection`() = runTest(dispatcher) {
        val (vm, _, provider) = buildVm(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                showDataPreview = false,
                translationTargetLanguage = "fr",
            ),
        )
        val longPassage = "Das wissenschaftliche Verständnis wächst durch präzise Methodik und Experimente."
        val req = DictionaryRequest("doc-2", 1, longPassage, longPassage)

        vm.autoTranslateSelection(req, "auto", null, isPassage = true)
        advanceUntilIdle()

        assertEquals("fr", vm.state.value.aiTargetLanguage)
        assertEquals("fr", provider.requests.single().targetLanguage)
        assertNotNull(vm.state.value.ai)
    }

    @Test
    fun `searchWebAndTranslate enables web search preference and populates webSources`() = runTest(dispatcher) {
        val fakeWeb = object : com.lexpira.core.ai.domain.WebLexicalLookupClient {
            override suspend fun lookup(query: String, sourceLanguage: String?, targetLanguage: String) = listOf(
                com.lexpira.core.ai.domain.WebLookupSource(
                    provider = "Wiktionary",
                    title = "hypothesis",
                    snippet = "A proposed explanation.",
                    url = "https://en.wiktionary.org/wiki/hypothesis",
                ),
            )
        }
        val (vm, prefs, provider) = buildVm(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                showDataPreview = false,
                webSearchForTranslation = false,
                translationTargetLanguage = "de",
            ),
            webLookup = fakeWeb,
        )
        val req = DictionaryRequest("doc-1", 0, "hypothesis", "The hypothesis held.")

        vm.searchWebAndTranslate(req, "en", null)
        advanceUntilIdle()

        assertTrue(prefs.state.value.ai.webSearchForTranslation)
        assertTrue(vm.state.value.webSearchEnabled)
        assertEquals(1, vm.state.value.webSources.size)
        assertEquals("Wiktionary", vm.state.value.webSources.single().provider)
        assertEquals("de", provider.requests.single().targetLanguage)
    }

    @Test
    fun `offline translates non-EN-TR pair de to fr using ML Kit models`() = runTest(dispatcher) {
        val app = RuntimeEnvironment.getApplication()
        val langPrefs = LanguagePreferences(app).apply {
            mlKitEnabled = true
            wifiOnly = false
        }
        val tools = object : LanguageTools {
            override suspend fun detect(text: String): String? = "de"
            override suspend fun translate(text: String, source: String, target: String): String =
                "$source->$target:$text"
            override suspend fun models(): Set<String> = setOf("de", "fr")
            override suspend fun download(language: String, wifiOnly: Boolean) = Unit
            override suspend fun remove(language: String) = Unit
            override suspend fun recognize(bitmap: Bitmap, widthPoints: Float, heightPoints: Float, key: String) =
                OcrPage("", emptyList())
            override suspend fun cachedOcr(key: String): OcrPage? = null
            override suspend fun clearCache() = Unit
        }
        val (vm, _, _) = buildVm(
            AiPreferences(translationTargetLanguage = "fr"),
            tools = tools,
            langPrefs = langPrefs,
        )
        val req = DictionaryRequest("doc-de", 0, "Möglichkeit", "Eine gute Möglichkeit.")

        vm.offline(req, "auto")
        advanceUntilIdle()

        assertEquals("fr", vm.state.value.offlineTargetLanguage)
        assertEquals("de", vm.state.value.detectedSourceLanguage)
        assertEquals("de->fr:Möglichkeit", vm.state.value.offlineMeaning)
        assertEquals("de->fr:Eine gute Möglichkeit.", vm.state.value.offlineText)
    }
}
