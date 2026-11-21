package com.lexpira.feature.reader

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
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.AiPreferences
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.database.dao.AiMetadataDao
import com.lexpira.core.database.entity.AiCacheEntity
import com.lexpira.core.database.entity.AiUsageEntity
import com.lexpira.core.dictionary.domain.DictionaryLookup
import com.lexpira.core.dictionary.domain.DictionaryPack
import com.lexpira.core.dictionary.domain.DictionaryRepository
import com.lexpira.core.dictionary.domain.EntryId
import com.lexpira.core.dictionary.domain.LexicalEntry
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.LexicalSense
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.domain.TranslatedGloss
import com.lexpira.core.dictionary.language.LanguagePreferences
import com.lexpira.core.dictionary.language.LanguageTools
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.input.HoverWordResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoverTranslationOrchestratorTest {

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
        var responder: (AIInferenceRequest) -> AppResult<AIInferenceResponse> = {
            AppResult.ok(
                AIInferenceResponse(
                    text = """
                        {
                          "wordMeaning": "ikincil",
                          "sentenceTranslation": "İkincil hipotez test edildi.",
                          "certainty": "LIKELY",
                          "lemma": "ancillary",
                          "partOfSpeech": "adjective",
                          "ipa": "/ˈænsəlɛri/",
                          "alternativeMeanings": ["yardımcı"],
                          "synonyms": ["auxiliary", "supporting"]
                        }
                    """.trimIndent(),
                    providerId = providerId,
                    modelId = "gpt-4o-mini",
                    usage = null,
                    finishReason = "stop",
                    latencyMillis = 12L,
                ),
            )
        },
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
            return responder(request)
        }
    }

    private class FakeDictionary(
        private val lookupFn: (surface: String, lang: String) -> DictionaryLookup,
    ) : DictionaryRepository {
        val requestedLanguages = mutableListOf<Pair<String, String>>()
        override suspend fun lookup(surfaceForm: String, language: String): AppResult<DictionaryLookup> {
            requestedLanguages += surfaceForm to language
            return AppResult.ok(lookupFn(surfaceForm, language))
        }
        override suspend fun installedPacks(): List<DictionaryPack> = emptyList()
        override suspend fun search(query: String, language: String, limit: Int) = AppResult.ok(emptyList<LexicalEntry>())
        override suspend fun sensesFor(normalizedLemma: String, language: String) = emptyList<LexicalSense>()
    }

    private class FakeLangTools(
        var installedModels: Set<String> = emptySet(),
        var detected: String? = null,
    ) : LanguageTools {
        val downloaded = mutableListOf<String>()
        override suspend fun detect(text: String): String? = detected
        override suspend fun translate(text: String, source: String, target: String): String =
            "ml:$source->$target:$text"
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

    private fun sampleEntry(word: String, lang: String, trGloss: String? = "kurum"): LexicalEntry {
        val prov = LexicalProvenance.Dataset("test", "1", "CC0", "Test")
        val sense = LexicalSense(
            id = SenseId("s-$word"),
            lexicalEntryId = EntryId(word),
            partOfSpeech = PartOfSpeech.NOUN,
            gloss = "English definition of $word",
            translatedGlosses = if (trGloss != null) listOf(TranslatedGloss("tr", trGloss, prov)) else emptyList(),
            domain = null,
            usageLabels = emptyList(),
            synonyms = emptyList(),
            antonyms = emptyList(),
            examples = emptyList(),
            provenance = prov,
            sourceSenseId = "s-$word",
        )
        return LexicalEntry(EntryId(word), lang, word, word, word, null, null, emptyList(), listOf(sense), prov)
    }

    private fun buildOrchestrator(
        aiPrefs: AiPreferences = AiPreferences(providerId = "openai", cloudProcessingEnabled = true, rememberConsent = true, sendSelectedTextOnly = false),
        provider: FakeProvider = FakeProvider(),
        dictionary: FakeDictionary = FakeDictionary { s, l -> DictionaryLookup(s, s, listOf(s), emptyList(), false) },
        tools: FakeLangTools = FakeLangTools(),
        mlKitEnabled: Boolean = false,
    ): Triple<HoverTranslationOrchestrator, FakePreferences, LanguagePreferences> {
        val prefs = FakePreferences(aiPrefs)
        val registry = DefaultAIProviderRegistry(setOf(provider), prefs)
        val time = object : TimeProvider { override fun nowMillis() = 1_000L }
        val service = ContextualTranslationService(
            registry = registry,
            router = DefaultAiRequestRouter(registry),
            cache = AiResponseCache(FakeDao(), time),
            usage = AiUsageRecorder(FakeDao(), time),
            preferences = prefs,
            time = time,
        )
        val langPrefs = LanguagePreferences(RuntimeEnvironment.getApplication()).apply {
            this.mlKitEnabled = mlKitEnabled
            this.autoDetect = true
            this.wifiOnly = false
        }
        val orchestrator = HoverTranslationOrchestrator(
            contextualTranslationService = service,
            dictionaryRepository = dictionary,
            languageTools = tools,
            languagePreferences = langPrefs,
            preferencesStore = prefs,
        )
        return Triple(orchestrator, prefs, langPrefs)
    }

    @Test
    fun `prioritizes AI translation first emits loading then ready and serves repeat hover from session cache`() = runTest {
        val provider = FakeProvider()
        val (orchestrator, _, _) = buildOrchestrator(provider = provider)
        val candidate = HoverWordResult.Candidate(
            word = "ancillary",
            sentence = "An ancillary hypothesis was tested.",
            anchorX = 100f,
            anchorY = 100f,
        )

        val emissions = orchestrator.observe("doc-1", candidate, resolveProviderName = { _, _ -> "OpenAI" }).toList()
        assertEquals(2, emissions.size)
        assertEquals(ReaderViewModel.HoverAiActionState.LOADING, emissions[0].aiActionState)
        assertEquals(ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL, emissions[1].activeSource)
        assertEquals(ReaderViewModel.HoverAiActionState.READY, emissions[1].aiActionState)
        assertEquals("ikincil", emissions[1].aiTranslation?.wordMeaning)
        assertEquals("İkincil hipotez test edildi.", emissions[1].translatedSentence)
        assertEquals("ancillary", emissions[1].lemma)
        assertEquals(listOf("yardımcı"), emissions[1].aiTranslation?.alternativeMeanings)
        assertEquals(1, provider.requests.size)

        // Second hover on exact same word & sentence hits fast session cache without emitting LOADING or calling API again
        val second = orchestrator.observe("doc-1", candidate, resolveProviderName = { _, _ -> "OpenAI" }).toList()
        assertEquals(1, second.size)
        assertEquals(ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL, second.single().activeSource)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun `falls back to offline dictionary when AI request fails`() = runTest {
        val provider = FakeProvider(responder = { AppResult.err(AppError.Network("offline")) })
        val dict = FakeDictionary { s, l ->
            DictionaryLookup(s, s, listOf(s), listOf(sampleEntry(s, l, "kurum")), false)
        }
        val (orchestrator, _, _) = buildOrchestrator(provider = provider, dictionary = dict)
        val candidate = HoverWordResult.Candidate(
            word = "institution",
            sentence = "The institution approved it.",
            anchorX = 100f,
            anchorY = 100f,
        )

        val finalPreview = orchestrator.observe("doc-1", candidate, resolveProviderName = { _, _ -> "OpenAI" }).toList().last()
        assertEquals(ReaderViewModel.HoverTranslationSource.OFFLINE_DICTIONARY, finalPreview.activeSource)
        assertEquals(ReaderViewModel.HoverAiActionState.FAILED, finalPreview.aiActionState)
        assertEquals("kurum", finalPreview.senses.single().turkishGloss)
        assertNotNull(finalPreview.aiStatusMessage)
    }

    @Test
    fun `falls back to ML Kit Tier 3 when dictionary misses and AI is disabled`() = runTest {
        val tools = FakeLangTools(installedModels = setOf("en", "tr"))
        val (orchestrator, _, _) = buildOrchestrator(
            aiPrefs = AiPreferences(providerId = AiPreferences.PROVIDER_DISABLED),
            tools = tools,
            mlKitEnabled = true,
        )
        val candidate = HoverWordResult.Candidate(
            word = "serendipity",
            sentence = "The finding happened by serendipity.",
            anchorX = 50f,
            anchorY = 50f,
        )

        val preview = orchestrator.observe("doc-1", candidate, resolveProviderName = { _, _ -> "Disabled" }).toList().last()
        assertEquals(ReaderViewModel.HoverTranslationSource.ML_KIT, preview.activeSource)
        assertEquals(ReaderViewModel.HoverAiActionState.NEEDS_PROVIDER, preview.aiActionState)
        assertEquals("ml:en->tr:serendipity", preview.translatedWord)
        assertEquals("ml:en->tr:The finding happened by serendipity.", preview.translatedSentence)
    }

    @Test
    fun `hover language switches cleanly per word without sticky latch and 1-tap opt-in unlocks AI`() = runTest {
        val provider = FakeProvider()
        val dict = FakeDictionary { s, l ->
            if (l == "tr" && s == "gelişme") {
                DictionaryLookup(s, s, listOf(s), listOf(sampleEntry(s, "tr", null)), false)
            } else {
                DictionaryLookup(s, s, listOf(s), emptyList(), false)
            }
        }
        val (orchestrator, prefs, _) = buildOrchestrator(
            aiPrefs = AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = false,
                rememberConsent = false,
                sendSelectedTextOnly = true,
            ),
            provider = provider,
            dictionary = dict,
        )

        val enWord = HoverWordResult.Candidate("bank", "The bank is open.", 10f, 10f)
        val trWord = HoverWordResult.Candidate("gelişme", "Bu gelişme önemlidir.", 20f, 20f)

        val enPreview = orchestrator.observe("doc-1", enWord, resolveProviderName = { _, _ -> "OpenAI" }).toList().last()
        assertEquals("en", enPreview.language)
        assertEquals("tr", enPreview.targetLanguage)
        assertEquals(ReaderViewModel.HoverAiActionState.NEEDS_OPT_IN, enPreview.aiActionState)

        // Immediately hover a Turkish word -> must detect "tr" -> target "en", never stuck on "en"!
        val trPreview = orchestrator.observe("doc-1", trWord, resolveProviderName = { _, _ -> "OpenAI" }).toList().last()
        assertEquals("tr", trPreview.language)
        assertEquals("en", trPreview.targetLanguage)
        assertEquals("tr", dict.requestedLanguages.last().second)

        // 1-tap opt-in enables cloud + context + rememberConsent and completes AI translation immediately
        val optedIn = orchestrator.observe(
            documentId = "doc-1",
            candidate = enWord,
            command = ReaderViewModel.HoverActionCommand.ENABLE_AI_AND_TRANSLATE,
            resolveProviderName = { _, _ -> "OpenAI" },
        ).toList().last()

        assertTrue(prefs.state.value.ai.cloudProcessingEnabled)
        assertFalse(prefs.state.value.ai.sendSelectedTextOnly)
        assertTrue(prefs.state.value.ai.rememberConsent)
        assertEquals(ReaderViewModel.HoverTranslationSource.AI_CONTEXTUAL, optedIn.activeSource)
        assertEquals(ReaderViewModel.HoverAiActionState.READY, optedIn.aiActionState)
    }

    @Test
    fun `ENABLE_AND_DOWNLOAD_MLKIT installs missing models and produces offline translation`() = runTest {
        val tools = FakeLangTools(installedModels = emptySet())
        val (orchestrator, _, langPrefs) = buildOrchestrator(
            aiPrefs = AiPreferences(providerId = AiPreferences.PROVIDER_DISABLED),
            tools = tools,
            mlKitEnabled = false,
        )
        val candidate = HoverWordResult.Candidate("epistemic", "Epistemic clarity matters.", 10f, 10f)

        val emissions = orchestrator.observe(
            documentId = "doc-1",
            candidate = candidate,
            command = ReaderViewModel.HoverActionCommand.ENABLE_AND_DOWNLOAD_MLKIT,
            resolveProviderName = { _, _ -> "Disabled" },
        ).toList()

        assertTrue(emissions.first().mlKitDownloading)
        val final = emissions.last()
        assertFalse(final.mlKitDownloading)
        assertTrue(langPrefs.mlKitEnabled)
        assertEquals(listOf("tr"), tools.downloaded)
        assertEquals(ReaderViewModel.HoverTranslationSource.ML_KIT, final.activeSource)
        assertEquals("ml:en->tr:epistemic", final.translatedWord)
    }

    @Test
    fun `hover AI translation honors translationTargetLanguage such as French`() = runTest {
        val provider = FakeProvider()
        val (orchestrator, _, _) = buildOrchestrator(
            aiPrefs = AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                sendSelectedTextOnly = false,
                translationTargetLanguage = "fr",
            ),
            provider = provider,
        )
        val candidate = HoverWordResult.Candidate(
            word = "ancillary",
            sentence = "An ancillary hypothesis was tested.",
            anchorX = 100f,
            anchorY = 100f,
        )

        val final = orchestrator.observe("doc-1", candidate, resolveProviderName = { _, _ -> "OpenAI" }).toList().last()
        assertEquals("fr", final.targetLanguage)
        assertEquals("fr", final.targetLanguagePreference)
        assertEquals("fr", provider.requests.single().targetLanguage)
    }

    @Test
    fun `WEB_SEARCH_TRANSLATE enables web search and populates webSources`() = runTest {
        val provider = FakeProvider()
        val prefs = FakePreferences(
            AiPreferences(
                providerId = "openai",
                cloudProcessingEnabled = true,
                rememberConsent = true,
                sendSelectedTextOnly = false,
                webSearchForTranslation = false,
            ),
        )
        val registry = DefaultAIProviderRegistry(setOf(provider), prefs)
        val time = object : TimeProvider { override fun nowMillis() = 1_000L }
        val fakeWeb = object : com.lexpira.core.ai.domain.WebLexicalLookupClient {
            override suspend fun lookup(query: String, sourceLanguage: String?, targetLanguage: String) = listOf(
                com.lexpira.core.ai.domain.WebLookupSource(
                    provider = "Wikipedia",
                    title = "Epistemology",
                    snippet = "Theory of knowledge.",
                    url = "https://en.wikipedia.org/wiki/Epistemology",
                ),
            )
        }
        val service = ContextualTranslationService(
            registry = registry,
            router = DefaultAiRequestRouter(registry),
            cache = AiResponseCache(FakeDao(), time),
            usage = AiUsageRecorder(FakeDao(), time),
            preferences = prefs,
            time = time,
            webLookup = fakeWeb,
        )
        val langPrefs = LanguagePreferences(RuntimeEnvironment.getApplication()).apply {
            mlKitEnabled = false
            autoDetect = true
            wifiOnly = false
        }
        val orchestrator = HoverTranslationOrchestrator(
            contextualTranslationService = service,
            dictionaryRepository = FakeDictionary { s, l -> DictionaryLookup(s, s, listOf(s), emptyList(), false) },
            languageTools = FakeLangTools(),
            languagePreferences = langPrefs,
            preferencesStore = prefs,
        )
        val candidate = HoverWordResult.Candidate(
            word = "epistemic",
            sentence = "Epistemic logic studies knowledge.",
            anchorX = 100f,
            anchorY = 100f,
        )

        val final = orchestrator.observe(
            documentId = "doc-web",
            candidate = candidate,
            command = ReaderViewModel.HoverActionCommand.WEB_SEARCH_TRANSLATE,
            resolveProviderName = { _, _ -> "OpenAI" },
        ).toList().last()

        assertFalse(prefs.state.value.ai.webSearchForTranslation)
        assertEquals(1, final.webSources.size)
        assertEquals("Wikipedia", final.webSources.single().provider)
        assertTrue(provider.requests.single().userContent.contains("Wikipedia"))
    }

    @Test
    fun `hover offline ML Kit supports non-EN-TR pair de to fr when models are installed`() = runTest {
        val tools = FakeLangTools(installedModels = setOf("de", "fr"), detected = "de")
        val (orchestrator, _, _) = buildOrchestrator(
            aiPrefs = AiPreferences(
                providerId = AiPreferences.PROVIDER_DISABLED,
                translationTargetLanguage = "fr",
            ),
            tools = tools,
            mlKitEnabled = true,
        )
        val candidate = HoverWordResult.Candidate(
            word = "Möglichkeit",
            sentence = "Das ist eine gute Möglichkeit.",
            anchorX = 100f,
            anchorY = 100f,
        )

        val final = orchestrator.observe("doc-de", candidate, resolveProviderName = { _, _ -> "EVREN" }).toList().last()
        assertEquals("fr", final.targetLanguage)
        assertEquals("de", final.language)
        assertEquals("ml:de->fr:Möglichkeit", final.translatedWord)
        assertEquals("ml:de->fr:Das ist eine gute Möglichkeit.", final.translatedSentence)
    }
}
